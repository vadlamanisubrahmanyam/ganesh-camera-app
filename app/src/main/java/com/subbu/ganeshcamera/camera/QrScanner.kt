package com.subbu.ganeshcamera.camera

import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Looks for a QR code in each camera frame (brightness plane only) and reports the first one found. */
class QrScanner(private val onFound: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val reader = QRCodeReader()
    private val main = Handler(Looper.getMainLooper())
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)

    /** Set after a hit so the same code is not reported again; clear it to scan again. */
    @Volatile
    var paused = false

    override fun analyze(image: ImageProxy) {
        try {
            if (paused) return
            val plane = image.planes[0]
            val buffer = plane.buffer
            val data = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val stride = plane.rowStride
            val source = PlanarYUVLuminanceSource(data, stride, image.height, 0, 0, image.width, image.height, false)
            val text = try {
                reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
            } catch (_: ReaderException) {
                null
            } finally {
                reader.reset()
            }
            if (!text.isNullOrEmpty()) {
                paused = true
                main.post { onFound(text) }
            }
        } catch (_: Exception) {
            // A bad frame: try the next one.
        } finally {
            image.close()
        }
    }
}
