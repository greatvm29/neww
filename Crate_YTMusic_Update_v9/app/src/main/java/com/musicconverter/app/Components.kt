package com.musicconverter.app

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Ambient colour taken from the current cover art
// ---------------------------------------------------------------------------

@Composable
fun rememberGlow(bitmap: Bitmap?): Color {
    val target = remember(bitmap) {
        if (bitmap == null) {
            Crate.Amber
        } else {
            val pixel = Bitmap.createScaledBitmap(bitmap, 1, 1, true).getPixel(0, 0)
            lerp(Color(pixel), Crate.Amber, 0.25f)
        }
    }
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 900),
        label = "glow"
    )
    return animated
}

// ---------------------------------------------------------------------------
// Cover thumbnail, progress ring and song "sleeve" row
// ---------------------------------------------------------------------------

@Composable
fun CoverThumb(song: Song, size: Dp, modifier: Modifier = Modifier, corner: Dp = 10.dp) {
    // Reloads whenever anything about the song changes (cover mode / url / path ...).
    val bitmap by produceState<Bitmap?>(null, song) {
        value = CoverArt.preview(song)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(Crate.SurfaceHigh),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Cover art",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("\u266A", color = Crate.Muted, fontSize = (size.value * 0.4f).sp)
        }
    }
}

@Composable
private fun ConvertingRing(progress: Float, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "halo")
    val pulse by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloAlpha"
    )
    val animated by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 250),
        label = "ringProgress"
    )

    Canvas(modifier = modifier) {
        val stroke = 3.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawArc(
            color = Crate.Line,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke)
        )
        drawArc(
            color = Crate.Amber.copy(alpha = pulse),
            startAngle = -90f,
            sweepAngle = 360f * (animated / 100f).coerceIn(0f, 1f),
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun BoxScope.StatusBadge(color: Color, check: Boolean) {
    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .size(18.dp)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (check) Icons.Default.Check else Icons.Default.Warning,
            contentDescription = null,
            tint = Crate.Ink,
            modifier = Modifier.size(12.dp)
        )
    }
}

@Composable
fun CoverRing(song: Song, status: SongStatus, progress: Float, size: Dp) {
    Box(modifier = Modifier.size(size + 10.dp), contentAlignment = Alignment.Center) {
        CoverThumb(song = song, size = size)
        if (status == SongStatus.CONVERTING) {
            ConvertingRing(progress = progress, modifier = Modifier.matchParentSize())
        }
        if (status == SongStatus.COMPLETED || status == SongStatus.SKIPPED) {
            StatusBadge(color = Crate.Mint, check = true)
        }
        if (status == SongStatus.FAILED) {
            StatusBadge(color = Crate.Danger, check = false)
        }
    }
}

@Composable
fun SleeveRow(item: SongItem, enabled: Boolean, onClick: () -> Unit) {
    val converting = item.status == SongStatus.CONVERTING
    val background by animateColorAsState(
        targetValue = if (converting) Crate.SurfaceHigh else Crate.Surface,
        animationSpec = tween(durationMillis = 300),
        label = "rowBackground"
    )
    val shape = RoundedCornerShape(18.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(shape)
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverRing(song = item.song, status = item.status, progress = item.progress, size = 50.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.song.title,
                color = Crate.Text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                item.song.artist,
                color = Crate.Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.status == SongStatus.FAILED && !item.error.isNullOrBlank()) {
                Text(
                    item.error,
                    color = Crate.Danger,
                    fontSize = 12.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (!item.note.isNullOrBlank()) {
                Text(item.note, color = Crate.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!item.song.verified) {
                Text("Check match \u203A", color = Crate.Amber, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (converting) {
            Text(
                "${item.progress.toInt()}%",
                color = Crate.Amber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        } else if (item.status == SongStatus.SKIPPED) {
            Text("Skipped", color = Crate.Muted, fontSize = 12.sp)
        }
    }
}

// ---------------------------------------------------------------------------
// Stage stepper: Find -> Match -> Press
// ---------------------------------------------------------------------------

@Composable
private fun pulseAlpha(active: Boolean): Float {
    if (!active) return 1f
    val transition = rememberInfiniteTransition(label = "stagePulse")
    val alpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800),
            repeatMode = RepeatMode.Reverse
        ),
        label = "stageAlpha"
    )
    return alpha
}

/** [state]: 0 = not started, 1 = in progress, 2 = done */
@Composable
private fun StageNode(number: String, label: String, state: Int) {
    val alpha = pulseAlpha(state == 1)
    val fill = if (state == 2) Crate.Mint else if (state == 1) Crate.Amber else Crate.SurfaceHigh
    val textColor = if (state == 0) Crate.Muted else Crate.Ink

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .graphicsLayer { this.alpha = alpha }
                .clip(CircleShape)
                .background(fill),
            contentAlignment = Alignment.Center
        ) {
            if (state == 2) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Crate.Ink,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Text(number, color = textColor, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label.uppercase(),
            color = if (state == 0) Crate.Muted else Crate.Text,
            fontSize = 10.sp,
            letterSpacing = 1.2.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun RowScope.StageLine(done: Boolean) {
    Box(
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 6.dp)
            .height(2.dp)
            .clip(RoundedCornerShape(1.dp))
            .background(if (done) Crate.Mint else Crate.Line)
    )
}

@Composable
fun StageStepper(phase: Phase, hasSongs: Boolean, allPressed: Boolean, modifier: Modifier = Modifier) {
    val findState = if (phase == Phase.EXTRACTING) 1 else if (hasSongs) 2 else 0
    val matchState = if (phase == Phase.MATCHING) 1 else if (hasSongs && phase != Phase.EXTRACTING) 2 else 0
    val pressState = if (phase == Phase.CONVERTING) 1 else if (allPressed) 2 else 0

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StageNode(number = "1", label = "Find", state = findState)
        StageLine(done = findState == 2)
        StageNode(number = "2", label = "Match", state = matchState)
        StageLine(done = matchState == 2)
        StageNode(number = "3", label = "Press", state = pressState)
    }
}

// ---------------------------------------------------------------------------
// Controls
// ---------------------------------------------------------------------------

@Composable
fun LaneSelector(selected: Int, enabled: Boolean, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(
                "PRESSES",
                color = Crate.Muted,
                fontSize = 11.sp,
                letterSpacing = 1.5.sp,
                fontFamily = FontFamily.Monospace
            )
            Text("songs converted at once", color = Crate.Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.weight(1f))
        for (n in 1..4) {
            val isSelected = n == selected
            val background by animateColorAsState(
                targetValue = if (isSelected) Crate.Amber else Crate.SurfaceHigh,
                animationSpec = tween(durationMillis = 200),
                label = "lane$n"
            )
            Box(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(background)
                    .clickable(enabled = enabled) { onSelect(n) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "$n",
                    color = if (isSelected) Crate.Ink else if (enabled) Crate.Text else Crate.Muted,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun StopGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(14.dp)) {
        drawRoundRect(color = color, cornerRadius = CornerRadius(3.dp.toPx()))
    }
}

/** The big pill-shaped main button. [stop] turns it into an outlined "Stop" button. */
@Composable
fun PressButton(
    text: String,
    enabled: Boolean,
    stop: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(),
        label = "pressScale"
    )
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(28.dp)

    val look = if (!enabled) {
        Modifier.background(Crate.SurfaceHigh, shape)
    } else if (stop) {
        Modifier.border(1.5.dp, Crate.Coral, shape)
    } else {
        Modifier.background(Crate.AccentBrush, shape)
    }
    val textColor = if (!enabled) Crate.Muted else if (stop) Crate.Coral else Crate.Ink

    Box(
        modifier = modifier
            .height(56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(look)
            .clip(shape)
            .clickable(interactionSource = source, indication = null, enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (stop) {
                StopGlyph(color = textColor)
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text,
                color = textColor,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                letterSpacing = 0.8.sp
            )
        }
    }
}

@Composable
fun SoftChip(text: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .border(1.dp, Crate.Line, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (enabled) Crate.Text else Crate.Muted.copy(alpha = 0.5f),
            fontSize = 13.sp
        )
    }
}

// ---------------------------------------------------------------------------
// Empty state, confetti, count-up number
// ---------------------------------------------------------------------------

@Composable
fun EmptyCrate(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .height(150.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawRoundRect(
                color = Crate.Line,
                cornerRadius = CornerRadius(28.dp.toPx()),
                style = Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f), 0f)
                )
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("\u266B", fontSize = 34.sp, color = Crate.Amber)
            Spacer(Modifier.height(6.dp))
            Text("The crate is empty", color = Crate.Text, fontWeight = FontWeight.SemiBold)
            Text(
                "Paste a YouTube playlist link above\nor share one from the YouTube app",
                color = Crate.Muted,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** A burst of confetti that falls once whenever [trigger] changes. */
@Composable
fun ConfettiBurst(trigger: Int, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2800, easing = LinearOutSlowInEasing)
        )
    }
    val palette = listOf(Crate.Amber, Crate.Coral, Crate.Mint, Crate.Violet, Color.White)

    Canvas(modifier = modifier) {
        val p = progress.value
        if (p > 0f && p < 1f) {
            val fade = 1f - p * p * p
            for (i in 0 until 70) {
                val x = ((i * 7919) % 1000) / 1000f * size.width + sin(i * 1.7f + p * 6f) * 18.dp.toPx()
                val speed = 0.7f + ((i * 31) % 45) / 100f
                val y = -20.dp.toPx() + p * speed * size.height * 1.15f
                rotate(degrees = i * 37f + p * 360f * ((i % 3) + 1), pivot = Offset(x, y)) {
                    drawRect(
                        color = palette[i % palette.size].copy(alpha = fade),
                        topLeft = Offset(x - 4.dp.toPx(), y - 2.dp.toPx()),
                        size = Size(8.dp.toPx(), 4.dp.toPx())
                    )
                }
            }
        }
    }
}

/** A number that counts up from 0 when it first appears. */
@Composable
fun CountUp(value: Int, modifier: Modifier = Modifier, fontSize: TextUnit = 32.sp, color: Color = Crate.Text) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val shown by animateIntAsState(
        targetValue = if (started) value else 0,
        animationSpec = tween(durationMillis = 900),
        label = "countUp"
    )
    Text(
        text = "$shown",
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )
}
