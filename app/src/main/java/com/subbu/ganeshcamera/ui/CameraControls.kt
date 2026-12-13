package com.subbu.ganeshcamera.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CaptureRequest
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subbu.ganeshcamera.CameraSettings
import com.subbu.ganeshcamera.camera.AspectChoice
import com.subbu.ganeshcamera.camera.CameraEngine
import com.subbu.ganeshcamera.camera.FlashChoice
import com.subbu.ganeshcamera.camera.PanoProgress
import com.subbu.ganeshcamera.camera.PhotoFilter
import com.subbu.ganeshcamera.camera.ShootMode
import com.subbu.ganeshcamera.camera.TimerChoice
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/** Samsung-style yellow for whatever is switched on. */
val Highlighted = Color(0xFFFFD54F)

enum class Panel { NONE, EXPOSURE, FILTER }

/** Row of quick settings under the top bar; only the ones that apply to this mode are shown. */
@Composable
fun SettingsBar(
    s: CameraSettings,
    shoot: ShootMode,
    frontOnly: Boolean,
    single: Boolean,
    panel: Panel,
    onPanel: (Panel) -> Unit,
    onLocation: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Flash: back camera LED (off / auto / on / torch); selfies get a white screen flash.
        val flashCycle = when {
            frontOnly -> listOf(FlashChoice.OFF, FlashChoice.ON)
            shoot.makesVideo -> listOf(FlashChoice.OFF, FlashChoice.TORCH)
            else -> FlashChoice.entries
        }
        val flash = if (s.flash in flashCycle) s.flash else FlashChoice.OFF
        SettingItem(
            icon = when (flash) {
                FlashChoice.OFF -> Icons.Filled.FlashOff
                FlashChoice.AUTO -> Icons.Filled.FlashAuto
                FlashChoice.ON -> Icons.Filled.FlashOn
                FlashChoice.TORCH -> Icons.Filled.Highlight
            },
            label = if (frontOnly && flash == FlashChoice.ON) "Screen" else flash.label,
            on = flash != FlashChoice.OFF,
        ) {
            s.updateFlash(flashCycle[(flashCycle.indexOf(flash) + 1) % flashCycle.size])
        }
        if (shoot != ShootMode.QR && shoot != ShootMode.PANORAMA && shoot != ShootMode.HYPERLAPSE) {
            SettingItem(
                icon = if (s.timer == TimerChoice.OFF) Icons.Filled.TimerOff else Icons.Filled.Timer,
                label = if (s.timer == TimerChoice.OFF) "Timer" else s.timer.label,
                on = s.timer != TimerChoice.OFF,
            ) {
                s.updateTimer(TimerChoice.entries[(s.timer.ordinal + 1) % TimerChoice.entries.size])
            }
        }
        if (single && shoot.isPhoto) {
            SettingItem(Icons.Filled.AspectRatio, s.aspect.label, on = s.aspect != AspectChoice.R3_4) {
                s.updateAspect(AspectChoice.entries[(s.aspect.ordinal + 1) % AspectChoice.entries.size])
            }
        }
        if (single && (shoot == ShootMode.PHOTO || shoot == ShootMode.PRO)) {
            SettingItem(Icons.Filled.HighQuality, if (s.hiRes) "Hi-res" else "Normal", on = s.hiRes) {
                s.updateHiRes(!s.hiRes)
            }
        }
        if (shoot != ShootMode.PRO && shoot != ShootMode.QR) {
            SettingItem(Icons.Filled.Exposure, "Bright", on = panel == Panel.EXPOSURE) {
                onPanel(if (panel == Panel.EXPOSURE) Panel.NONE else Panel.EXPOSURE)
            }
        }
        if (shoot.isPhoto || shoot == ShootMode.PANORAMA) {
            SettingItem(
                Icons.Filled.FilterVintage,
                if (s.filter == PhotoFilter.NONE) "Filter" else s.filter.label,
                on = s.filter != PhotoFilter.NONE || panel == Panel.FILTER,
            ) {
                onPanel(if (panel == Panel.FILTER) Panel.NONE else Panel.FILTER)
            }
        }
        SettingItem(if (s.grid) Icons.Filled.GridOn else Icons.Filled.GridOff, "Grid", on = s.grid) {
            s.updateGrid(!s.grid)
        }
        SettingItem(Icons.Filled.Straighten, "Level", on = s.level) { s.updateLevel(!s.level) }
        SettingItem(
            if (s.location) Icons.Filled.LocationOn else Icons.Filled.LocationOff,
            "Location",
            on = s.location,
            onClick = onLocation,
        )
    }
}

@Composable
private fun SettingItem(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val tint = if (on) Highlighted else TextMain
    Column(
        Modifier.width(58.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Mode names above the shutter: Photo, Video, Portrait, Night, ... */
@Composable
fun ModeStrip(modes: List<ShootMode>, selected: ShootMode, enabled: Boolean, onSelect: (ShootMode) -> Unit) {
    if (modes.size < 2) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        modes.forEach { m ->
            val sel = m == selected
            Text(
                m.label.uppercase(Locale.ROOT),
                color = when {
                    sel -> Color.Black
                    enabled -> TextMain
                    else -> TextMuted
                },
                fontSize = 13.sp,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.clip(CircleShape)
                    .background(if (sel) Highlighted else Color.Transparent)
                    .clickable(enabled = enabled && !sel) { onSelect(m) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** Brightness (exposure compensation) slider. */
@Composable
fun ExposurePanel(engine: CameraEngine, modifier: Modifier) {
    val range = engine.exposureRange
    PanelBox(modifier) {
        if (range == null || range.first == range.last) {
            Text("This camera can't change brightness", color = TextMain, fontSize = 13.sp)
            return@PanelBox
        }
        val ev = engine.exposureIndex * engine.exposureStep
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Brightness  %+.1f".format(Locale.US, ev),
                color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { engine.setExposure(0) }) { Text("Reset", color = Highlighted) }
        }
        Slider(
            value = engine.exposureIndex.toFloat(),
            onValueChange = { engine.setExposure(it.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0),
            colors = SliderDefaults.colors(thumbColor = Highlighted, activeTrackColor = Highlighted),
        )
    }
}

@Composable
fun FilterPanel(selected: PhotoFilter, onSelect: (PhotoFilter) -> Unit, modifier: Modifier) {
    PanelBox(modifier) {
        ChipRow(null, PhotoFilter.entries.map { it.label to it }, selected, onSelect)
    }
}

private val SHUTTERS = listOf(
    "1/4000" to 250_000L,
    "1/2000" to 500_000L,
    "1/1000" to 1_000_000L,
    "1/500" to 2_000_000L,
    "1/250" to 4_000_000L,
    "1/125" to 8_000_000L,
    "1/60" to 16_666_667L,
    "1/30" to 33_333_333L,
    "1/15" to 66_666_667L,
    "1/8" to 125_000_000L,
    "1/4" to 250_000_000L,
    "1/2" to 500_000_000L,
    "1 s" to 1_000_000_000L,
)

private val WHITE_BALANCE = listOf(
    "Auto" to CaptureRequest.CONTROL_AWB_MODE_AUTO,
    "Sunny" to CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
    "Cloudy" to CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
    "Bulb" to CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,
    "Tube" to CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT,
)

/** Pro mode: manual ISO, shutter speed, white balance and focus. */
@Composable
fun ProPanel(engine: CameraEngine, modifier: Modifier) {
    val caps = engine.proCaps
    val s = engine.pro
    PanelBox(modifier) {
        if (caps == null) {
            Text("Opening Pro controls…", color = TextMain, fontSize = 13.sp)
            return@PanelBox
        }
        if (caps.manualSensor) {
            val isoMin = caps.isoMin ?: 50
            val isoMax = caps.isoMax ?: 3200
            val isos = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400).filter { it in isoMin..isoMax }
            ChipRow("ISO", listOf("Auto" to null) + isos.map { it.toString() to it }, s.iso) {
                engine.updatePro(s.copy(iso = it))
            }
            val sMin = caps.shutterMinNs ?: 0L
            val sMax = caps.shutterMaxNs ?: Long.MAX_VALUE
            val speeds = SHUTTERS.filter { it.second in sMin..sMax }
            ChipRow("Speed", listOf("Auto" to null) + speeds.map { it.first to it.second }, s.shutterNs) {
                engine.updatePro(s.copy(shutterNs = it))
            }
        } else {
            Text("This camera has no manual ISO / speed", color = TextMuted, fontSize = 12.sp)
        }
        ChipRow("WB", WHITE_BALANCE, s.wb) { engine.updatePro(s.copy(wb = it)) }
        if (caps.minFocus > 0f) {
            val focus = listOf("∞" to 0f, "3 m" to 0.33f, "1 m" to 1f, "50 cm" to 2f, "20 cm" to 5f)
                .filter { it.second <= caps.minFocus } + ("Macro" to caps.minFocus)
            ChipRow("Focus", listOf("Auto" to null) + focus.map { it.first to it.second }, s.focus) {
                engine.updatePro(s.copy(focus = it))
            }
        }
    }
}

@Composable
private fun <T> ChipRow(title: String?, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (title != null) {
            Text(title, color = TextMuted, fontSize = 11.sp, modifier = Modifier.width(40.dp))
        }
        options.forEach { (label, value) ->
            val sel = value == selected
            Text(
                label,
                color = if (sel) Color.Black else TextMain,
                fontSize = 12.sp,
                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.clip(CircleShape)
                    .background(if (sel) Highlighted else Color.White.copy(alpha = 0.12f))
                    .clickable { onSelect(value) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun PanelBox(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(8.dp)
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) { content() }
}

/** Rule-of-thirds lines. */
@Composable
fun GridOverlay(modifier: Modifier) {
    Canvas(modifier) {
        val c = Color.White.copy(alpha = 0.45f)
        val w = 1.dp.toPx()
        for (i in 1..2) {
            val x = size.width * i / 3f
            val y = size.height * i / 3f
            drawLine(c, Offset(x, 0f), Offset(x, size.height), w)
            drawLine(c, Offset(0f, y), Offset(size.width, y), w)
        }
    }
}

/** Horizon line from the gravity sensor; turns green when the phone is level. */
@Composable
fun LevelOverlay(modifier: Modifier) {
    val context = LocalContext.current
    var roll by remember { mutableFloatStateOf(0f) }
    var flat by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val x = e.values[0]
                val y = e.values[1]
                val z = e.values[2]
                flat = abs(z) > 8.5f
                val angle = Math.toDegrees(atan2(-x.toDouble(), y.toDouble())).toFloat()
                // Held sideways: measure against the nearest quarter turn.
                roll = angle - (angle / 90f).roundToInt() * 90f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sm != null && sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm?.unregisterListener(listener) }
    }
    if (flat) return
    Canvas(modifier) {
        val c = center
        val level = abs(roll) < 1.5f
        val color = if (level) Color(0xFF4CD964) else Color.White
        val len = size.width * 0.16f
        val stroke = 2.5.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.6f), Offset(c.x - len * 1.5f, c.y), Offset(c.x - len * 1.15f, c.y), stroke)
        drawLine(Color.White.copy(alpha = 0.6f), Offset(c.x + len * 1.15f, c.y), Offset(c.x + len * 1.5f, c.y), stroke)
        rotate(-roll, c) {
            drawLine(color, Offset(c.x - len, c.y), Offset(c.x + len, c.y), stroke)
        }
    }
}

/** Big centred number, for the self-timer countdown and burst count. */
@Composable
fun BigNumber(text: String, modifier: Modifier) {
    Text(
        text, color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.background(Color.Black.copy(alpha = 0.35f), CircleShape).padding(horizontal = 28.dp, vertical = 4.dp),
    )
}

/** Red dot + elapsed time while recording. */
@Composable
fun RecordingBadge(seconds: Int, extra: String?, modifier: Modifier) {
    Row(
        modifier.padding(8.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFE53935)))
        Spacer(Modifier.width(8.dp))
        Text(
            "%d:%02d".format(Locale.US, seconds / 60, seconds % 60) + (extra?.let { "  ·  $it" } ?: ""),
            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

/** What a QR code says, with Open / Copy / Share / Scan again. */
@Composable
fun QrCard(text: String, onOpen: (() -> Unit)?, onCopy: () -> Unit, onShare: () -> Unit, onAgain: () -> Unit, modifier: Modifier) {
    PanelBox(modifier) {
        Text("QR code", color = Highlighted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(text, color = TextMain, fontSize = 15.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (onOpen != null) TextButton(onClick = onOpen) { Text("Open", color = Highlighted) }
            TextButton(onClick = onCopy) { Text("Copy", color = TextMain) }
            TextButton(onClick = onShare) { Text("Share", color = TextMain) }
            TextButton(onClick = onAgain) { Text("Scan again", color = TextMain) }
        }
    }
}

/** Panorama instructions and progress. */
@Composable
fun PanoramaGuide(progress: PanoProgress?, modifier: Modifier) {
    PanelBox(modifier) {
        val text = when {
            progress == null -> "Tap the shutter, then turn slowly to the right →"
            progress.wrongWay -> "Turn the other way: to the right →"
            else -> "Keep turning slowly to the right →   tap to finish"
        }
        Text(text, color = TextMain, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        if (progress != null) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { progress.fraction },
                color = Highlighted,
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
            )
        }
    }
}

enum class ShutterLook { PHOTO, VIDEO, RECORDING, DISABLED }

@Composable
fun ShutterButton(look: ShutterLook, size: Dp, modifier: Modifier) {
    val ring = when (look) {
        ShutterLook.DISABLED -> TextMuted
        ShutterLook.PHOTO -> Success
        else -> Color(0xFFE53935)
    }
    Box(
        modifier.size(size).clip(CircleShape).background(Color.White).border(5.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when (look) {
            ShutterLook.PHOTO -> Box(Modifier.size(size * 0.7f).clip(CircleShape).background(Success))
            ShutterLook.VIDEO -> Box(Modifier.size(size * 0.6f).clip(CircleShape).background(Color(0xFFE53935)))
            ShutterLook.RECORDING -> Box(Modifier.size(size * 0.36f).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)))
            ShutterLook.DISABLED -> Box(Modifier.size(size * 0.7f).clip(CircleShape).background(TextMuted))
        }
    }
}
