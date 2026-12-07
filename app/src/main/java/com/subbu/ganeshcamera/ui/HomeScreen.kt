package com.subbu.ganeshcamera.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.CameraFront
import androidx.compose.material.icons.filled.CameraRear
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.subbu.ganeshcamera.camera.CameraCapabilities
import com.subbu.ganeshcamera.camera.CameraMode
import com.subbu.ganeshcamera.camera.DualSupport

@Composable
fun HomeScreen(
    capabilities: CameraCapabilities?,
    hasLastPhotos: Boolean,
    onOpen: (CameraMode) -> Unit,
    onLastPhotos: () -> Unit,
    onExit: () -> Unit,
) {
    val p = LocalDeviceProfile.current
    Column(
        Modifier.fillMaxSize().padding(p.padding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(0.6f))
        Text("Ganesh Camera", fontSize = p.titleSize, fontWeight = FontWeight.Bold, color = TextMain)
        Text("Choose a camera mode", fontSize = p.bodySize, color = TextMuted)
        Spacer(Modifier.height(p.spacing * 2))

        val dualSubtitle = when (capabilities?.dual) {
            null -> "Checking this device…"
            DualSupport.SIMULTANEOUS -> "Front + back live at the same time"
            DualSupport.SEQUENTIAL -> "Back, then front (this device can't run both at once)"
            DualSupport.UNAVAILABLE -> "Needs both a front and a back camera"
        }

        ModeButton("Back Camera", "Main camera", Icons.Filled.CameraRear, Accent,
            enabled = capabilities?.hasBack != false) { onOpen(CameraMode.BACK) }
        Spacer(Modifier.height(p.spacing))
        ModeButton("Front Camera", "Selfie camera", Icons.Filled.CameraFront, Accent,
            enabled = capabilities?.hasFront != false) { onOpen(CameraMode.FRONT) }
        Spacer(Modifier.height(p.spacing))
        ModeButton("Dual Camera", dualSubtitle, Icons.Filled.FlipCameraAndroid, AccentDark,
            enabled = capabilities != null && capabilities.dual != DualSupport.UNAVAILABLE) { onOpen(CameraMode.DUAL) }

        if (hasLastPhotos) {
            Spacer(Modifier.height(p.spacing))
            OutlinedButton(
                onClick = onLastPhotos,
                modifier = Modifier.fillMaxWidth(p.homeButtonWidth).height(p.buttonHeight),
            ) {
                Icon(Icons.Filled.PhotoLibrary, null)
                Spacer(Modifier.width(8.dp))
                Text("Last photos", fontSize = p.bodySize)
            }
        }

        Spacer(Modifier.weight(1f))
        Button(
            onClick = onExit,
            colors = ButtonDefaults.buttonColors(containerColor = Danger),
            modifier = Modifier.fillMaxWidth(p.homeButtonWidth).height(p.buttonHeight),
        ) {
            Icon(Icons.AutoMirrored.Filled.ExitToApp, null)
            Spacer(Modifier.width(8.dp))
            Text("Exit App", fontSize = p.bodySize)
        }
    }
}

@Composable
private fun ModeButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalDeviceProfile.current
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color),
        modifier = Modifier.fillMaxWidth(p.homeButtonWidth).height(p.homeButtonHeight),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start) {
            Icon(icon, null, Modifier.size(32.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, fontSize = p.bodySize, fontWeight = FontWeight.Bold)
                Text(subtitle, fontSize = p.bodySize * 0.8f, color = Color.White.copy(alpha = 0.8f))
            }
        }
    }
}
