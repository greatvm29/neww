package com.relay.pacompanion

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Crate's "record pressing plant" palette (near-black ink, warm amber, coral + mint accents),
 * laid out the way Poweramp lays out its library: flat dark rows, square art, thin dividers.
 */
object Crate {
    val Ink = Color(0xFF0A0A0F)
    val Surface = Color(0xFF14141C)
    val SurfaceHigh = Color(0xFF1E1E2A)
    val Line = Color(0xFF2B2B3A)
    val Text = Color(0xFFF3F0E8)
    val Muted = Color(0xFF9B99A8)
    val Amber = Color(0xFFFFB547)
    val Coral = Color(0xFFFF5C8A)
    val Mint = Color(0xFF4DE1B8)
    val Danger = Color(0xFFFF6B6B)
}

@Composable
fun RelayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Crate.Amber,
            onPrimary = Crate.Ink,
            secondary = Crate.Coral,
            onSecondary = Crate.Ink,
            tertiary = Crate.Mint,
            onTertiary = Crate.Ink,
            background = Crate.Ink,
            onBackground = Crate.Text,
            surface = Crate.Surface,
            onSurface = Crate.Text,
            surfaceVariant = Crate.SurfaceHigh,
            onSurfaceVariant = Crate.Muted,
            secondaryContainer = Color(0xFF3A2C10),
            onSecondaryContainer = Crate.Amber,
            outline = Crate.Line,
            outlineVariant = Crate.Line,
            error = Crate.Danger,
            onError = Crate.Ink,
            surfaceContainer = Crate.Surface,
            surfaceContainerHigh = Crate.SurfaceHigh
        ),
        content = content
    )
}
