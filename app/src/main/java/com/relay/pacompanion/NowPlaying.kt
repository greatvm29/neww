package com.relay.pacompanion

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// ============================================================================================
// Persistent playback bar (controls Poweramp; shows where the song comes from)
// ============================================================================================

@Composable
fun PlaybackBar(vm: RelayViewModel, onOpen: () -> Unit) {
    val song by vm.nowPlaying.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val loadingId by vm.loadingId.collectAsStateWithLifecycle()
    val isStream by vm.nowIsStream.collectAsStateWithLifecycle()
    val source by vm.nowSource.collectAsStateWithLifecycle()
    val current = song ?: return
    val loading = loadingId != null

    Column(Modifier.background(Crate.SurfaceHigh)) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Crate.Amber)
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isStream) Cover(current.coverUrl?.let { smallerCoverUrl(it) } ?: current.thumbUrl, 44) else LetterTile(current.title, 44)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(source.ifBlank { "Poweramp" }, if (isStream) Crate.Amber else Crate.Mint)
                    Text(
                        when {
                            loading -> "  Loading..."
                            paused -> "  Paused"
                            else -> "  " + current.artistShown
                        },
                        color = Crate.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            IconButton(onClick = vm::previous) { GlyphIcon(Glyph.Prev, Crate.Text) }
            IconButton(onClick = vm::togglePlayPause) {
                GlyphIcon(if (paused) Glyph.Play else Glyph.Pause, Crate.Amber, Modifier.size(30.dp))
            }
            IconButton(onClick = vm::next) { GlyphIcon(Glyph.Next, Crate.Text) }
        }
    }
}

// ============================================================================================
// Now Playing: the record, details, Save, lyrics. Two columns on wide screens.
// ============================================================================================

@Composable
fun NowPlayingScreen(vm: RelayViewModel, onClose: () -> Unit) {
    val song by vm.nowPlaying.collectAsStateWithLifecycle()
    val info by vm.nowInfo.collectAsStateWithLifecycle()
    val loadingId by vm.loadingId.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val isStream by vm.nowIsStream.collectAsStateWithLifecycle()
    val source by vm.nowSource.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()
    val askNotifications = LocalAskNotifications.current
    val s = song ?: return
    val loading = loadingId != null

    val coverBitmap = remember(info) { info?.coverJpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }

    val record: @Composable () -> Unit = {
        Turntable(
            spinning = !paused && !loading,
            progress = progress,
            cover = coverBitmap,
            glow = Crate.Amber,
            modifier = Modifier.fillMaxWidth().aspectRatio(1.35f)
        )
    }

    val details: @Composable () -> Unit = {
        Column {
            StatusChip(source.ifBlank { "Poweramp" }, if (isStream) Crate.Amber else Crate.Mint)
            Spacer(Modifier.height(10.dp))
            Text(s.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (s.artistShown.isNotBlank()) Text(s.artistShown, color = Crate.Amber, style = MaterialTheme.typography.titleMedium)
            val sub = listOf(s.album, s.genre).filter { it.isNotBlank() }.joinToString("  \u2022  ")
            if (sub.isNotEmpty()) Text(sub, color = Crate.Muted, style = MaterialTheme.typography.bodyMedium)

            if (loading) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Crate.Amber)
                Text("Getting the stream, tags and lyrics...", color = Crate.Muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp))
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = vm::previous, modifier = Modifier.size(56.dp)) { GlyphIcon(Glyph.Prev, Crate.Text, Modifier.size(32.dp)) }
                Box(
                    Modifier.size(68.dp).clip(CircleShape).background(Crate.Amber).clickable(onClick = vm::togglePlayPause),
                    contentAlignment = Alignment.Center
                ) { GlyphIcon(if (paused) Glyph.Play else Glyph.Pause, Crate.Ink, Modifier.size(36.dp)) }
                IconButton(onClick = vm::next, modifier = Modifier.size(56.dp)) { GlyphIcon(Glyph.Next, Crate.Text, Modifier.size(32.dp)) }
            }

            if (isStream) {
                val job = jobs[s.id]
                val saved = s.id in savedIds || (job != null && job.state == Downloader.State.DONE)
                val working = job != null && (job.state == Downloader.State.WORKING || job.state == Downloader.State.QUEUED)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { askNotifications(); vm.save(s) },
                        enabled = !saved && !working,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)
                    ) {
                        when {
                            saved -> Text("Saved to phone")
                            working -> Text(if (job != null && job.progress > 0f) "Saving ${job.progress.toInt()}%" else "Saving...")
                            else -> {
                                GlyphIcon(Glyph.Download, Crate.Ink, Modifier.size(20.dp))
                                Spacer(Modifier.size(8.dp))
                                Text("Save to phone")
                            }
                        }
                    }
                    OutlinedButton(onClick = { vm.enqueue(s) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.Add, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Up Next")
                    }
                }
                if (job != null && job.state == Downloader.State.FAILED) {
                    Text(job.error ?: "Save failed", color = Crate.Danger, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
            Row {
                if (isStream) TextButton(onClick = { vm.startRadio(s) }) { Text("Start radio") }
                TextButton(onClick = vm::openPoweramp) { Text("Open Poweramp") }
            }

            if (isStream) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = Crate.Line)
                Text("Lyrics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                val lyrics = info?.plainLyrics.orEmpty()
                when {
                    lyrics.isNotBlank() -> Text(lyrics, color = Crate.Text, style = MaterialTheme.typography.bodyLarge)
                    info != null -> Text("No lyrics found for this song.", color = Crate.Muted)
                    else -> Text("Loading...", color = Crate.Muted)
                }
            } else {
                Text("This is a saved file: Poweramp shows its embedded lyrics and cover.", color = Crate.Muted,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Crate.Ink).statusBarsPadding()) {
        val wide = maxWidth >= 600.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close", tint = Crate.Text)
                }
                Text("Now playing in Poweramp", color = Crate.Muted, style = MaterialTheme.typography.labelLarge)
            }
            if (wide) {
                Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { record() }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { details() }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    record()
                    Spacer(Modifier.height(8.dp))
                    details()
                }
            }
        }
    }
}
