package com.musicconverter.app

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp

/**
 * Live spectrum bars driven by the audio that is really playing (see [SpectrumTap]).
 * While [active] is false (paused) the bars settle to a thin baseline.
 */
@Composable
fun VisualizerView(active: Boolean, modifier: Modifier = Modifier) {
    DisposableEffect(Unit) {
        SpectrumTap.enabled = true
        onDispose { SpectrumTap.enabled = false }
    }

    var frame by remember { mutableStateOf(0L) }
    LaunchedEffect(active) {
        if (active) {
            while (true) {
                withFrameNanos { frame = it }
            }
        } else {
            withFrameNanos { frame = it }
        }
    }

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frame // reading it makes the canvas redraw every frame
        val levels = if (active) SpectrumTap.levels else FloatArray(SpectrumTap.BANDS)
        val n = levels.size
        val gap = size.width * 0.012f
        val barW = (size.width - gap * (n - 1)) / n
        val minH = size.height * 0.04f
        for (i in 0 until n) {
            val h = (minH + levels[i] * (size.height - minH)).coerceAtMost(size.height)
            val x = i * (barW + gap)
            drawRoundRect(
                color = lerp(Crate.Amber, Crate.Coral, i / (n - 1f)),
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}
