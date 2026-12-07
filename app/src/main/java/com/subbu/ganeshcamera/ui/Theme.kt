package com.subbu.ganeshcamera.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF121419)
val Surface1 = Color(0xFF1C1F26)
val Accent = Color(0xFF338CF2)
val AccentDark = Color(0xFF266BBF)
val Success = Color(0xFF2E9952)
val Danger = Color(0xFFBF3D3D)
val TextMain = Color(0xFFEBEDF2)
val TextMuted = Color(0xFF9EA5B3)
val WhatsAppGreen = Color(0xFF25A35A)
val GmailRed = Color(0xFFC5402F)

@Composable
fun GaneshTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            secondary = AccentDark,
            background = Bg,
            surface = Surface1,
            onPrimary = Color.White,
            onBackground = TextMain,
            onSurface = TextMain,
            error = Danger,
        ),
        content = content,
    )
}
