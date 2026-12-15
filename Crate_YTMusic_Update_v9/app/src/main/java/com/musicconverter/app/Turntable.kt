package com.musicconverter.app

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The centrepiece: a vinyl record that spins up while songs are being processed, with the cover
 * art of the current song as its label. A tonearm lowers onto the record and travels inwards as
 * [progress] goes from 0 to 1, and lifts away again when idle.
 */
@Composable
fun Turntable(
    spinning: Boolean,
    progress: Float,
    cover: Bitmap?,
    glow: Color,
    modifier: Modifier = Modifier
) {
    val speed = remember { Animatable(0f) }
    var angle by remember { mutableFloatStateOf(0f) }

    // Spin up / slow down smoothly; the frame loop only runs while the record is moving.
    LaunchedEffect(spinning) {
        launch {
            speed.animateTo(
                targetValue = if (spinning) 150f else 0f,
                animationSpec = tween(
                    durationMillis = if (spinning) 700 else 1800,
                    easing = FastOutSlowInEasing
                )
            )
        }
        var last = withFrameNanos { it }
        while (spinning || speed.value > 0.5f) {
            val now = withFrameNanos { it }
            angle = (angle + (now - last) / 1_000_000_000f * speed.value) % 360f
            last = now
        }
    }

    val armLift by animateFloatAsState(
        targetValue = if (spinning) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 60f),
        label = "tonearm"
    )

    val label = remember(cover) { cover?.asImageBitmap() }

    Canvas(modifier = modifier) {
        val cx = size.width * 0.40f
        val cy = size.height * 0.52f
        val center = Offset(cx, cy)
        val r = minOf(size.height * 0.47f, size.width * 0.38f)

        // ambient glow behind the record, tinted by the current cover
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(glow.copy(alpha = 0.45f), Color.Transparent),
                center = center,
                radius = r * 1.7f
            ),
            radius = r * 1.7f,
            center = center
        )

        // platter
        drawCircle(color = Color(0xFF07070A), radius = r * 1.05f, center = center)

        // the record itself (rotates)
        rotate(degrees = angle, pivot = center) {
            drawCircle(color = Color(0xFF111118), radius = r, center = center)

            // light sheen sweeping across the vinyl
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0x00FFFFFF),
                        Color(0x26FFFFFF),
                        Color(0x00FFFFFF),
                        Color(0x26FFFFFF),
                        Color(0x00FFFFFF)
                    ),
                    center = center
                ),
                radius = r,
                center = center
            )

            // grooves
            for (i in 0..13) {
                drawCircle(
                    color = Color.White.copy(alpha = if (i % 3 == 0) 0.07f else 0.035f),
                    radius = r * (0.42f + i * 0.04f),
                    center = center,
                    style = Stroke(width = 1.2f)
                )
            }

            // centre label: the cover art (or an amber-to-coral gradient when there is none)
            val labelRadius = r * 0.34f
            if (label != null) {
                val clip = Path().apply { addOval(Rect(center = center, radius = labelRadius)) }
                clipPath(clip) {
                    drawImage(
                        image = label,
                        dstOffset = IntOffset((cx - labelRadius).toInt(), (cy - labelRadius).toInt()),
                        dstSize = IntSize((labelRadius * 2f).toInt(), (labelRadius * 2f).toInt())
                    )
                }
                drawCircle(
                    color = Color(0x66000000),
                    radius = labelRadius,
                    center = center,
                    style = Stroke(width = 2f)
                )
            } else {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(Crate.Amber, Crate.Coral),
                        start = Offset(cx - labelRadius, cy - labelRadius),
                        end = Offset(cx + labelRadius, cy + labelRadius)
                    ),
                    radius = labelRadius,
                    center = center
                )
            }

            // spindle hole
            drawCircle(color = Crate.Ink, radius = r * 0.035f, center = center)
        }

        // tonearm: parked beside the record, lowers onto the outer groove and moves inwards
        val pivot = Offset(size.width * 0.90f, size.height * 0.12f)
        val phi = -0.35f
        val rho = r * (0.93f - 0.50f * progress.coerceIn(0f, 1f))
        val groove = Offset(cx + rho * cos(phi), cy + rho * sin(phi))
        val parked = Offset(size.width * 0.93f, size.height * 0.66f)
        val tip = lerp(parked, groove, armLift)

        val dx = tip.x - pivot.x
        val dy = tip.y - pivot.y
        val length = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        val dir = Offset(dx / length, dy / length)
        val armColor = Color(0xFFD9D9E3)

        drawLine(
            color = Color(0x55000000),
            start = pivot + Offset(3f, 5f),
            end = tip + Offset(3f, 5f),
            strokeWidth = 5.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = armColor,
            start = pivot - dir * 30.dp.toPx(),
            end = tip,
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(color = Color(0xFF2A2A36), radius = 15.dp.toPx(), center = pivot)
        drawCircle(color = armColor, radius = 7.dp.toPx(), center = pivot)
        drawLine(
            color = Crate.Amber,
            start = tip - dir * 2.dp.toPx(),
            end = tip + dir * 14.dp.toPx(),
            strokeWidth = 8.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}
