package com.subbu.ganeshcamera.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns an RGBA analysis frame upright for the portrait screen. */
internal fun ImageProxy.uprightBitmap(): Bitmap {
    val raw = toBitmap()
    val degrees = imageInfo.rotationDegrees
    if (degrees == 0) return raw
    val m = Matrix().apply { postRotate(degrees.toFloat()) }
    val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    if (out !== raw) raw.recycle()
    return out
}

/** One kept frame of the sweep and where it sits in the panorama (pixels). */
class PanoFrame(val bitmap: Bitmap, val x: Int, val y: Int)

data class PanoProgress(
    /** 0..1 of the longest panorama. */
    val fraction: Float,
    val frames: Int,
    /** The phone is moving the wrong way. */
    val wrongWay: Boolean,
    /** Enough frames: the sweep ends by itself. */
    val done: Boolean,
)

/**
 * Panorama sweep: the user turns the phone slowly to the right while frames stream in.
 * Each frame is matched against the previous one (small grey copies, brute-force shift
 * search) to learn how far the view moved; a frame is kept every third of a frame width.
 * The kept frames are then laid side by side with soft seams by [stitchPanorama].
 *
 * Simpler than Samsung's panorama (no lens-curvature correction), but needs no extra library.
 */
class PanoramaRecorder(private val onProgress: (PanoProgress) -> Unit) : ImageAnalysis.Analyzer {
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private var running = false
    private val frames = mutableListOf<PanoFrame>()
    private var prev: IntArray? = null
    private var smallW = SMALL_W
    private var smallH = 0
    private var scale = 1f
    private var posX = 0f
    private var posY = 0f
    private var lastKeyX = 0f

    fun start() = synchronized(lock) {
        clearLocked()
        running = true
    }

    /** Ends the sweep and hands over the kept frames (the caller recycles them). */
    fun finish(): List<PanoFrame> = synchronized(lock) {
        running = false
        val out = frames.toList()
        frames.clear()
        prev = null
        out
    }

    fun cancel() = synchronized(lock) {
        running = false
        clearLocked()
    }

    private fun clearLocked() {
        frames.forEach { it.bitmap.recycle() }
        frames.clear()
        prev = null
        posX = 0f
        posY = 0f
        lastKeyX = 0f
    }

    override fun analyze(image: ImageProxy) {
        try {
            synchronized(lock) {
                if (!running) return
                val frame = image.uprightBitmap()
                val small = Bitmap.createScaledBitmap(frame, SMALL_W, (SMALL_W * frame.height / frame.width.toFloat()).roundToInt(), true)
                val luma = small.toLuma()
                smallH = small.height
                small.recycle()
                val previous = prev
                prev = luma
                if (previous == null) {
                    scale = frame.width / SMALL_W.toFloat()
                    frames += PanoFrame(frame, 0, 0)
                    report(false)
                    return
                }
                val (dx, dy) = bestShift(previous, luma, smallW, smallH)
                posX += dx
                posY += dy
                if (posX - lastKeyX >= smallW * KEEP_EVERY && frames.size < MAX_FRAMES) {
                    lastKeyX = posX
                    frames += PanoFrame(frame, (posX * scale).roundToInt(), (posY * scale).roundToInt())
                } else {
                    frame.recycle()
                }
                report(posX < -smallW * 0.2f)
            }
        } finally {
            image.close()
        }
    }

    private fun report(wrongWay: Boolean) {
        val n = frames.size
        val p = PanoProgress(
            fraction = (posX / (smallW * KEEP_EVERY * (MAX_FRAMES - 1))).coerceIn(0f, 1f),
            frames = n,
            wrongWay = wrongWay,
            done = n >= MAX_FRAMES,
        )
        main.post { onProgress(p) }
    }

    private fun Bitmap.toLuma(): IntArray {
        val px = IntArray(width * height)
        getPixels(px, 0, width, 0, 0, width, height)
        for (i in px.indices) {
            val c = px[i]
            px[i] = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
        }
        return px
    }

    /** (dx, dy) such that the new frame at (x, y) shows what the old one had at (x + dx, y + dy). */
    private fun bestShift(a: IntArray, b: IntArray, w: Int, h: Int): Pair<Float, Float> {
        var best = Long.MAX_VALUE
        var bdx = 0
        var bdy = 0
        for (dy in -MAX_DY..MAX_DY) {
            for (dx in -MAX_DX..MAX_DX) {
                val x0 = max(0, -dx)
                val x1 = min(w, w - dx)
                val y0 = max(0, -dy)
                val y1 = min(h, h - dy)
                if (x1 - x0 < w / 2 || y1 - y0 < h / 2) continue
                var sum = 0L
                var n = 0
                var y = y0
                while (y < y1) {
                    val rb = y * w
                    val ra = (y + dy) * w + dx
                    var x = x0
                    while (x < x1) {
                        sum += abs(b[rb + x] - a[ra + x])
                        n++
                        x += 2
                    }
                    y += 2
                }
                val cost = sum * 1024 / max(n, 1)
                if (cost < best) {
                    best = cost
                    bdx = dx
                    bdy = dy
                }
            }
        }
        return bdx.toFloat() to bdy.toFloat()
    }

    companion object {
        private const val SMALL_W = 96
        private const val MAX_DX = 24
        private const val MAX_DY = 6
        private const val KEEP_EVERY = 0.33f
        const val MAX_FRAMES = 12
    }
}

/** Lays the frames out side by side, keeps only the rows all of them share, and blends the seams. */
fun stitchPanorama(frames: List<PanoFrame>): Bitmap {
    require(frames.isNotEmpty()) { "No panorama frames" }
    val w = frames[0].bitmap.width
    val h = frames[0].bitmap.height
    val top = frames.maxOf { it.y }
    val bottom = frames.minOf { it.y } + h
    val height = (bottom - top).coerceAtLeast(h / 2)
    val width = frames.last().x + w
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(android.graphics.Color.BLACK)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    val fade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    frames.forEachIndexed { i, f ->
        val left = f.x.toFloat()
        val topPx = (f.y - top).toFloat()
        if (i == 0) {
            canvas.drawBitmap(f.bitmap, left, topPx, paint)
        } else {
            // Fade the new frame in across the part it shares with the previous one.
            val overlap = frames[i - 1].x + w - f.x
            val feather = min(overlap, w / 4).coerceAtLeast(1).toFloat()
            val bounds = RectF(left, topPx, left + w, topPx + h)
            val layer = canvas.saveLayer(bounds, null)
            canvas.drawBitmap(f.bitmap, left, topPx, paint)
            fade.shader = LinearGradient(left, 0f, left + feather, 0f, 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(bounds, fade)
            canvas.restoreToCount(layer)
        }
    }
    return out
}
