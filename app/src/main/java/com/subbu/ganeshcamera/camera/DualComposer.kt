package com.subbu.ganeshcamera.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.subbu.ganeshcamera.DualLayout
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Everything needed to lay out the two cameras, measured on the live preview.
 * The same numbers drive both the on-screen preview and the saved Dual photo,
 * so the photo matches what was on screen when the shutter was pressed.
 */
data class DualSpec(
    val layout: DualLayout,
    /** Share of the space the first pane takes in side-by-side / top-bottom. */
    val ratio: Float,
    /** Picture-in-picture position as fractions of the free space. */
    val pipX: Float,
    val pipY: Float,
    /** false: back camera first (left / top / full); true: front camera first. */
    val swapped: Boolean,
    /** PiP window width as a share of the preview width. */
    val pipWidth: Float,
    /** Preview size in pixels; the sizes below are in the same pixels. */
    val viewWidth: Int,
    val viewHeight: Int,
    val gapPx: Float,
    val marginPx: Float,
    val cornerPx: Float,
    val borderPx: Float,
)

data class DualRects(
    val back: RectF,
    val front: RectF,
    /** Which camera is in the small window, or null in the split layouts. */
    val pipLens: Lens?,
    /** Room the PiP window can move in (for dragging). */
    val pipFreeX: Float,
    val pipFreeY: Float,
)

/** Pane positions for an area [w] x [h]; sizes scale with the area so a bigger photo keeps the same look. */
fun dualRects(spec: DualSpec, w: Float, h: Float): DualRects {
    val s = if (spec.viewWidth > 0) w / spec.viewWidth else 1f
    val gap = spec.gapPx * s
    val margin = spec.marginPx * s

    val pipW = w * spec.pipWidth
    val pipH = (pipW * 4f / 3f).coerceAtMost(h - 2 * margin)
    val freeX = (w - pipW - 2 * margin).coerceAtLeast(1f)
    val freeY = (h - pipH - 2 * margin).coerceAtLeast(1f)

    val first: RectF
    val second: RectF
    when (spec.layout) {
        DualLayout.SIDE_BY_SIDE -> {
            val split = w * spec.ratio
            first = RectF(0f, 0f, split - gap / 2, h)
            second = RectF(split + gap / 2, 0f, w, h)
        }
        DualLayout.TOP_BOTTOM -> {
            val split = h * spec.ratio
            first = RectF(0f, 0f, w, split - gap / 2)
            second = RectF(0f, split + gap / 2, w, h)
        }
        DualLayout.PIP -> {
            val x = margin + freeX * spec.pipX
            val y = margin + freeY * spec.pipY
            first = RectF(0f, 0f, w, h)
            second = RectF(x, y, x + pipW, y + pipH)
        }
    }
    val pipLens = when {
        spec.layout != DualLayout.PIP -> null
        spec.swapped -> Lens.BACK
        else -> Lens.FRONT
    }
    return if (spec.swapped) DualRects(second, first, pipLens, freeX, freeY)
    else DualRects(first, second, pipLens, freeX, freeY)
}

/** Long side of the saved Dual photo, in pixels. */
private const val DUAL_LONG_SIDE = 2560

/**
 * Draws the back and front frames (already upright, as shown on screen) into one
 * picture laid out like the preview, then turns it upright for how the phone was held.
 *
 * @param rotateDegrees clockwise rotation to apply to the finished picture.
 */
fun composeDual(back: Bitmap, front: Bitmap, spec: DualSpec, rotateDegrees: Int): Bitmap {
    val aspect = spec.viewWidth.toFloat() / spec.viewHeight.coerceAtLeast(1)
    val (w, h) = if (aspect <= 1f) {
        (DUAL_LONG_SIDE * aspect).roundToInt() to DUAL_LONG_SIDE
    } else {
        DUAL_LONG_SIDE to (DUAL_LONG_SIDE / aspect).roundToInt()
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.rgb(42, 45, 53)) // the divider colour seen on screen

    val rects = dualRects(spec, w.toFloat(), h.toFloat())
    val s = w.toFloat() / spec.viewWidth.coerceAtLeast(1)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun drawPane(bmp: Bitmap, r: RectF, pip: Boolean) {
        // Centre-crop, like the preview's FILL_CENTER.
        val scale = max(r.width() / bmp.width, r.height() / bmp.height)
        val sw = r.width() / scale
        val sh = r.height() / scale
        val src = Rect(
            ((bmp.width - sw) / 2).roundToInt(), ((bmp.height - sh) / 2).roundToInt(),
            ((bmp.width + sw) / 2).roundToInt(), ((bmp.height + sh) / 2).roundToInt(),
        )
        if (!pip) {
            canvas.drawBitmap(bmp, src, r, paint)
            return
        }
        val corner = spec.cornerPx * s
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(r, corner, corner, Path.Direction.CW) })
        canvas.drawBitmap(bmp, src, r, paint)
        canvas.restore()
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = spec.borderPx * s
        }
        canvas.drawRoundRect(r, corner, corner, border)
    }

    // The full-screen camera first, so the small window lands on top.
    if (rects.pipLens == Lens.BACK) {
        drawPane(front, rects.front, pip = false)
        drawPane(back, rects.back, pip = true)
    } else {
        drawPane(back, rects.back, pip = false)
        drawPane(front, rects.front, pip = rects.pipLens == Lens.FRONT)
    }

    if (rotateDegrees % 360 == 0) return out
    val turned = Bitmap.createBitmap(out, 0, 0, w, h, Matrix().apply { postRotate(rotateDegrees.toFloat()) }, true)
    out.recycle()
    return turned
}
