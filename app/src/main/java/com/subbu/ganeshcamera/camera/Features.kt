package com.subbu.ganeshcamera.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.hardware.camera2.CaptureRequest
import androidx.camera.extensions.ExtensionMode

/** Shooting modes, like the mode strip of the Samsung camera. */
enum class ShootMode(val label: String) {
    PHOTO("Photo"),
    VIDEO("Video"),
    PORTRAIT("Portrait"),
    NIGHT("Night"),
    HDR("HDR"),
    RETOUCH("Retouch"),
    PRO("Pro"),
    PANORAMA("Panorama"),
    SLOW_MO("Slow-mo"),
    HYPERLAPSE("Hyperlapse"),
    QR("QR scan");

    /** Samsung's own processing, offered to apps as a CameraX extension. */
    val extension: Int?
        get() = when (this) {
            PORTRAIT -> ExtensionMode.BOKEH
            NIGHT -> ExtensionMode.NIGHT
            HDR -> ExtensionMode.HDR
            RETOUCH -> ExtensionMode.FACE_RETOUCH
            else -> null
        }

    /** Recorded by CameraX's video recorder (hyperlapse has its own encoder). */
    val isVideo get() = this == VIDEO || this == SLOW_MO

    /** Anything that makes a video file. */
    val makesVideo get() = isVideo || this == HYPERLAPSE

    /** Modes that take an ordinary still photo with ImageCapture. */
    val isPhoto get() = this == PHOTO || this == PRO || extension != null

    /** Short file-name tag. */
    val fileTag: String
        get() = when (this) {
            PHOTO, VIDEO -> ""
            SLOW_MO -> "_slowmo"
            else -> "_" + name.lowercase()
        }
}

enum class FlashChoice(val label: String) { OFF("Off"), AUTO("Auto"), ON("On"), TORCH("Torch") }

/** Photo shape, as width : height on the portrait screen. */
enum class AspectChoice(val label: String) { R3_4("3:4"), R9_16("9:16"), R1_1("1:1"), FULL("Full") }

enum class TimerChoice(val seconds: Int, val label: String) { OFF(0, "Off"), S3(3, "3s"), S10(10, "10s") }

enum class PhotoFilter(val label: String) {
    NONE("Original"), VIVID("Vivid"), WARM("Warm"), COOL("Cool"), MONO("B&W"), SEPIA("Sepia"), FADE("Fade");

    fun colorMatrix(): ColorMatrix? = when (this) {
        NONE -> null
        VIVID -> ColorMatrix().apply { setSaturation(1.45f) }
        WARM -> ColorMatrix(
            floatArrayOf(
                1.10f, 0f, 0f, 0f, 10f,
                0f, 1.02f, 0f, 0f, 0f,
                0f, 0f, 0.88f, 0f, -5f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        COOL -> ColorMatrix(
            floatArrayOf(
                0.90f, 0f, 0f, 0f, -5f,
                0f, 1.00f, 0f, 0f, 0f,
                0f, 0f, 1.12f, 0f, 10f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        MONO -> ColorMatrix().apply { setSaturation(0f) }
        SEPIA -> ColorMatrix().apply {
            setSaturation(0f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1.07f, 0f, 0f, 0f, 12f,
                        0f, 0.95f, 0f, 0f, 0f,
                        0f, 0f, 0.78f, 0f, -12f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
        FADE -> ColorMatrix().apply {
            setSaturation(0.75f)
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        0.85f, 0f, 0f, 0f, 30f,
                        0f, 0.85f, 0f, 0f, 30f,
                        0f, 0f, 0.85f, 0f, 30f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
    }

    /** Paint for a live preview layer, or null for no filter. */
    fun paint(): Paint? = colorMatrix()?.let { m -> Paint().apply { colorFilter = ColorMatrixColorFilter(m) } }
}

/** Returns a filtered copy and recycles the original (or returns it untouched for NONE). */
fun Bitmap.withFilter(filter: PhotoFilter): Bitmap {
    val paint = filter.paint() ?: return this
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(this, 0f, 0f, paint)
    recycle()
    return out
}

/** What the camera allows in Pro mode. */
data class ProCaps(
    val isoMin: Int?,
    val isoMax: Int?,
    val shutterMinNs: Long?,
    val shutterMaxNs: Long?,
    /** In diopters; 0 means fixed focus. */
    val minFocus: Float,
    /** Manual ISO / shutter speed allowed. */
    val manualSensor: Boolean,
)

/** Pro settings; null means automatic. */
data class ProSettings(
    val iso: Int? = null,
    val shutterNs: Long? = null,
    val wb: Int = CaptureRequest.CONTROL_AWB_MODE_AUTO,
    /** Diopters (1 / metres); 0 = infinity. */
    val focus: Float? = null,
)
