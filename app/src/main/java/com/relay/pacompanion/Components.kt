package com.relay.pacompanion

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage

// ============================================================================================
// Drawn media icons (the core icon set has no media controls)
// ============================================================================================

enum class Glyph { Play, Pause, Next, Prev, Download }

@Composable
fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (glyph) {
            Glyph.Play -> drawPath(Path().apply {
                moveTo(w * .30f, h * .18f); lineTo(w * .30f, h * .82f); lineTo(w * .82f, h * .50f); close()
            }, tint)
            Glyph.Pause -> {
                drawRect(tint, Offset(w * .26f, h * .18f), Size(w * .18f, h * .64f))
                drawRect(tint, Offset(w * .56f, h * .18f), Size(w * .18f, h * .64f))
            }
            Glyph.Next -> {
                drawPath(Path().apply {
                    moveTo(w * .18f, h * .22f); lineTo(w * .64f, h * .50f); lineTo(w * .18f, h * .78f); close()
                }, tint)
                drawRect(tint, Offset(w * .70f, h * .22f), Size(w * .12f, h * .56f))
            }
            Glyph.Prev -> {
                drawPath(Path().apply {
                    moveTo(w * .82f, h * .22f); lineTo(w * .36f, h * .50f); lineTo(w * .82f, h * .78f); close()
                }, tint)
                drawRect(tint, Offset(w * .18f, h * .22f), Size(w * .12f, h * .56f))
            }
            Glyph.Download -> {
                val sw = w * .09f
                drawLine(tint, Offset(w * .50f, h * .16f), Offset(w * .50f, h * .60f), sw, StrokeCap.Round)
                drawLine(tint, Offset(w * .30f, h * .42f), Offset(w * .50f, h * .64f), sw, StrokeCap.Round)
                drawLine(tint, Offset(w * .70f, h * .42f), Offset(w * .50f, h * .64f), sw, StrokeCap.Round)
                drawLine(tint, Offset(w * .22f, h * .82f), Offset(w * .78f, h * .82f), sw, StrokeCap.Round)
            }
        }
    }
}

// ============================================================================================
// Notification permission (Android 13+ hides the progress notification without it)
// ============================================================================================

val LocalAskNotifications = compositionLocalOf<() -> Unit> { {} }

@Composable
fun rememberNotificationAsk(): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember {
        {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

// ============================================================================================
// Layout helpers
// ============================================================================================

/** Keeps content a comfortable width on tablets / landscape instead of stretching edge to edge. */
@Composable
fun ContentWidth(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 720.dp).fillMaxHeight().fillMaxWidth()) { content() }
    }
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, color = Crate.Muted, style = MaterialTheme.typography.bodySmall)
        }
        trailing?.invoke()
    }
}

/** Small rounded status pill: "Poweramp", "Streaming", "Synced"... */
@Composable
fun StatusChip(label: String, color: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, color = color, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
fun SegmentedTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp)).background(Crate.Surface).padding(4.dp)
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                    .background(if (on) Crate.Amber else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) { Text(label, color = if (on) Crate.Ink else Crate.Muted, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
fun InfoCard(title: String, body: String, color: Color, extra: @Composable (() -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = Crate.Surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = color, fontWeight = FontWeight.SemiBold)
            Text(body, color = Crate.Text, style = MaterialTheme.typography.bodyMedium)
            extra?.invoke()
        }
    }
}

// ============================================================================================
// Pictures
// ============================================================================================

@Composable
fun Cover(url: String, sizeDp: Int) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(6.dp)).background(Crate.SurfaceHigh)
    )
}

/** Stand-in for songs with no picture (saved files). */
@Composable
fun LetterTile(text: String, sizeDp: Int) {
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(6.dp)).background(Crate.SurfaceHigh),
        contentAlignment = Alignment.Center
    ) { Text(text.take(1).uppercase(), color = Crate.Amber, fontWeight = FontWeight.Bold) }
}

// ============================================================================================
// Loading skeleton (instant feedback while yt-dlp starts)
// ============================================================================================

@Composable
fun SkeletonRows(count: Int = 7) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val a by transition.animateFloat(
        initialValue = 0.25f, targetValue = 0.65f,
        animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "alpha"
    )
    Column {
        repeat(count) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Crate.SurfaceHigh).alpha(a))
                Column(Modifier.padding(start = 12.dp)) {
                    Box(Modifier.fillMaxWidth(0.6f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(Crate.SurfaceHigh).alpha(a))
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.38f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(Crate.SurfaceHigh).alpha(a))
                }
            }
        }
    }
}

// ============================================================================================
// Song rows
// ============================================================================================

/**
 * Library-style row: square art, title, "artist - album - length", state on the right.
 * Tapping shows a spinner on the art immediately; long-press selects (for bulk actions).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song,
    loading: Boolean,
    selected: Boolean,
    jobs: Map<String, Downloader.Entry>,
    savedIds: Set<String>,
    onPlay: () -> Unit,
    onSelect: () -> Unit,
    onSave: () -> Unit,
    selecting: Boolean,
    extra: String? = null,
    trailing: @Composable () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) Crate.SurfaceHigh else Color.Transparent)
            .combinedClickable(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (selecting) onSelect() else onPlay()
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSelect()
                }
            )
            .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(contentAlignment = Alignment.Center) {
            Cover(song.listCover, 56)
            if (loading) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp), color = Crate.Amber, strokeWidth = 2.5.dp)
                }
            } else if (selected) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Check, contentDescription = "Selected", tint = Crate.Amber)
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val sub = if (loading) "Loading stream, tags and lyrics..." else
                listOf(song.artistShown, song.album, song.durationSec.asClock()).filter { it.isNotBlank() }.joinToString("  \u2022  ")
            Text(sub, color = if (loading) Crate.Amber else Crate.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
            if (extra != null && !loading) {
                Text(extra, color = Crate.Amber, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        SaveButton(song, jobs, savedIds, onSave)
        trailing()
    }
}

/** Download arrow -> progress ring -> check mark. */
@Composable
fun SaveButton(song: Song, jobs: Map<String, Downloader.Entry>, savedIds: Set<String>, onSave: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val job = jobs[song.id]
    val saved = song.id in savedIds || (job != null && job.state == Downloader.State.DONE)
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onSave()
        },
        contentAlignment = Alignment.Center
    ) {
        when {
            saved -> Icon(Icons.Default.Check, contentDescription = "Saved", tint = Crate.Mint)
            job != null && job.state == Downloader.State.WORKING && job.progress > 0f ->
                CircularProgressIndicator(
                    progress = { (job.progress / 100f).coerceIn(0.03f, 1f) },
                    modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Crate.Amber
                )
            job != null && (job.state == Downloader.State.WORKING || job.state == Downloader.State.QUEUED) ->
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Crate.Amber)
            job != null && job.state == Downloader.State.FAILED -> GlyphIcon(Glyph.Download, Crate.Coral)
            else -> GlyphIcon(Glyph.Download, Crate.Muted)
        }
    }
}
