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
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ViewAgenda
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
                val shots = engine.capture { stage -> busyText = stage }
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
            if (active == ActiveMode.DUAL_SIMULTANEOUS || active == ActiveMode.DUAL_SEQUENTIAL) {
                val pip = vm.dualLayout == DualLayout.PIP
                IconButton(onClick = { vm.dualLayout = if (pip) DualLayout.SPLIT else DualLayout.PIP }) {
                    Icon(
                        if (pip) Icons.Filled.ViewAgenda else Icons.Filled.PictureInPicture,
                        contentDescription = if (pip) "Split screen" else "Picture in picture",
                        tint = TextMain,
                    )
                }
            }
        }

        // ---- preview ----
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
            when (active) {
                ActiveMode.BACK -> AndroidView({ backView }, Modifier.fillMaxSize())
                ActiveMode.FRONT -> AndroidView({ frontView }, Modifier.fillMaxSize())
                ActiveMode.DUAL_SIMULTANEOUS, ActiveMode.DUAL_SEQUENTIAL ->
                    DualPreview(backView, frontView, vm.dualLayout, active == ActiveMode.DUAL_SEQUENTIAL)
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

/**
 * Both PreviewViews stay at the same place in the composition while the layout
 * switches between picture-in-picture and split, so the views (and their camera
 * streams) are never torn down when you toggle.
 */
@Composable
private fun DualPreview(backView: PreviewView, frontView: PreviewView, layout: DualLayout, sequential: Boolean) {
    val p = LocalDeviceProfile.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = layout == DualLayout.SPLIT
        val half = maxHeight / 2
        val pipW = maxWidth * p.pipWidth
        val pipH = pipW * 4f / 3f

        val backMod = if (split) Modifier.align(Alignment.TopCenter).fillMaxWidth().height(half - 1.dp)
        else Modifier.fillMaxSize()
        val frontMod = if (split) Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(half - 1.dp)
        else Modifier.align(Alignment.TopEnd).padding(12.dp).size(pipW, pipH)
            .clip(RoundedCornerShape(14.dp)).border(2.dp, Color.White, RoundedCornerShape(14.dp))

        Box(backMod) {
            AndroidView({ backView }, Modifier.fillMaxSize())
            LensTag("BACK", Modifier.align(if (split) Alignment.TopStart else Alignment.BottomStart))
        }
        Box(frontMod.background(Color(0xFF0A0A0A))) {
            AndroidView({ frontView }, Modifier.fillMaxSize())
            if (sequential) {
                Text(
                    "Front photo is taken\nright after the back one",
                    color = TextMuted, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(6.dp),
                )
            }
            LensTag("FRONT", Modifier.align(Alignment.BottomStart))
        }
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
        // Tap to focus.
        setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                engine.focus(lens, meteringPointFactory.createPoint(event.x, event.y))
            }
            true
        }
    }
