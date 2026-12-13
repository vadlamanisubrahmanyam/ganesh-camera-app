package com.subbu.ganeshcamera.camera

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.MediaActionSound
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.content.ContextCompat
import com.google.common.util.concurrent.ListenableFuture
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

private const val TAG = "CameraEngine"

/**
 * The phone's own camera folder, so photos show in the main Gallery / Google Photos
 * view next to the built-in camera's. File names start with GANESH_ to tell them apart.
 */
const val PHOTO_FOLDER = "DCIM/Camera"

/** Longest side each camera frame is decoded at for the combined Dual photo. */
private const val DUAL_FRAME_MAX = 2560

enum class CameraMode { BACK, FRONT, DUAL }

/** What this phone can do for Dual mode. */
enum class DualSupport {
    /** Front and back stream at the same time (Android 11+ concurrent camera, hardware-dependent). */
    SIMULTANEOUS,
    /** Only one camera at a time: Dual takes the back photo, then the front one right after. */
    SEQUENTIAL,
    /** The device lacks a front or a back camera. */
    UNAVAILABLE,
}

data class CameraCapabilities(val hasBack: Boolean, val hasFront: Boolean, val dual: DualSupport)

/** What actually got bound, which can be less than what was asked for. */
enum class ActiveMode { BACK, FRONT, DUAL_SIMULTANEOUS, DUAL_SEQUENTIAL }

enum class Lens(val label: String) { BACK("Back"), FRONT("Front"), DUAL("Dual") }

data class Shot(val lens: Lens, val uri: Uri)

suspend fun probeCapabilities(context: Context): CameraCapabilities {
    val provider = ProcessCameraProvider.getInstance(context).await()
    fun has(selector: CameraSelector) = runCatching { provider.hasCamera(selector) }.getOrDefault(false)
    val hasBack = has(CameraSelector.DEFAULT_BACK_CAMERA)
    val hasFront = has(CameraSelector.DEFAULT_FRONT_CAMERA)
    val dual = when {
        !hasBack || !hasFront -> DualSupport.UNAVAILABLE
        findConcurrentPair(context, provider) != null -> DualSupport.SIMULTANEOUS
        else -> DualSupport.SEQUENTIAL
    }
    return CameraCapabilities(hasBack, hasFront, dual)
}

/**
 * A back + front pair that the hardware says can stream together, or null.
 * Android 12+ alone does not guarantee this: the phone has to declare
 * FEATURE_CAMERA_CONCURRENT and list a front/back combination.
 */
private fun findConcurrentPair(
    context: Context,
    provider: ProcessCameraProvider,
): Pair<CameraSelector, CameraSelector>? {
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT)) return null
    for (combo in provider.availableConcurrentCameraInfos) {
        val back = CameraSelector.DEFAULT_BACK_CAMERA.filter(combo).firstOrNull() ?: continue
        val front = CameraSelector.DEFAULT_FRONT_CAMERA.filter(combo).firstOrNull() ?: continue
        return back.cameraSelector to front.cameraSelector
    }
    return null
}

/**
 * Owns the CameraX use cases for one visit to the camera screen.
 *
 * Rotation: PreviewView turns the preview upright on its own, and ImageCapture writes
 * the right orientation into each JPEG from [setDeviceRotation]. Nothing is rotated by hand.
 *
 * Flicker: each camera has its own stream and its own PreviewView; nothing is paused,
 * restarted or copied through a GL texture on every frame.
 */
class CameraEngine(private val context: Context, private val owner: LifecycleOwner) {

    private var provider: ProcessCameraProvider? = null
    private var backCamera: Camera? = null
    private var frontCamera: Camera? = null
    var activeMode: ActiveMode? = null
        private set

    private val sound = MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) }

    // Preview and photo share the 4:3 sensor shape, so what you frame is what you get.
    private val ratio = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .build()

    private val backPreview = Preview.Builder().setResolutionSelector(ratio).build()
    private val frontPreview = Preview.Builder().setResolutionSelector(ratio).build()
    private val backCapture = newCapture()
    private val frontCapture = newCapture()

    private fun newCapture() = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .setResolutionSelector(ratio)
        .build()

    suspend fun start(mode: CameraMode, backView: PreviewView?, frontView: PreviewView?): ActiveMode {
        val p = provider ?: ProcessCameraProvider.getInstance(context).await().also { provider = it }
        backView?.let { backPreview.setSurfaceProvider(it.surfaceProvider) }
        frontView?.let { frontPreview.setSurfaceProvider(it.surfaceProvider) }
        p.unbindAll()
        backCamera = null
        frontCamera = null

        val result = when (mode) {
            CameraMode.BACK -> {
                bindBack(p)
                ActiveMode.BACK
            }
            CameraMode.FRONT -> {
                bindFront(p)
                ActiveMode.FRONT
            }
            CameraMode.DUAL -> {
                val pair = findConcurrentPair(context, p)
                if (pair != null && bindConcurrent(p, pair)) {
                    ActiveMode.DUAL_SIMULTANEOUS
                } else {
                    bindBack(p)
                    ActiveMode.DUAL_SEQUENTIAL
                }
            }
        }
        activeMode = result
        applyRotation()
        return result
    }

    private val isDual get() = activeMode == ActiveMode.DUAL_SIMULTANEOUS || activeMode == ActiveMode.DUAL_SEQUENTIAL

    private fun bindBack(p: ProcessCameraProvider) {
        backCamera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, backPreview, backCapture)
            .also { cam -> cam.whenOpen { syncZoom(Lens.BACK, it) } }
    }

    private fun bindFront(p: ProcessCameraProvider) {
        frontCamera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, frontPreview, frontCapture)
            .also { cam -> cam.whenOpen { syncZoom(Lens.FRONT, it) } }
    }

    private fun bindConcurrent(p: ProcessCameraProvider, pair: Pair<CameraSelector, CameraSelector>): Boolean =
        try {
            val back = ConcurrentCamera.SingleCameraConfig(
                pair.first,
                UseCaseGroup.Builder().addUseCase(backPreview).addUseCase(backCapture).build(),
                owner,
            )
            val front = ConcurrentCamera.SingleCameraConfig(
                pair.second,
                UseCaseGroup.Builder().addUseCase(frontPreview).addUseCase(frontCapture).build(),
                owner,
            )
            val cameras = p.bindToLifecycle(listOf(back, front)).cameras
            backCamera = cameras.getOrNull(0)?.also { cam -> cam.whenOpen { syncZoom(Lens.BACK, it) } }
            frontCamera = cameras.getOrNull(1)?.also { cam -> cam.whenOpen { syncZoom(Lens.FRONT, it) } }
            true
        } catch (e: Exception) {
            // Some phones list a concurrent pair but reject the stream combination.
            Log.w(TAG, "Concurrent bind failed, using sequential dual", e)
            p.unbindAll()
            false
        }

    private var deviceRotation = Surface.ROTATION_0

    /** Called from an orientation listener so photos taken sideways are saved upright. */
    fun setDeviceRotation(rotation: Int) {
        deviceRotation = rotation
        applyRotation()
    }

    private fun applyRotation() {
        // Single camera: CameraX turns the photo for the phone's tilt.
        // Dual: frames are taken as the (portrait) screen shows them, combined in the
        // on-screen layout, and the finished picture is turned for the tilt instead.
        val r = if (isDual) Surface.ROTATION_0 else deviceRotation
        backCapture.targetRotation = r
        frontCapture.targetRotation = r
    }

    fun focus(lens: Lens, point: MeteringPoint) {
        cameraOf(lens)?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    private fun cameraOf(lens: Lens) = if (lens == Lens.FRONT) frontCamera else backCamera

    // ---- Zoom (per camera) ----
    // The zoom ratio is set on the camera itself, so the preview, the saved photo and
    // the camera's part of a combined Dual photo are all zoomed the same.

    /** Wanted zoom per camera; observed by the UI. Kept even while a camera is not live. */
    val zoom = mutableStateMapOf(Lens.BACK to 1f, Lens.FRONT to 1f)

    /** What each camera supports (e.g. 0.6..10 with an ultra-wide lens); known once it has opened. */
    val zoomRange = mutableStateMapOf<Lens, ClosedFloatingPointRange<Float>>()

    fun setZoom(lens: Lens, ratio: Float): ListenableFuture<Void>? {
        val r = zoomRange[lens]?.let { ratio.coerceIn(it) } ?: ratio.coerceIn(1f, 10f)
        zoom[lens] = r
        return cameraOf(lens)?.cameraControl?.setZoomRatio(r)
    }

    /** Pinch: multiply the current zoom by [factor]. */
    fun zoomBy(lens: Lens, factor: Float) {
        setZoom(lens, (zoom[lens] ?: 1f) * factor)
    }

    private suspend fun syncZoomNow(lens: Lens, cam: Camera) {
        cam.cameraInfo.zoomState.value?.let { zoomRange[lens] = it.minZoomRatio..it.maxZoomRatio }
        runCatching { setZoom(lens, zoom[lens] ?: 1f)?.await() }
    }

    /** Once a camera is open: learn its zoom range and re-apply the wanted zoom (lost on every rebind). */
    private fun syncZoom(lens: Lens, cam: Camera) {
        if (cameraOf(lens) !== cam) return
        cam.cameraInfo.zoomState.value?.let { zoomRange[lens] = it.minZoomRatio..it.maxZoomRatio }
        setZoom(lens, zoom[lens] ?: 1f)
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /**
     * Takes the photo for the active mode and saves it as a JPEG in [PHOTO_FOLDER].
     * In Dual mode [dualSpec] (the on-screen layout) is required, and one combined photo is saved.
     */
    suspend fun capture(dualSpec: DualSpec? = null, onStage: (String) -> Unit = {}): List<Shot> {
        sound.play(MediaActionSound.SHUTTER_CLICK)
        return when (activeMode) {
            ActiveMode.BACK -> listOf(Shot(Lens.BACK, backCapture.saveTo("GANESH_${stamp()}")))
            ActiveMode.FRONT -> listOf(Shot(Lens.FRONT, frontCapture.saveTo("GANESH_${stamp()}")))
            ActiveMode.DUAL_SIMULTANEOUS, ActiveMode.DUAL_SEQUENTIAL ->
                listOf(captureDual(requireNotNull(dualSpec) { "Dual layout missing" }, onStage))
            null -> emptyList()
        }
    }

    private suspend fun captureDual(spec: DualSpec, onStage: (String) -> Unit): Shot {
        val stamp = stamp()
        // Read the tilt now: the phone may move while the photo is being put together.
        val turn = when (deviceRotation) {
            Surface.ROTATION_90 -> 270
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 90
            else -> 0
        }
        val (back, front) = if (activeMode == ActiveMode.DUAL_SIMULTANEOUS) {
            coroutineScope {
                // Both shutters fire together: same moment, one picture.
                val b = async { backCapture.takeFrame(mirror = false) }
                val f = async { frontCapture.takeFrame(mirror = true) }
                b.await() to f.await()
            }
        } else {
            sequentialFrames(onStage)
        }
        onStage("Saving…")
        val uri = withContext(Dispatchers.Default) {
            val combined = composeDual(back, front, spec, turn)
            back.recycle()
            front.recycle()
            try {
                saveJpeg(combined, "GANESH_${stamp}_dual")
            } finally {
                combined.recycle()
            }
        }
        return Shot(Lens.DUAL, uri)
    }

    /** One camera at a time: back frame, switch to the front camera, front frame, switch back. */
    private suspend fun sequentialFrames(onStage: (String) -> Unit): Pair<Bitmap, Bitmap> {
        val p = provider ?: error("Camera not started")
        onStage("Back photo…")
        val back = backCapture.takeFrame(mirror = false)
        onStage("Switching to front camera…")
        p.unbindAll()
        try {
            bindFront(p)
            frontCamera?.let { cam ->
                cam.awaitOpen(3_000)
                // Apply the front zoom chosen while the front camera wasn't live, and wait for it.
                syncZoomNow(Lens.FRONT, cam)
            }
            delay(600) // let exposure and white balance settle on the new camera
            onStage("Front photo…")
            sound.play(MediaActionSound.SHUTTER_CLICK)
            return back to frontCapture.takeFrame(mirror = true)
        } catch (e: Throwable) {
            back.recycle()
            throw e
        } finally {
            p.unbindAll()
            frontCamera = null
            bindBack(p)
        }
    }

    /**
     * Captures one frame into memory, upright as the portrait screen shows it.
     * The front frame is mirrored to match its (mirrored) preview, so the combined
     * photo looks exactly like the screen did.
     */
    private suspend fun ImageCapture.takeFrame(mirror: Boolean): Bitmap = suspendCancellableCoroutine { cont ->
        takePicture(Dispatchers.IO.asExecutor(), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    cont.resume(image.toUprightBitmap(mirror))
                } catch (e: Throwable) {
                    cont.resumeWithException(e)
                } finally {
                    image.close()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                cont.resumeWithException(exception)
            }
        })
    }

    private fun ImageProxy.toUprightBitmap(mirror: Boolean): Bitmap {
        val raw = if (format == ImageFormat.JPEG) {
            val buffer = planes[0].buffer
            val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
            // Decode at a reduced size: two full-resolution frames would waste memory.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= DUAL_FRAME_MAX) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("Could not read the camera frame")
        } else {
            toBitmap()
        }
        val matrix = Matrix().apply {
            postRotate(imageInfo.rotationDegrees.toFloat())
            if (mirror) postScale(-1f, 1f)
        }
        if (matrix.isIdentity) return raw
        val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (upright !== raw) raw.recycle()
        return upright
    }

    /** Writes [bitmap] as a JPEG into [PHOTO_FOLDER]; it appears in Gallery once complete. */
    private fun saveJpeg(bitmap: Bitmap, name: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, PHOTO_FOLDER)
            put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis())
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create the photo in Gallery")
        try {
            resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                ?: error("Could not write the photo")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    fun stop() {
        provider?.unbindAll()
        backCamera = null
        frontCamera = null
        activeMode = null
        sound.release()
    }

    private suspend fun ImageCapture.saveTo(name: String): Uri = suspendCancellableCoroutine { cont ->
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, PHOTO_FOLDER)
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ).build()
        takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                val uri = output.savedUri
                if (uri != null) cont.resume(uri)
                else cont.resumeWithException(IllegalStateException("Photo saved without a location"))
            }

            override fun onError(exception: ImageCaptureException) {
                cont.resumeWithException(exception)
            }
        })
    }
}

/** Runs [action] once, the first time the camera reports OPEN. Main thread only. */
private fun Camera.whenOpen(action: (Camera) -> Unit) {
    val cam = this
    val state = cameraInfo.cameraState
    state.observeForever(object : Observer<CameraState> {
        override fun onChanged(value: CameraState) {
            if (value.type == CameraState.Type.OPEN) {
                state.removeObserver(this)
                action(cam)
            }
        }
    })
}

/** Waits until the camera reports OPEN (or the timeout passes). Must run on the main thread. */
private suspend fun Camera.awaitOpen(timeoutMs: Long) {
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val state = cameraInfo.cameraState
            val observer = object : Observer<CameraState> {
                override fun onChanged(value: CameraState) {
                    if (value.type == CameraState.Type.OPEN) {
                        state.removeObserver(this)
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            }
            state.observeForever(observer)
            cont.invokeOnCancellation {
                Handler(Looper.getMainLooper()).post { state.removeObserver(observer) }
            }
        }
    }
}
