package com.subbu.ganeshcamera.camera

import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.io.File

/**
 * Hyperlapse: keeps one camera frame every [speed]/30 s and writes it as the next frame of
 * a 30 fps video, so the video plays [speed] times faster than real life.
 * Frames are drawn onto the H.264 encoder's input surface; timestamps are set by frame
 * number, so the speed-up does not depend on when frames happened to arrive.
 */
class HyperlapseRecorder(
    private val speed: Int = 8,
    private val onFrames: (Int) -> Unit,
) : ImageAnalysis.Analyzer {
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private var file: File? = null
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var muxing = false
    private var written = 0
    private var lastNs = 0L
    private var width = 0
    private var height = 0

    private val intervalNs get() = speed * 1_000_000_000L / FPS

    fun start(out: File) = synchronized(lock) {
        releaseLocked()
        out.delete()
        file = out
        written = 0
        lastNs = 0L
        running = true
    }

    /** Finishes the video; returns the file, or null when nothing usable was recorded. */
    fun stop(): File? = synchronized(lock) {
        running = false
        val c = codec ?: return null
        try {
            c.signalEndOfInputStream()
            drain(true)
        } catch (e: Exception) {
            Log.w(TAG, "Hyperlapse finish failed", e)
        }
        val ok = written >= 2
        releaseLocked()
        if (ok) file else null.also { file?.delete() }
    }

    fun cancel() = synchronized(lock) {
        running = false
        releaseLocked()
        file?.delete()
    }

    override fun analyze(image: ImageProxy) {
        try {
            synchronized(lock) {
                if (!running) return
                val ts = image.imageInfo.timestamp
                if (lastNs != 0L && ts - lastNs < intervalNs) return
                lastNs = ts
                val bmp = image.uprightBitmap()
                try {
                    if (codec == null) setup(bmp.width, bmp.height)
                    val s = surface ?: return
                    val canvas = s.lockHardwareCanvas()
                    canvas.drawBitmap(bmp, null, Rect(0, 0, width, height), null)
                    s.unlockCanvasAndPost(canvas)
                } finally {
                    bmp.recycle()
                }
                drain(false)
                val n = written
                main.post { onFrames(n) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Hyperlapse frame failed", e)
        } finally {
            image.close()
        }
    }

    private fun setup(w: Int, h: Int) {
        // Encoders want sizes in multiples of 16.
        width = w / 16 * 16
        height = h / 16 * 16
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = c.createInputSurface()
        c.start()
        codec = c
        muxer = MediaMuxer(requireNotNull(file).path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        track = -1
        muxing = false
    }

    private fun drain(endOfStream: Boolean) {
        val c = codec ?: return
        val m = muxer ?: return
        val info = MediaCodec.BufferInfo()
        var idle = 0
        while (true) {
            val index = c.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++idle > 300) return
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = m.addTrack(c.outputFormat)
                    m.start()
                    muxing = true
                }
                index >= 0 -> {
                    val buffer = c.getOutputBuffer(index)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (buffer != null && !config && info.size > 0 && muxing) {
                        info.presentationTimeUs = written * 1_000_000L / FPS
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        m.writeSampleData(track, buffer, info)
                        written++
                    }
                    c.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun releaseLocked() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { surface?.release() }
        if (muxing) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        codec = null
        surface = null
        muxer = null
        muxing = false
        track = -1
    }

    companion object {
        private const val TAG = "Hyperlapse"
        private const val FPS = 30
    }
}
