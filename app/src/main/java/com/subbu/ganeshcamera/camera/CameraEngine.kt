package com.subbu.ganeshcamera.camera

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.location.Location
import android.media.MediaActionSound
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.CompositionSettings
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.DynamicRange
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.HighSpeedVideoSessionConfig
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "CameraEngine"

/**
 * The phone's own camera folder, so photos show in the main Gallery / Google Photos
 * view next to the built-in camera's. File names start with GANESH_ to tell them apart.
 */
const val PHOTO_FOLDER = "DCIM/Camera"

/** Longest side each camera frame is decoded at for the combined Dual photo. */
private const val DUAL_FRAME_MAX = 2560

/** Longest side of a photo that goes through a colour filter. */
private const val FILTER_FRAME_MAX = 4096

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
enum class ActiveMode {
    BACK,
    FRONT,
    DUAL_SIMULTANEOUS,
    DUAL_SEQUENTIAL,
    /** Dual video: both cameras composed into one stream (big + small window). */
    DUAL_VIDEO,
}

enum class Lens(val label: String) { BACK("Back"), FRONT("Front"), DUAL("Dual") }

data class Shot(val lens: Lens, val uri: Uri, val isVideo: Boolean = false)

/** How to set up the camera for one mode. */
data class StartOptions(
    val shoot: ShootMode = ShootMode.PHOTO,
    val aspect: AspectChoice = AspectChoice.R3_4,
    /** Width / height of the screen area, used for the "Full" photo shape. */
    val fullAspect: Float = 9f / 19.5f,
    val hiRes: Boolean = false,
    /** Frame consumer for QR, panorama and hyperlapse. */
    val analyzer: ImageAnalysis.Analyzer? = null,
    val analyzerRgba: Boolean = false,
    /** Dual video: front camera large, back small. */
    val dualSwapped: Boolean = false,
    val pipRight: Boolean = true,
    val pipBottom: Boolean = false,
)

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

private fun selectorOf(lens: Lens) =
    if (lens == Lens.FRONT) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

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
    private var extensions: ExtensionsManager? = null
    private var backCamera: Camera? = null
    private var frontCamera: Camera? = null
    var activeMode: ActiveMode? = null
        private set
    var shootMode = ShootMode.PHOTO
        private set
    private var options = StartOptions()
    /** The camera that the single-camera controls (exposure, Pro) act on. */
    private var primaryLens = Lens.BACK

    private val sound = MediaActionSound().apply {
        load(MediaActionSound.SHUTTER_CLICK)
        load(MediaActionSound.START_VIDEO_RECORDING)
        load(MediaActionSound.STOP_VIDEO_RECORDING)
    }
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    private var backPreview: Preview? = null
    private var frontPreview: Preview? = null
    private var backCapture: ImageCapture? = null
    private var frontCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    // ---- State the screen observes ----

    /** Wanted zoom per camera. Kept even while a camera is not live. */
    val zoom = mutableStateMapOf(Lens.BACK to 1f, Lens.FRONT to 1f)

    /** What each camera supports (e.g. 0.6..10 with an ultra-wide lens); known once it has opened. */
    val zoomRange = mutableStateMapOf<Lens, ClosedFloatingPointRange<Float>>()

    var exposureRange by mutableStateOf<IntRange?>(null)
        private set
    var exposureStep by mutableFloatStateOf(0f)
        private set
    var exposureIndex by mutableIntStateOf(0)
        private set
    /** Focus and exposure held by a long press. */
    var focusLocked by mutableStateOf(false)
        private set
    var proCaps by mutableStateOf<ProCaps?>(null)
        private set
    var pro by mutableStateOf(ProSettings())
        private set

    private var flash = FlashChoice.OFF

    /** Turns the white screen flash for selfies on or off (set by the screen). */
    var screenFlash: (suspend (Boolean) -> Unit)? = null

    /** Where the photo is being taken, when the location tag is on. */
    var locationProvider: () -> Location? = { null }

    private suspend fun provider(): ProcessCameraProvider =
        provider ?: ProcessCameraProvider.getInstance(context).await().also { provider = it }

    private suspend fun extensionsManager(p: ProcessCameraProvider): ExtensionsManager? =
        extensions ?: runCatching { ExtensionsManager.getInstanceAsync(context, p).await() }
            .onFailure { Log.w(TAG, "Extensions unavailable", it) }
            .getOrNull()?.also { extensions = it }

    /** The modes this phone offers for [mode]. */
    suspend fun availableModes(mode: CameraMode, dual: DualSupport?): List<ShootMode> {
        if (mode == CameraMode.DUAL) {
            return buildList {
                add(ShootMode.PHOTO)
                if (dual == DualSupport.SIMULTANEOUS) add(ShootMode.VIDEO)
            }
        }
        val p = provider()
        val lens = if (mode == CameraMode.FRONT) Lens.FRONT else Lens.BACK
        val selector = selectorOf(lens)
        val ext = extensionsManager(p)
        val info = runCatching { p.getCameraInfo(selector) }.getOrNull()
        return ShootMode.entries.filter { m ->
            val e = m.extension
            when {
                e != null -> runCatching { ext?.isExtensionAvailable(selector, e) == true }.getOrDefault(false)
                m == ShootMode.SLOW_MO ->
                    info != null && runCatching { Recorder.getHighSpeedVideoCapabilities(info) != null }.getOrDefault(false)
                m == ShootMode.PANORAMA -> lens == Lens.BACK
                else -> true
            }
        }
    }

    // ---- Binding ----

    suspend fun start(mode: CameraMode, opts: StartOptions, backView: PreviewView, frontView: PreviewView): ActiveMode {
        val p = provider()
        recording?.stop()
        recording = null
        p.unbindAll()
        backCamera = null
        frontCamera = null
        backPreview = null
        frontPreview = null
        backCapture = null
        frontCapture = null
        videoCapture = null
        activeMode = null
        options = opts
        shootMode = opts.shoot
        focusLocked = false
        proCaps = null
        exposureRange = null
        if (opts.shoot != ShootMode.PRO) pro = ProSettings()
        primaryLens = if (mode == CameraMode.FRONT) Lens.FRONT else Lens.BACK

        val result = when (mode) {
            CameraMode.BACK -> {
                bindSingle(p, Lens.BACK, opts, backView)
                ActiveMode.BACK
            }
            CameraMode.FRONT -> {
                bindSingle(p, Lens.FRONT, opts, frontView)
                ActiveMode.FRONT
            }
            CameraMode.DUAL -> bindDual(p, opts, backView, frontView)
        }
        activeMode = result
        applyRotation()
        applyFlash()
        return result
    }

    private fun ratioSelector(ratio: Int, hiRes: Boolean = false): ResolutionSelector =
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                if (ratio == AspectRatio.RATIO_16_9) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            )
            .apply {
                if (hiRes) {
                    setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                }
            }
            .build()

    private fun newPreview(ratio: Int, view: PreviewView) =
        Preview.Builder().setResolutionSelector(ratioSelector(ratio)).build()
            .also { it.setSurfaceProvider(view.surfaceProvider) }

    private fun newCapture(ratio: Int, hiRes: Boolean, aspect: AspectChoice?): ImageCapture =
        ImageCapture.Builder()
            .setCaptureMode(
                if (hiRes) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
            )
            .setResolutionSelector(ratioSelector(ratio, hiRes))
            .build()
            .also { cap ->
                when (aspect) {
                    AspectChoice.R1_1 -> cap.setCropAspectRatio(Rational(1, 1))
                    AspectChoice.FULL -> cap.setCropAspectRatio(fullRational(options.fullAspect))
                    else -> Unit
                }
            }

    private fun fullRational(aspect: Float) = Rational((aspect * 1000).roundToInt().coerceAtLeast(1), 1000)

    private fun newVideoCapture(): VideoCapture<Recorder> {
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD)))
            .build()
        return VideoCapture.withOutput(recorder)
    }

    private fun newAnalysis(opts: StartOptions): ImageAnalysis {
        val hyper = opts.shoot == ShootMode.HYPERLAPSE
        val selector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                if (hyper) AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            )
            .setResolutionStrategy(
                ResolutionStrategy(
                    if (hyper) Size(1920, 1080) else Size(1280, 960),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                )
            )
            .build()
        return ImageAnalysis.Builder()
            .setResolutionSelector(selector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(
                if (opts.analyzerRgba) ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
                else ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888
            )
            .build()
            .also { a -> opts.analyzer?.let { a.setAnalyzer(analysisExecutor, it) } }
    }

    private suspend fun bindSingle(p: ProcessCameraProvider, lens: Lens, opts: StartOptions, view: PreviewView) {
        val base = selectorOf(lens)
        val shoot = opts.shoot
        val photoRatio =
            if (opts.aspect == AspectChoice.R9_16 || opts.aspect == AspectChoice.FULL) AspectRatio.RATIO_16_9
            else AspectRatio.RATIO_4_3
        val cam: Camera = when (shoot) {
            ShootMode.SLOW_MO -> bindSlowMotion(p, base, view)
            ShootMode.VIDEO -> {
                val preview = newPreview(AspectRatio.RATIO_16_9, view)
                val vc = newVideoCapture()
                videoCapture = vc
                p.bindToLifecycle(owner, base, preview, vc)
            }
            ShootMode.PANORAMA, ShootMode.QR, ShootMode.HYPERLAPSE -> {
                val ratio = if (shoot == ShootMode.HYPERLAPSE) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
                p.bindToLifecycle(owner, base, newPreview(ratio, view), newAnalysis(opts))
            }
            else -> {
                val ext = shoot.extension
                val selector = if (ext != null) {
                    extensionsManager(p)?.getExtensionEnabledCameraSelector(base, ext)
                        ?: error("${shoot.label} is not available on this phone")
                } else {
                    base
                }
                val preview = newPreview(photoRatio, view)
                val cap = newCapture(photoRatio, hiRes = opts.hiRes && ext == null, aspect = opts.aspect)
                if (lens == Lens.BACK) backCapture = cap else frontCapture = cap
                p.bindToLifecycle(owner, selector, preview, cap)
            }
        }
        setCamera(lens, cam)
    }

    /** Real slow motion: high-speed capture (120/240 fps) saved to play back slowly at 30 fps. */
    private fun bindSlowMotion(p: ProcessCameraProvider, selector: CameraSelector, view: PreviewView): Camera {
        val info = p.getCameraInfo(selector)
        val caps = Recorder.getHighSpeedVideoCapabilities(info)
            ?: error("Slow motion is not supported on this camera")
        val qualities = caps.getSupportedQualities(DynamicRange.SDR)
        val ordered = listOf(Quality.FHD, Quality.HD, Quality.UHD, Quality.SD).filter { it in qualities }.ifEmpty { qualities }
        val recorder = Recorder.Builder().setQualitySelector(QualitySelector.fromOrderedList(ordered)).build()
        val vc = VideoCapture.withOutput(recorder)
        videoCapture = vc
        // High-speed sessions choose the preview size themselves: no resolution selector here.
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
        val builder = HighSpeedVideoSessionConfig.Builder(vc).setPreview(preview).setSlowMotionEnabled(true)
        val ranges = info.getSupportedFrameRateRanges(builder.build())
        ranges.maxWithOrNull(compareBy<Range<Int>> { it.upper }.thenBy { it.lower })
            ?.let { builder.setFrameRateRange(it) }
        return p.bindToLifecycle(owner, selector, builder.build())
    }

    private fun bindDual(p: ProcessCameraProvider, opts: StartOptions, backView: PreviewView, frontView: PreviewView): ActiveMode {
        val pair = findConcurrentPair(context, p)
        if (opts.shoot == ShootMode.VIDEO) {
            requireNotNull(pair) { "Dual video needs a phone that can run both cameras at once" }
            bindDualVideo(p, pair, opts, backView)
            return ActiveMode.DUAL_VIDEO
        }
        val bp = newPreview(AspectRatio.RATIO_4_3, backView)
        val fp = newPreview(AspectRatio.RATIO_4_3, frontView)
        val bc = newCapture(AspectRatio.RATIO_4_3, hiRes = false, aspect = null)
        val fc = newCapture(AspectRatio.RATIO_4_3, hiRes = false, aspect = null)
        backPreview = bp
        frontPreview = fp
        backCapture = bc
        frontCapture = fc
        if (pair != null && bindConcurrent(p, pair, bp, bc, fp, fc)) return ActiveMode.DUAL_SIMULTANEOUS
        bindBack(p)
        return ActiveMode.DUAL_SEQUENTIAL
    }

    private fun bindBack(p: ProcessCameraProvider) {
        setCamera(Lens.BACK, p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, backPreview, backCapture))
    }

    private fun bindFront(p: ProcessCameraProvider) {
        setCamera(Lens.FRONT, p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, frontPreview, frontCapture))
    }

    private fun bindConcurrent(
        p: ProcessCameraProvider,
        pair: Pair<CameraSelector, CameraSelector>,
        bp: Preview, bc: ImageCapture, fp: Preview, fc: ImageCapture,
    ): Boolean =
        try {
            val back = ConcurrentCamera.SingleCameraConfig(
                pair.first, UseCaseGroup.Builder().addUseCase(bp).addUseCase(bc).build(), owner,
            )
            val front = ConcurrentCamera.SingleCameraConfig(
                pair.second, UseCaseGroup.Builder().addUseCase(fp).addUseCase(fc).build(), owner,
            )
            val cameras = p.bindToLifecycle(listOf(back, front)).cameras
            cameras.getOrNull(0)?.let { setCamera(Lens.BACK, it) }
            cameras.getOrNull(1)?.let { setCamera(Lens.FRONT, it) }
            true
        } catch (e: Exception) {
            // Some phones list a concurrent pair but reject the stream combination.
            Log.w(TAG, "Concurrent bind failed, using sequential dual", e)
            p.unbindAll()
            false
        }

    /**
     * Dual video: CameraX composes both cameras into one stream, which is both previewed
     * and recorded. One camera fills the frame, the other sits in a small window.
     */
    private fun bindDualVideo(
        p: ProcessCameraProvider,
        pair: Pair<CameraSelector, CameraSelector>,
        opts: StartOptions,
        view: PreviewView,
    ) {
        val preview = newPreview(AspectRatio.RATIO_16_9, view)
        val vc = newVideoCapture()
        videoCapture = vc
        val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(vc).build()
        val full = CompositionSettings.Builder().setAlpha(1f).setOffset(0f, 0f).setScale(1f, 1f).build()
        val small = CompositionSettings.Builder()
            .setAlpha(1f)
            .setOffset(if (opts.pipRight) 0.6f else -0.6f, if (opts.pipBottom) -0.55f else 0.55f)
            .setScale(0.35f, 0.35f)
            .build()
        val (bigSel, smallSel) = if (opts.dualSwapped) pair.second to pair.first else pair
        try {
            val cameras = p.bindToLifecycle(
                listOf(
                    ConcurrentCamera.SingleCameraConfig(bigSel, group, full, owner),
                    ConcurrentCamera.SingleCameraConfig(smallSel, group, small, owner),
                )
            ).cameras
            val big = cameras.getOrNull(0)
            val little = cameras.getOrNull(1)
            val (b, f) = if (opts.dualSwapped) little to big else big to little
            b?.let { setCamera(Lens.BACK, it) }
            f?.let { setCamera(Lens.FRONT, it) }
        } catch (e: Exception) {
            p.unbindAll()
            throw IllegalStateException("Dual video is not supported on this phone", e)
        }
    }

    private fun setCamera(lens: Lens, cam: Camera) {
        if (lens == Lens.BACK) backCamera = cam else frontCamera = cam
        cam.whenOpen { syncCamera(lens, it) }
    }

    private val isDualPhoto get() = activeMode == ActiveMode.DUAL_SIMULTANEOUS || activeMode == ActiveMode.DUAL_SEQUENTIAL

    // ---- Rotation ----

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
        val r = if (isDualPhoto) Surface.ROTATION_0 else deviceRotation
        backCapture?.targetRotation = r
        frontCapture?.targetRotation = r
        // A video's orientation is fixed when recording starts.
        if (recording == null) videoCapture?.targetRotation = deviceRotation
    }

    /** "Full" photo shape follows the screen area. */
    fun setFullAspect(aspect: Float) {
        if (aspect <= 0f) return
        options = options.copy(fullAspect = aspect)
        if (options.aspect == AspectChoice.FULL && !isDualPhoto) {
            val r = fullRational(aspect)
            backCapture?.setCropAspectRatio(r)
            frontCapture?.setCropAspectRatio(r)
        }
    }

    // ---- Flash, exposure, focus ----

    fun setFlash(choice: FlashChoice) {
        flash = choice
        applyFlash()
    }

    private fun applyFlash() {
        val mode = when (flash) {
            FlashChoice.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashChoice.ON -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        runCatching { backCapture?.flashMode = mode }
        val torch = flash == FlashChoice.TORCH || (shootMode.makesVideo && flash == FlashChoice.ON)
        backCamera?.let { cam ->
            if (cam.cameraInfo.hasFlashUnit()) runCatching { cam.cameraControl.enableTorch(torch) }
        }
    }

    fun setExposure(index: Int) {
        val range = exposureRange ?: return
        exposureIndex = index.coerceIn(range)
        listOfNotNull(backCamera, frontCamera).forEach {
            runCatching { it.cameraControl.setExposureCompensationIndex(exposureIndex) }
        }
    }

    /** Tap: focus there. Long press ([lock]): focus and exposure stay put until the next tap. */
    fun focus(lens: Lens, point: MeteringPoint, lock: Boolean = false) {
        val cam = cameraOf(lens) ?: return
        val action = FocusMeteringAction.Builder(point).apply { if (lock) disableAutoCancel() }.build()
        runCatching { cam.cameraControl.startFocusAndMetering(action) }
        focusLocked = lock
    }

    private fun cameraOf(lens: Lens) = if (lens == Lens.FRONT) frontCamera else backCamera

    // ---- Zoom (per camera) ----
    // The zoom ratio is set on the camera itself, so the preview, the saved photo and
    // the camera's part of a combined Dual photo are all zoomed the same.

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

    /** Once a camera is open: learn its ranges and re-apply what was chosen (lost on every rebind). */
    private fun syncCamera(lens: Lens, cam: Camera) {
        if (cameraOf(lens) !== cam) return
        cam.cameraInfo.zoomState.value?.let { zoomRange[lens] = it.minZoomRatio..it.maxZoomRatio }
        setZoom(lens, zoom[lens] ?: 1f)
        val ex = cam.cameraInfo.exposureState
        if (lens == primaryLens) {
            exposureRange = if (ex.isExposureCompensationSupported) {
                ex.exposureCompensationRange.lower..ex.exposureCompensationRange.upper
            } else {
                null
            }
            exposureStep = ex.exposureCompensationStep.toFloat()
            if (shootMode == ShootMode.PRO) {
                proCaps = readProCaps(cam)
                applyPro()
            }
        }
        if (exposureIndex != 0 && ex.isExposureCompensationSupported) {
            runCatching { cam.cameraControl.setExposureCompensationIndex(exposureIndex) }
        }
        applyFlash()
    }

    // ---- Pro mode (Camera2 settings through CameraX) ----

    @androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
    private fun readProCaps(cam: Camera): ProCaps {
        val info = Camera2CameraInfo.from(cam.cameraInfo)
        val iso = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val shutter = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val caps = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        return ProCaps(
            isoMin = iso?.lower,
            isoMax = iso?.upper,
            shutterMinNs = shutter?.lower,
            shutterMaxNs = shutter?.upper,
            minFocus = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            manualSensor = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps,
        )
    }

    fun updatePro(settings: ProSettings) {
        pro = settings
        applyPro()
    }

    @androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
    private fun applyPro() {
        val cam = cameraOf(primaryLens) ?: return
        val caps = proCaps ?: return
        val s = pro
        val b = CaptureRequestOptions.Builder()
        val iso = s.iso
        val shutter = s.shutterNs
        if (caps.manualSensor && (iso != null || shutter != null)) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso ?: 200)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter ?: 16_666_667L)
        }
        b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, s.wb)
        val focus = s.focus
        if (focus != null && caps.minFocus > 0f) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus.coerceIn(0f, caps.minFocus))
        }
        runCatching { Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(b.build()) }
    }

    // ---- Photos ----

    fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /**
     * Takes the photo for the active mode and saves it as a JPEG in [PHOTO_FOLDER].
     * In Dual mode [dualSpec] (the on-screen layout) is required, and one combined photo is saved.
     */
    suspend fun capture(dualSpec: DualSpec?, filter: PhotoFilter, onStage: (String) -> Unit = {}): List<Shot> {
        // Selfie flash: the screen lights up white (the front camera has no LED).
        val useScreen = (flash == FlashChoice.ON || flash == FlashChoice.TORCH) && activeMode != ActiveMode.BACK
        if (useScreen) screenFlash?.invoke(true)
        try {
            sound.play(MediaActionSound.SHUTTER_CLICK)
            val name = "GANESH_${stamp()}${shootMode.fileTag}"
            return when (activeMode) {
                ActiveMode.BACK -> listOf(singleShot(Lens.BACK, backCapture ?: error("Not a photo mode"), filter, name))
                ActiveMode.FRONT -> listOf(singleShot(Lens.FRONT, frontCapture ?: error("Not a photo mode"), filter, name))
                ActiveMode.DUAL_SIMULTANEOUS, ActiveMode.DUAL_SEQUENTIAL ->
                    listOf(captureDual(requireNotNull(dualSpec) { "Dual layout missing" }, filter, onStage))
                ActiveMode.DUAL_VIDEO, null -> emptyList()
            }
        } finally {
            if (useScreen) screenFlash?.invoke(false)
        }
    }

    private suspend fun singleShot(lens: Lens, cap: ImageCapture, filter: PhotoFilter, name: String): Shot {
        if (filter == PhotoFilter.NONE) return Shot(lens, cap.saveTo(name))
        val frame = cap.takeFrame(mirror = false, maxSide = FILTER_FRAME_MAX)
        val uri = withContext(Dispatchers.Default) {
            val filtered = frame.withFilter(filter)
            try {
                saveJpeg(filtered, name)
            } finally {
                filtered.recycle()
            }
        }
        return Shot(lens, uri)
    }

    /** One photo of a burst (hold the shutter). */
    suspend fun burstShot(stamp: String, index: Int): Shot {
        val lens = if (activeMode == ActiveMode.FRONT) Lens.FRONT else Lens.BACK
        val cap = (if (lens == Lens.FRONT) frontCapture else backCapture) ?: error("Not a photo mode")
        sound.play(MediaActionSound.SHUTTER_CLICK)
        return Shot(lens, cap.saveTo("GANESH_${stamp}_BURST_%02d".format(Locale.US, index)))
    }

    private suspend fun captureDual(spec: DualSpec, filter: PhotoFilter, onStage: (String) -> Unit): Shot {
        val stamp = stamp()
        // Read the tilt now: the phone may move while the photo is being put together.
        val turn = when (deviceRotation) {
            Surface.ROTATION_90 -> 270
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 90
            else -> 0
        }
        val bc = backCapture ?: error("Camera not started")
        val fc = frontCapture ?: error("Camera not started")
        val (back, front) = if (activeMode == ActiveMode.DUAL_SIMULTANEOUS) {
            coroutineScope {
                // Both shutters fire together: same moment, one picture.
                val b = async { bc.takeFrame(mirror = false, maxSide = DUAL_FRAME_MAX) }
                val f = async { fc.takeFrame(mirror = true, maxSide = DUAL_FRAME_MAX) }
                b.await() to f.await()
            }
        } else {
            sequentialFrames(bc, fc, onStage)
        }
        onStage("Saving…")
        val uri = withContext(Dispatchers.Default) {
            val combined = composeDual(back, front, spec, turn).withFilter(filter)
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
    private suspend fun sequentialFrames(bc: ImageCapture, fc: ImageCapture, onStage: (String) -> Unit): Pair<Bitmap, Bitmap> {
        val p = provider ?: error("Camera not started")
        onStage("Back photo…")
        val back = bc.takeFrame(mirror = false, maxSide = DUAL_FRAME_MAX)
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
            return back to fc.takeFrame(mirror = true, maxSide = DUAL_FRAME_MAX)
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
    private suspend fun ImageCapture.takeFrame(mirror: Boolean, maxSide: Int): Bitmap = suspendCancellableCoroutine { cont ->
        takePicture(Dispatchers.IO.asExecutor(), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    cont.resume(image.toUprightBitmap(mirror, maxSide))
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

    private fun ImageProxy.toUprightBitmap(mirror: Boolean, maxSide: Int): Bitmap {
        var sample = 1
        var raw = if (format == ImageFormat.JPEG) {
            val buffer = planes[0].buffer
            val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
            // Decode at a reduced size: full-resolution frames would waste memory.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("Could not read the camera frame")
        } else {
            toBitmap()
        }
        // Photo shape (1:1, Full): apply the crop CameraX reports.
        val crop = cropRect
        if (crop.width() > 0 && crop.height() > 0 && (crop.width() < width || crop.height() < height)) {
            val r = Rect(crop.left / sample, crop.top / sample, crop.right / sample, crop.bottom / sample)
            if (r.intersect(0, 0, raw.width, raw.height) && r.width() > 0 && r.height() > 0) {
                val cropped = Bitmap.createBitmap(raw, r.left, r.top, r.width(), r.height())
                if (cropped !== raw) raw.recycle()
                raw = cropped
            }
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

    /** Stitches the panorama frames, applies the filter and saves it. Recycles the frames. */
    suspend fun savePanorama(frames: List<PanoFrame>, filter: PhotoFilter): Shot = withContext(Dispatchers.Default) {
        try {
            val pano = stitchPanorama(frames).withFilter(filter)
            try {
                Shot(Lens.BACK, saveJpeg(pano, "GANESH_${stamp()}_pano"))
            } finally {
                pano.recycle()
            }
        } finally {
            frames.forEach { it.bitmap.recycle() }
        }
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
            locationProvider()?.let { loc ->
                runCatching {
                    resolver.openFileDescriptor(uri, "rw")?.use { fd ->
                        ExifInterface(fd.fileDescriptor).apply { setGpsInfo(loc) }.saveAttributes()
                    }
                }.onFailure { Log.w(TAG, "Could not write the location tag", it) }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private suspend fun ImageCapture.saveTo(name: String): Uri = suspendCancellableCoroutine { cont ->
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, PHOTO_FOLDER)
        }
        val metadata = ImageCapture.Metadata().apply { location = locationProvider() }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ).setMetadata(metadata).build()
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

    // ---- Video ----

    /**
     * Starts recording into [PHOTO_FOLDER]. [onDone] gets the saved video (or the error)
     * once recording stops. Returns false if this mode does not record video.
     */
    fun startRecording(audio: Boolean, onDone: (Result<Shot>) -> Unit): Boolean {
        val vc = videoCapture ?: return false
        if (recording != null) return true
        val lens = when (activeMode) {
            ActiveMode.FRONT -> Lens.FRONT
            ActiveMode.DUAL_VIDEO -> Lens.DUAL
            else -> Lens.BACK
        }
        val tag = if (activeMode == ActiveMode.DUAL_VIDEO) "_dual" else shootMode.fileTag
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "GANESH_${stamp()}$tag")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, PHOTO_FOLDER)
        }
        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .setLocation(locationProvider())
            .build()
        var pending = vc.output.prepareRecording(context, output)
        if (audio) {
            pending = try {
                pending.withAudioEnabled()
            } catch (e: SecurityException) {
                pending
            }
        }
        vc.targetRotation = deviceRotation
        sound.play(MediaActionSound.START_VIDEO_RECORDING)
        recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            if (event is VideoRecordEvent.Finalize) {
                recording = null
                val uri = event.outputResults.outputUri
                if (uri != Uri.EMPTY && event.error != VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA) {
                    onDone(Result.success(Shot(lens, uri, isVideo = true)))
                } else {
                    onDone(Result.failure(event.cause ?: IllegalStateException("Recording failed (code ${event.error})")))
                }
            }
        }
        return true
    }

    fun stopRecording() {
        val r = recording ?: return
        sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
        r.stop()
    }

    /** Moves a finished video file (hyperlapse) into [PHOTO_FOLDER]. */
    suspend fun saveVideoFile(file: File, tag: String): Shot = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "GANESH_${stamp()}$tag")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, PHOTO_FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create the video in Gallery")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("Could not write the video")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            Shot(if (activeMode == ActiveMode.FRONT) Lens.FRONT else Lens.BACK, uri, isVideo = true)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        } finally {
            file.delete()
        }
    }

    fun stop() {
        recording?.stop()
        recording = null
        provider?.unbindAll()
        backCamera = null
        frontCamera = null
        activeMode = null
        analysisExecutor.shutdown()
        sound.release()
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
