package com.relay.pacompanion

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object RelayColors {
    val Bg = Color(0xFF0E0E10)
    val Surface = Color(0xFF17171A)
    val Accent = Color(0xFFFFA000)
    val Text = Color(0xFFEDEDED)
    val Muted = Color(0xFF9A9AA0)
    val Good = Color(0xFF66BB6A)
    val Bad = Color(0xFFEF5350)
}

@Composable
fun RelayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = RelayColors.Accent,
            onPrimary = Color.Black,
            background = RelayColors.Bg,
            onBackground = RelayColors.Text,
            surface = RelayColors.Surface,
            onSurface = RelayColors.Text,
            surfaceVariant = RelayColors.Surface,
            onSurfaceVariant = RelayColors.Muted
        ),
        content = content
    )
}
