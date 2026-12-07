package com.subbu.ganeshcamera.camera

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "CameraEngine"

/** Folder under Pictures/ where photos land; visible in Gallery right away. */
const val PHOTO_FOLDER = "Pictures/GaneshCamera"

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

enum class Lens(val label: String) { BACK("Back"), FRONT("Front") }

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
        return result
    }

    private fun bindBack(p: ProcessCameraProvider) {
        backCamera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, backPreview, backCapture)
    }

    private fun bindFront(p: ProcessCameraProvider) {
        frontCamera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, frontPreview, frontCapture)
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
            backCamera = cameras.getOrNull(0)
            frontCamera = cameras.getOrNull(1)
            true
        } catch (e: Exception) {
            // Some phones list a concurrent pair but reject the stream combination.
            Log.w(TAG, "Concurrent bind failed, using sequential dual", e)
            p.unbindAll()
            false
        }

    /** Called from an orientation listener so photos taken sideways are saved upright. */
    fun setDeviceRotation(rotation: Int) {
        backCapture.targetRotation = rotation
        frontCapture.targetRotation = rotation
    }

    fun focus(lens: Lens, point: MeteringPoint) {
        val camera = if (lens == Lens.BACK) backCamera else frontCamera
        camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
    }

    /** Takes the photo(s) for the active mode and saves them as JPEGs in [PHOTO_FOLDER]. */
    suspend fun capture(onStage: (String) -> Unit = {}): List<Shot> {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        sound.play(MediaActionSound.SHUTTER_CLICK)
        return when (activeMode) {
            ActiveMode.BACK -> listOf(Shot(Lens.BACK, backCapture.saveTo("IMG_$stamp")))
            ActiveMode.FRONT -> listOf(Shot(Lens.FRONT, frontCapture.saveTo("IMG_$stamp")))
            ActiveMode.DUAL_SIMULTANEOUS -> coroutineScope {
                // Both shutters fire together: same moment, two photos.
                val back = async { backCapture.saveTo("IMG_${stamp}_back") }
                val front = async { frontCapture.saveTo("IMG_${stamp}_front") }
                listOf(Shot(Lens.BACK, back.await()), Shot(Lens.FRONT, front.await()))
            }
            ActiveMode.DUAL_SEQUENTIAL -> captureSequential(stamp, onStage)
            null -> emptyList()
        }
    }

    private suspend fun captureSequential(stamp: String, onStage: (String) -> Unit): List<Shot> {
        val p = provider ?: return emptyList()
        onStage("Back photo…")
        val back = backCapture.saveTo("IMG_${stamp}_back")
        onStage("Switching to front camera…")
        p.unbindAll()
        try {
            bindFront(p)
            frontCamera?.awaitOpen(3_000)
            delay(600) // let exposure and white balance settle on the new camera
            onStage("Front photo…")
            sound.play(MediaActionSound.SHUTTER_CLICK)
            val front = frontCapture.saveTo("IMG_${stamp}_front")
            return listOf(Shot(Lens.BACK, back), Shot(Lens.FRONT, front))
        } finally {
            p.unbindAll()
            frontCamera = null
            bindBack(p)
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
