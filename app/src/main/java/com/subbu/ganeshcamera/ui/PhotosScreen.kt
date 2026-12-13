package com.subbu.ganeshcamera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.PlayArrow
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

/** What was just taken: one photo or video, or a whole burst. Tap an item to open it full screen. */
@Composable
fun PhotosScreen(shots: List<Shot>, onBack: () -> Unit) {
    val context = LocalContext.current
    val p = LocalDeviceProfile.current
    val uris = shots.map { it.uri }
    val videos = shots.count { it.isVideo }
    val summary = when {
        shots.size == 1 && videos == 1 -> "Video saved to Gallery"
        shots.size == 1 -> "Saved to Gallery"
        else -> "${shots.size} photos saved to Gallery"
    }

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
            Text(summary, color = TextMuted, fontSize = p.bodySize)
        }

        if (shots.size <= 2) {
            // Tablets have room side by side; on a portrait phone, stacking keeps each item larger.
            val sideBySide = p.deviceClass != DeviceClass.PHONE
            val cards: @Composable (Modifier) -> Unit = { mod ->
                shots.forEach { shot -> MediaCard(shot, showLabel = shots.size > 1, modifier = mod) }
            }
            if (sideBySide) {
                Row(Modifier.weight(1f).fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cards(Modifier.weight(1f).fillMaxSize())
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cards(Modifier.weight(1f).fillMaxSize())
                }
            }
        } else {
            // A burst: thumbnails in a grid.
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (p.deviceClass == DeviceClass.PHONE) 110.dp else 160.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(shots) { shot ->
                    MediaCard(shot, showLabel = false, modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f), crop = true)
                }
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
private fun MediaCard(shot: Shot, showLabel: Boolean, modifier: Modifier, crop: Boolean = false) {
    val context = LocalContext.current
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black)
            .clickable { Sharing.open(context, shot.uri) },
    ) {
        AsyncImage(
            model = shot.uri,
            contentDescription = "${shot.lens.label} ${if (shot.isVideo) "video" else "photo"}",
            contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
        if (shot.isVideo) {
            Box(
                Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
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
