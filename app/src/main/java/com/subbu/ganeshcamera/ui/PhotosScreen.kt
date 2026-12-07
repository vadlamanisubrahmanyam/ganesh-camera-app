package com.subbu.ganeshcamera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.subbu.ganeshcamera.Sharing
import com.subbu.ganeshcamera.camera.Shot

/** The photo(s) just taken: one, or back + front after a Dual capture. */
@Composable
fun PhotosScreen(shots: List<Shot>, onBack: () -> Unit) {
    val context = LocalContext.current
    val p = LocalDeviceProfile.current
    val uris = shots.map { it.uri }
    // Tablets have room side by side; on a portrait phone, stacking keeps each photo larger.
    val sideBySide = p.deviceClass != DeviceClass.PHONE

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(onClick = onBack, modifier = Modifier.height(p.buttonHeight)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                Spacer(Modifier.width(6.dp))
                Text("Camera", fontSize = p.bodySize)
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (shots.size == 1) "Saved to Gallery" else "${shots.size} photos saved to Gallery",
                color = TextMuted, fontSize = p.bodySize,
            )
        }

        val photos: @Composable (Modifier) -> Unit = { mod ->
            shots.forEach { shot -> PhotoCard(shot, showLabel = shots.size > 1, modifier = mod) }
        }
        if (sideBySide) {
            Row(Modifier.weight(1f).fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                photos(Modifier.weight(1f).fillMaxSize())
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                photos(Modifier.weight(1f).fillMaxSize())
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ShareButton("WhatsApp", Icons.AutoMirrored.Filled.Chat, WhatsAppGreen, Modifier.weight(1f)) {
                Sharing.shareTo(context, uris, Sharing.WHATSAPP, "WhatsApp")
            }
            ShareButton("Gmail", Icons.Filled.Email, GmailRed, Modifier.weight(1f)) {
                Sharing.shareTo(context, uris, Sharing.GMAIL, "Gmail")
            }
            ShareButton("More", Icons.Filled.Share, Accent, Modifier.weight(1f)) {
                Sharing.shareAny(context, uris)
            }
        }
    }
}

@Composable
private fun PhotoCard(shot: Shot, showLabel: Boolean, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
        AsyncImage(
            model = shot.uri,
            contentDescription = "${shot.lens.label} photo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        if (showLabel) {
            Text(
                shot.lens.label.uppercase(), color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun ShareButton(text: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalDeviceProfile.current
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = color),
        modifier = modifier.height(p.buttonHeight),
    ) {
        Icon(icon, null)
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = p.bodySize)
    }
}
