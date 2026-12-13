package com.subbu.ganeshcamera.ui

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.Surface
import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import com.subbu.ganeshcamera.camera.DualSpec
import com.subbu.ganeshcamera.camera.dualRects
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import android.view.ScaleGestureDetector
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import kotlin.math.ceil
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.subbu.ganeshcamera.AppViewModel
import com.subbu.ganeshcamera.DualLayout
import com.subbu.ganeshcamera.Sharing
import com.subbu.ganeshcamera.camera.ActiveMode
import com.subbu.ganeshcamera.camera.CameraEngine
import com.subbu.ganeshcamera.camera.CameraMode
import com.subbu.ganeshcamera.camera.Lens
import kotlinx.coroutines.launch

@Composable
fun CameraScreen(mode: CameraMode, vm: AppViewModel) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val p = LocalDeviceProfile.current
    val scope = rememberCoroutineScope()

    val engine = remember { CameraEngine(context, owner) }
    // TextureView-backed previews: they can overlap (picture-in-picture) and be
    // clipped without the z-order glitches SurfaceViews have.
    val backView = remember { newPreviewView(context, engine, Lens.BACK) }
    val frontView = remember { newPreviewView(context, engine, Lens.FRONT) }

    var active by remember { mutableStateOf<ActiveMode?>(null) }
    var busyText by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    val dualSpec = rememberDualSpec(vm, previewSize.width, previewSize.height)

    LaunchedEffect(mode) {
        try {
            active = engine.start(mode, backView, frontView)
        } catch (e: Exception) {
            error = "Could not open the camera: ${e.message}"
        }
    }

    DisposableEffect(Unit) {
        // The screen is locked to portrait, so follow the physical tilt instead:
        // a photo taken with the phone sideways is still saved upright.
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                engine.setDeviceRotation(
                    when (degrees) {
                        in 45 until 135 -> Surface.ROTATION_270
                        in 135 until 225 -> Surface.ROTATION_180
                        in 225 until 315 -> Surface.ROTATION_90
                        else -> Surface.ROTATION_0
                    }
                )
            }
        }
        listener.enable()
        onDispose {
            listener.disable()
            engine.stop()
        }
    }

    fun capture() {
        if (busyText != null || active == null) return
        busyText = "Saving…"
        scope.launch {
            try {
                // Dual: one photo, laid out exactly like the preview at this moment.
                val spec = dualSpec.takeIf { previewSize != IntSize.Zero }
                val shots = engine.capture(spec) { stage -> busyText = stage }
                vm.onCaptured(shots)
            } catch (e: Exception) {
                Toast.makeText(context, "Capture failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                busyText = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // ---- top bar ----
        Row(
            Modifier.fillMaxWidth().height(p.buttonHeight + 12.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(onClick = vm::goHome, modifier = Modifier.height(p.buttonHeight)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                Spacer(Modifier.width(6.dp))
                Text("Home", fontSize = p.bodySize)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                statusText(active),
                color = TextMain, fontSize = p.bodySize, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
        }

        val isDual = active == ActiveMode.DUAL_SIMULTANEOUS || active == ActiveMode.DUAL_SEQUENTIAL
        if (isDual) DualToolbar(vm)

        // ---- preview ----
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black).onSizeChanged { previewSize = it }) {
            when (active) {
                ActiveMode.BACK -> SinglePreview(backView, zoomUiOf(engine, Lens.BACK))
                ActiveMode.FRONT -> SinglePreview(frontView, zoomUiOf(engine, Lens.FRONT))
                ActiveMode.DUAL_SIMULTANEOUS, ActiveMode.DUAL_SEQUENTIAL ->
                    DualPreview(
                        backView, frontView, vm,
                        backZoom = zoomUiOf(engine, Lens.BACK),
                        frontZoom = zoomUiOf(engine, Lens.FRONT),
                        sequential = active == ActiveMode.DUAL_SEQUENTIAL,
                        onFocus = { lens, x, y ->
                            val view = if (lens == Lens.BACK) backView else frontView
                            engine.focus(lens, view.meteringPointFactory.createPoint(x, y))
                        },
                    )
                null -> if (error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
            error?.let {
                Text(it, color = TextMain, modifier = Modifier.align(Alignment.Center).padding(24.dp))
            }
            busyText?.let { BusyOverlay(it) }
        }

        // ---- bottom bar: last photo, shutter, share ----
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = p.padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val thumbSize = p.shutterSize * 0.75f
            Box(
                Modifier.size(thumbSize).clip(RoundedCornerShape(12.dp)).background(Surface1)
                    .clickable(enabled = vm.lastShots.isNotEmpty()) { vm.showLastPhotos() },
            ) {
                vm.lastShots.firstOrNull()?.let {
                    AsyncImage(model = it.uri, contentDescription = "Last photo",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize())
                }
            }
            Box(
                Modifier.size(p.shutterSize).clip(CircleShape).background(Color.White)
                    .border(5.dp, Success, CircleShape)
                    .clickable(enabled = busyText == null && active != null) { capture() },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(p.shutterSize * 0.7f).clip(CircleShape).background(Success))
            }
            IconButton(
                onClick = { Sharing.shareAny(context, vm.lastShots.map { it.uri }) },
                enabled = vm.lastShots.isNotEmpty(),
                modifier = Modifier.size(thumbSize),
            ) {
                Icon(Icons.Filled.Share, "Share last", tint = if (vm.lastShots.isEmpty()) TextMuted else TextMain,
                    modifier = Modifier.size(32.dp))
            }
        }
    }
}

private fun statusText(active: ActiveMode?) = when (active) {
    ActiveMode.BACK -> "Back camera"
    ActiveMode.FRONT -> "Front camera"
    ActiveMode.DUAL_SIMULTANEOUS -> "Dual · live"
    ActiveMode.DUAL_SEQUENTIAL -> "Dual · back, then front"
    null -> "Opening camera…"
}

/** Layout chooser shown under the top bar in Dual mode. */
@Composable
private fun DualToolbar(vm: AppViewModel) {
    val p = LocalDeviceProfile.current
    val options = listOf(
        Triple(DualLayout.SIDE_BY_SIDE, "Side by side", Icons.Filled.ViewColumn),
        Triple(DualLayout.TOP_BOTTOM, "Top / bottom", Icons.Filled.ViewAgenda),
        Triple(DualLayout.PIP, "Picture in picture", Icons.Filled.PictureInPicture),
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            options.forEachIndexed { i, (layout, label, icon) ->
                SegmentedButton(
                    selected = vm.dualLayout == layout,
                    onClick = { vm.chooseDualLayout(layout) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    icon = {},
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
                            // Phones only have room for the icons; tablets get the words too.
                            if (p.deviceClass != DeviceClass.PHONE) {
                                Spacer(Modifier.width(6.dp))
                                Text(label, fontSize = p.bodySize * 0.85f, maxLines = 1)
                            }
                        }
                    },
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = vm::swapDualCameras) {
            Icon(
                if (vm.dualLayout == DualLayout.TOP_BOTTOM) Icons.Filled.SwapVert else Icons.Filled.SwapHoriz,
                contentDescription = "Swap cameras",
            )
            if (p.deviceClass != DeviceClass.PHONE) {
                Spacer(Modifier.width(6.dp))
                Text("Swap", fontSize = p.bodySize * 0.85f)
            }
        }
    }
}

// Dual layout measurements on screen; the saved photo scales them with its size.
private val DUAL_GAP = 3.dp
private val DUAL_MARGIN = 12.dp
private val DUAL_CORNER = 14.dp
private val DUAL_BORDER = 2.dp

@Composable
private fun rememberDualSpec(vm: AppViewModel, width: Int, height: Int): DualSpec {
    val p = LocalDeviceProfile.current
    val density = LocalDensity.current
    return with(density) {
        DualSpec(
            layout = vm.dualLayout, ratio = vm.splitRatio, pipX = vm.pipX, pipY = vm.pipY,
            swapped = vm.dualSwapped, pipWidth = p.pipWidth,
            viewWidth = width, viewHeight = height,
            gapPx = DUAL_GAP.toPx(), marginPx = DUAL_MARGIN.toPx(),
            cornerPx = DUAL_CORNER.toPx(), borderPx = DUAL_BORDER.toPx(),
        )
    }
}

private fun android.graphics.RectF.toComposeRect() = Rect(left, top, right, bottom)

/**
 * Front + back previews in the chosen layout:
 * - Side by side / Top-bottom: drag the divider to resize (25–75%), double-tap it to reset to half.
 * - Picture in picture: drag the small window anywhere; it snaps to the nearer side.
 *
 * Each PreviewView stays at the same place in the composition whatever the layout,
 * and only its position and size change, so switching or dragging never restarts a
 * camera stream (that is what kept the old Kivy app flickering).
 */
@Composable
private fun DualPreview(
    backView: PreviewView,
    frontView: PreviewView,
    vm: AppViewModel,
    backZoom: ZoomUi,
    frontZoom: ZoomUi,
    sequential: Boolean,
    onFocus: (Lens, Float, Float) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF2A2D35))) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val layout = vm.dualLayout
        val ratio = vm.splitRatio

        // Same geometry the saved Dual photo uses, so the photo matches the screen.
        val rects = dualRects(rememberDualSpec(vm, constraints.maxWidth, constraints.maxHeight), w, h)
        val pip = layout == DualLayout.PIP
        val backRect = rects.back.toComposeRect()
        val frontRect = rects.front.toComposeRect()

        val dragPip: (Offset) -> Unit = { d ->
            vm.pipX = (vm.pipX + d.x / rects.pipFreeX).coerceIn(0f, 1f)
            vm.pipY = (vm.pipY + d.y / rects.pipFreeY).coerceIn(0f, 1f)
        }
        val endPipDrag = {
            vm.pipX = if (vm.pipX < 0.5f) 0f else 1f // snap to the nearer side
            vm.saveDualLayout()
        }

        CameraPane(
            backView, backRect, Lens.BACK, "BACK", note = null, zoom = backZoom,
            isPip = pip && vm.dualSwapped, onPipDrag = dragPip, onPipDragEnd = endPipDrag, onFocus = onFocus,
        )
        CameraPane(
            frontView, frontRect, Lens.FRONT, "FRONT",
            note = if (sequential) "Front photo is taken\nright after the back one" else null,
            zoom = frontZoom,
            isPip = pip && !vm.dualSwapped, onPipDrag = dragPip, onPipDragEnd = endPipDrag, onFocus = onFocus,
        )

        if (!pip) {
            SplitHandle(
                vertical = layout == DualLayout.SIDE_BY_SIDE,
                position = if (layout == DualLayout.SIDE_BY_SIDE) w * ratio else h * ratio,
                onDrag = { delta ->
                    val total = if (layout == DualLayout.SIDE_BY_SIDE) w else h
                    vm.splitRatio = (vm.splitRatio + delta / total).coerceIn(0.25f, 0.75f)
                },
                onDragEnd = vm::saveDualLayout,
                onReset = {
                    vm.splitRatio = 0.5f
                    vm.saveDualLayout()
                },
            )
        }
    }
}

@Composable
private fun CameraPane(
    view: PreviewView,
    rect: Rect,
    lens: Lens,
    label: String,
    note: String?,
    zoom: ZoomUi,
    isPip: Boolean,
    onPipDrag: (Offset) -> Unit,
    onPipDragEnd: () -> Unit,
    onFocus: (Lens, Float, Float) -> Unit,
) {
    val density = LocalDensity.current
    val drag by rememberUpdatedState(onPipDrag)
    val dragEnd by rememberUpdatedState(onPipDragEnd)
    val focus by rememberUpdatedState(onFocus)
    val zoomBy by rememberUpdatedState(zoom.by)
    val shape = if (isPip) RoundedCornerShape(14.dp) else RectangleShape
    Box(
        Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(with(density) { rect.width.coerceAtLeast(0f).toDp() }, with(density) { rect.height.coerceAtLeast(0f).toDp() })
            .zIndex(if (isPip) 1f else 0f)
            .shadow(if (isPip) 8.dp else 0.dp, shape)
            .clip(shape)
            .background(Color(0xFF0A0A0A))
            .then(if (isPip) Modifier.border(2.dp, Color.White, shape) else Modifier),
    ) {
        AndroidView({ view }, Modifier.fillMaxSize())
        note?.let {
            Text(
                it, color = TextMuted, fontSize = 11.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(6.dp),
            )
        }
        LensTag(label, Modifier.align(Alignment.TopStart))
        if (isPip) {
            ZoomBadge(zoom.ratio, Modifier.align(Alignment.BottomEnd))
            // Sits on top of the small preview: one finger moves the window,
            // two fingers pinch-zoom its camera, a tap focuses.
            Box(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var dragging = false
                            var pinching = false
                            var travel = Offset.Zero
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } >= 2) {
                                    val factor = event.calculateZoom()
                                    if (factor != 1f) {
                                        pinching = true
                                        zoomBy(factor)
                                        event.changes.forEach { it.consume() }
                                    }
                                } else if (!pinching) {
                                    val pan = event.calculatePan()
                                    if (!dragging) {
                                        travel += pan
                                        dragging = travel.getDistance() > viewConfiguration.touchSlop
                                    }
                                    if (dragging) {
                                        drag(pan)
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                            if (dragging) dragEnd()
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { pos -> focus(lens, pos.x, pos.y) }
                    },
            )
        } else {
            ZoomButtons(zoom, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
        }
    }
}

/** The bar between the two panes; drag to resize, double-tap to go back to half and half. */
@Composable
private fun SplitHandle(
    vertical: Boolean,
    position: Float,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onReset: () -> Unit,
) {
    val density = LocalDensity.current
    val touch = 32.dp
    val touchPx = with(density) { touch.toPx() }
    val dragCb by rememberUpdatedState(onDrag)
    val endCb by rememberUpdatedState(onDragEnd)
    val resetCb by rememberUpdatedState(onReset)
    Box(
        Modifier
            .offset {
                val o = (position - touchPx / 2).roundToInt()
                if (vertical) IntOffset(o, 0) else IntOffset(0, o)
            }
            .then(if (vertical) Modifier.width(touch).fillMaxHeight() else Modifier.height(touch).fillMaxWidth())
            .zIndex(2f)
            .pointerInput(vertical) {
                detectDragGestures(onDragEnd = { endCb() }, onDragCancel = { endCb() }) { change, amount ->
                    change.consume()
                    dragCb(if (vertical) amount.x else amount.y)
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { resetCb() }) },
        contentAlignment = Alignment.Center,
    ) {
        // Grip pill so it's obvious the bar can be dragged.
        Box(
            Modifier
                .then(if (vertical) Modifier.size(6.dp, 48.dp) else Modifier.size(48.dp, 6.dp))
                .shadow(4.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}

@Composable
private fun LensTag(text: String, modifier: Modifier) {
    Text(
        text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.padding(8.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun BoxScope.BusyOverlay(text: String) {
    Column(
        Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Color.White)
        Spacer(Modifier.height(12.dp))
        Text(text, color = Color.White)
    }
}

@SuppressLint("ClickableViewAccessibility")
private fun newPreviewView(context: android.content.Context, engine: CameraEngine, lens: Lens) =
    PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
        // Pinch to zoom this camera; a plain tap focuses.
        var pinched = false
        val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                engine.zoomBy(lens, detector.scaleFactor)
                pinched = true
                return true
            }
        })
        setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> pinched = false
                MotionEvent.ACTION_UP -> if (!pinched) {
                    engine.focus(lens, meteringPointFactory.createPoint(event.x, event.y))
                }
            }
            true
        }
    }

/** Zoom state and actions for one camera, as the preview needs them. */
private class ZoomUi(
    val ratio: Float,
    val presets: List<Float>,
    val set: (Float) -> Unit,
    val by: (Float) -> Unit,
)

private fun zoomUiOf(engine: CameraEngine, lens: Lens) = ZoomUi(
    ratio = engine.zoom[lens] ?: 1f,
    presets = zoomPresets(engine.zoomRange[lens]),
    set = { engine.setZoom(lens, it) },
    by = { engine.zoomBy(lens, it) },
)

/** Quick-zoom buttons for a camera's range: ultra-wide (if any), 1×, then 2× / 5× / 10× as supported. */
private fun zoomPresets(range: ClosedFloatingPointRange<Float>?): List<Float> {
    val min = range?.start ?: 1f
    val max = range?.endInclusive ?: 2f // not opened yet (front in back-then-front Dual)
    val out = mutableListOf<Float>()
    if (min < 0.95f) out += ceil(min * 10f) / 10f
    out += 1f
    listOf(2f, 5f, 10f).filterTo(out) { max >= it }
    return out.take(4)
}

private fun formatZoom(r: Float): String {
    val t = (r * 10f).roundToInt() / 10f
    return if (t % 1f == 0f) t.toInt().toString() else t.toString()
}

/** Row of round zoom buttons; the active one shows the exact zoom (e.g. 2.4×). */
@Composable
private fun ZoomButtons(z: ZoomUi, modifier: Modifier) {
    if (z.presets.size < 2) return // camera has no zoom
    val active = z.presets.lastOrNull { it <= z.ratio + 0.05f } ?: z.presets.first()
    Row(
        modifier.background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        z.presets.forEach { preset ->
            val selected = preset == active
            Box(
                Modifier.size(if (selected) 40.dp else 34.dp).clip(CircleShape)
                    .background(if (selected) Color.White.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.35f))
                    .clickable { z.set(preset) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (selected) formatZoom(z.ratio) + "×" else formatZoom(preset),
                    color = if (selected) Color.Black else Color.White,
                    fontSize = if (selected) 12.sp else 11.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Small read-out for the picture-in-picture window, which is too small for buttons. */
@Composable
private fun ZoomBadge(ratio: Float, modifier: Modifier) {
    if (abs(ratio - 1f) < 0.05f) return
    Text(
        formatZoom(ratio) + "×", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.padding(6.dp).background(Color.White.copy(alpha = 0.9f), CircleShape)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** Single-camera preview: full area, zoom buttons at the bottom. */
@Composable
private fun SinglePreview(view: PreviewView, zoom: ZoomUi) {
    Box(Modifier.fillMaxSize()) {
        AndroidView({ view }, Modifier.fillMaxSize())
        ZoomButtons(zoom, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}
