@file:OptIn(ExperimentalFoundationApi::class)

package com.musicconverter.app

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun NowPlayingScreen(onOpenLibrary: () -> Unit, onOpenDsp: () -> Unit, onOpenConverter: () -> Unit) {
    val context = LocalContext.current
    val player by AudioEngine.state.collectAsStateWithLifecycle()
    val ratings by LocalLibrary.ratings.collectAsStateWithLifecycle()
    val track = player.current
    val prefs = remember { PlayerPrefs.prefs(context) }
    val dynamicBackground = remember(track?.id) { prefs.getBoolean(PlayerPrefs.DYNAMIC_BG, true) }
    val showSpectrum = remember(track?.id) { prefs.getBoolean(PlayerPrefs.SHOW_VISUALIZER, true) }
    val layout = remember(track?.id) { prefs.getString(PlayerPrefs.PLAYER_LAYOUT, "Default") ?: "Default" }
    val cover by produceState<Bitmap?>(null, track?.id) {
        value = if (track == null) null else LocalLibrary.artwork(context, track, 700)
    }
    val glow = rememberGlow(cover)
    var artworkMenu by remember(track?.id) { mutableStateOf(false) }
    var showTrackInfo by remember(track?.id) { mutableStateOf(false) }
    var showLyrics by remember(track?.id) { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var sleepMinutes by remember { mutableStateOf(30f) }
    var sleepMessage by remember { mutableStateOf<String?>(null) }
    var repeatMenu by remember { mutableStateOf(false) }
    var shuffleMenu by remember { mutableStateOf(false) }
    val visualizerVisible = showSpectrum
    val keepOn = remember { prefs.getBoolean(PlayerPrefs.KEEP_SCREEN_ON, false) }
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }
    val audioInfo by produceState<AudioInfo?>(null, track?.id, showTrackInfo) {
        value = if (track == null || !showTrackInfo) null else LyricsReader.audioInfo(context, track)
    }

    Box(modifier = Modifier.fillMaxSize().background(Crate.Ink)) {
        if (dynamicBackground) {
            Box(Modifier.fillMaxWidth().height(500.dp)
                .background(Brush.verticalGradient(listOf(glow.copy(alpha = 0.34f), Color.Transparent))))
        }
        if (track == null) {
            ModeToggle(
                playerSelected = true, playing = false, onConvert = onOpenConverter, onPlayer = {},
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 22.dp, top = 10.dp)
            )
            Column(
                modifier = Modifier.fillMaxSize().statusBarsPadding().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GlyphIcon(Glyph.DISC, Crate.Muted, Modifier.size(64.dp))
                Spacer(Modifier.height(16.dp))
                Text("Nothing is playing", color = Crate.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Choose music from your library to begin.", color = Crate.Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                Pill("OPEN LIBRARY", true, onOpenLibrary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 22.dp, vertical = 10.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ModeToggle(playerSelected = true, playing = player.isPlaying, onConvert = onOpenConverter, onPlayer = {})
                        Spacer(Modifier.weight(1f))
                        Pill("EQ", false, onOpenDsp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth(0.94f)) {
                        TrackArt(
                            track = track, size = null, corner = if (layout == "Full cover") 8.dp else 16.dp, px = 700,
                            modifier = Modifier.fillMaxWidth().aspectRatio(if (layout == "Full cover") 0.94f else 1f)
                                .combinedClickable(onClick = onOpenLibrary, onLongClick = { artworkMenu = true })
                                .pointerInput(track.id) {
                                    var drag = 0f
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { change, amount -> drag += amount; change.consume() },
                                        onDragEnd = {
                                            if (drag < -70f) AudioEngine.next()
                                            else if (drag > 70f) AudioEngine.previous()
                                            drag = 0f
                                        }
                                    )
                                }
                                .pointerInput(track.id) {
                                    var drag = 0f
                                    detectVerticalDragGestures(
                                        onVerticalDrag = { change, amount -> drag += amount; change.consume() },
                                        onDragEnd = {
                                            if (drag > 70f) onOpenLibrary()
                                            else if (drag < -70f) showLyrics = true
                                            drag = 0f
                                        }
                                    )
                                }
                        )
                        if (layout != "Alternative") {
                            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(126.dp)
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)))))
                            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 14.dp, end = 10.dp, bottom = 10.dp)) {
                                Text(track.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Unknown artist" },
                                    color = Color.White.copy(alpha = 0.82f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Pill("👍", ratings[track.id] == 1, { LocalLibrary.setRating(track.id, if (ratings[track.id] == 1) 0 else 1) })
                                    Spacer(Modifier.width(6.dp))
                                    Pill("👎", ratings[track.id] == -1, { LocalLibrary.setRating(track.id, if (ratings[track.id] == -1) 0 else -1) })
                                    Spacer(Modifier.weight(1f))
                                    GlyphButton(Glyph.MORE, 18.dp, Color.White, onClick = { artworkMenu = true }, box = 38.dp)
                                }
                            }
                        }
                        DropdownMenu(expanded = artworkMenu, onDismissRequest = { artworkMenu = false }) {
                            DropdownMenuItem(text = { Text("Open in library") }, onClick = { artworkMenu = false; onOpenLibrary() })
                            DropdownMenuItem(text = { Text("Add current track to queue") }, onClick = { artworkMenu = false; AudioEngine.addToQueue(track) })
                            DropdownMenuItem(text = { Text("Track information") }, onClick = { artworkMenu = false; showTrackInfo = true })
                        }
                    }
                    if (layout == "Alternative") {
                        Spacer(Modifier.height(14.dp))
                        TrackMetadata(track.title, track.artist, track.album)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                        GlyphButton(Glyph.LYRICS, 20.dp, if (showLyrics) Crate.Amber else Crate.Text, onClick = { showLyrics = true }, box = 42.dp)
                        GlyphButton(Glyph.TIMER, 19.dp, Crate.Muted, onClick = { showSleepDialog = true }, box = 42.dp)
                        Text("${(player.index + 1).coerceAtLeast(1)}/${player.queue.size}", color = Crate.Muted, fontSize = 11.sp)
                        Box {
                            GlyphButton(
                                if (player.repeat == RepeatKind.ONE || player.repeat == RepeatKind.CATEGORY) Glyph.REPEAT_ONE else Glyph.REPEAT,
                                19.dp, if (player.repeat == RepeatKind.OFF) Crate.Muted else Crate.Amber,
                                onClick = { AudioEngine.cycleRepeat() }, box = 42.dp,
                                onLongClick = { repeatMenu = true }
                            )
                            DropdownMenu(expanded = repeatMenu, onDismissRequest = { repeatMenu = false }) {
                                DropdownMenuItem(text = { Text("Repeat off") }, onClick = { AudioEngine.setRepeat(RepeatKind.OFF); repeatMenu = false })
                                DropdownMenuItem(text = { Text("Repeat all") }, onClick = { AudioEngine.setRepeat(RepeatKind.ALL); repeatMenu = false })
                                DropdownMenuItem(text = { Text("Repeat category (album/artist)") }, onClick = { AudioEngine.setRepeat(RepeatKind.CATEGORY); repeatMenu = false })
                                DropdownMenuItem(text = { Text("Repeat track") }, onClick = { AudioEngine.setRepeat(RepeatKind.ONE); repeatMenu = false })
                            }
                        }
                        Box {
                            GlyphButton(Glyph.SHUFFLE, 19.dp, if (player.shuffle) Crate.Amber else Crate.Muted,
                                onClick = { AudioEngine.cycleShuffle() }, box = 42.dp,
                                onLongClick = { shuffleMenu = true })
                            DropdownMenu(expanded = shuffleMenu, onDismissRequest = { shuffleMenu = false }) {
                                DropdownMenuItem(text = { Text("Shuffle off") }, onClick = { AudioEngine.setShuffle(ShuffleKind.OFF); shuffleMenu = false })
                                DropdownMenuItem(text = { Text("Shuffle songs") }, onClick = { AudioEngine.setShuffle(ShuffleKind.SONGS); shuffleMenu = false })
                                DropdownMenuItem(text = { Text("Shuffle categories (keep track order)") }, onClick = { AudioEngine.setShuffle(ShuffleKind.CATEGORIES); shuffleMenu = false })
                                DropdownMenuItem(text = { Text("Shuffle songs and categories") }, onClick = { AudioEngine.setShuffle(ShuffleKind.BOTH); shuffleMenu = false })
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(142.dp), contentAlignment = Alignment.Center) {
                        if (visualizerVisible) VisualizerView(active = player.isPlaying, modifier = Modifier.fillMaxSize())
                        Transport(player)
                    }
                    SeekBar(player)
                    Spacer(Modifier.height(4.dp))
                    sleepMessage?.let { message ->
                        Text(message, color = Crate.Amber, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    player.error?.let { message ->
                        Spacer(Modifier.height(10.dp))
                        Text(message, color = Crate.Danger, fontSize = 12.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.clickable { AudioEngine.clearError() })
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("UP NEXT", color = Crate.Muted, fontSize = 11.sp, letterSpacing = 3.sp, modifier = Modifier.weight(1f))
                        Text("${player.queue.size} tracks", color = Crate.Muted, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                itemsIndexed(player.queue) { i, t ->
                    QueueRow(t, index = i, current = i == player.index, onClick = { AudioEngine.skipTo(i) },
                        onRemove = { AudioEngine.removeFromQueue(i) },
                        onMove = { delta -> AudioEngine.moveQueueItem(i, (i + delta).coerceIn(0, player.queue.lastIndex)) })
                }
            }
        }
    }

    if (showTrackInfo && track != null) {
        AlertDialog(
            onDismissRequest = { showTrackInfo = false }, containerColor = Crate.Surface,
            title = { Text("Track information", color = Crate.Text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoLine("Title", track.title)
                    InfoLine("Artist", track.artist.ifBlank { "Unknown" })
                    InfoLine("Album", track.album.ifBlank { "Unknown" })
                    InfoLine("Album artist", track.albumArtist.ifBlank { "Not tagged" })
                    InfoLine("Genre", track.genre.ifBlank { "Not tagged" })
                    InfoLine("Composer", track.composer.ifBlank { "Not tagged" })
                    InfoLine("Year", if (track.year > 0) track.year.toString() else "Not tagged")
                    InfoLine("Folder", track.relativePath.ifBlank { "Not reported" })
                    InfoLine("Duration", formatTime(track.durationMs))
                    val info = audioInfo
                    if (info != null) {
                        InfoLine("Format", info.mime.removePrefix("audio/"))
                        if (info.sampleRate > 0) InfoLine("Sample rate", "${info.sampleRate} Hz")
                        if (info.channels > 0) InfoLine("Channels", info.channels.toString())
                        if (info.bitrateKbps > 0) InfoLine("Bit rate", "${info.bitrateKbps} kbps")
                        if (info.sizeBytes > 0) InfoLine("File size", "%.1f MB".format(info.sizeBytes / 1048576.0))
                    } else {
                        InfoLine("Audio", "reading file\u2026")
                    }
                    InfoLine("Media URI", track.uri.toString())
                }
            },
            confirmButton = { TextButton(onClick = { showTrackInfo = false }) { Text("Close", color = Crate.Amber) } }
        )
    }
    if (showLyrics && track != null) {
        LyricsPanel(track = track, positionMs = player.positionMs, onClose = { showLyrics = false })
    }
    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false }, containerColor = Crate.Surface,
            title = { Text("Sleep timer", color = Crate.Text) },
            text = {
                Column {
                    Text("Pause playback after ${sleepMinutes.toInt()} minutes", color = Crate.Muted)
                    Slider(value = sleepMinutes, onValueChange = { sleepMinutes = it }, valueRange = 5f..180f,
                        colors = SliderDefaults.colors(thumbColor = Crate.Amber, activeTrackColor = Crate.Amber))
                    Text("${sleepMinutes.toInt()} min", color = Crate.Text)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val minutes = sleepMinutes.toLong()
                    AudioEngine.startSleepTimer(minutes)
                    sleepMessage = "Sleep timer: $minutes min"
                    showSleepDialog = false
                }) { Text("Start", color = Crate.Amber) }
            },
            dismissButton = {
                TextButton(onClick = { AudioEngine.cancelSleepTimer(); sleepMessage = null; showSleepDialog = false }) { Text("Cancel timer", color = Crate.Muted) }
            }
        )
    }
}

@Composable
private fun TrackMetadata(title: String, artist: String, album: String) {
    Text(title, color = Crate.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold,
        maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    Spacer(Modifier.height(3.dp))
    Text(listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Unknown artist" },
        color = Crate.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = Crate.Muted, fontSize = 12.sp, modifier = Modifier.width(82.dp))
        Text(value, color = Crate.Text, fontSize = 12.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SeekBar(player: PlayerState) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = player.durationMs.coerceAtLeast(1L)
    val fraction = (player.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = dragging ?: fraction,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { AudioEngine.seekTo((it * duration).toLong()) }
                dragging = null
            },
            colors = SliderDefaults.colors(
                thumbColor = Crate.Amber,
                activeTrackColor = Crate.Amber,
                inactiveTrackColor = Crate.Line
            )
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            val shown = ((dragging ?: fraction) * duration).toLong()
            Text(formatTime(shown), color = Crate.Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(formatTime(player.durationMs), color = Crate.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Transport(player: PlayerState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphButton(Glyph.PREV_CATEGORY, 18.dp, Crate.Muted, onClick = { AudioEngine.previousCategory() }, box = 42.dp)
        GlyphButton(Glyph.PREV, 24.dp, Crate.Text, onClick = { AudioEngine.previous() }, box = 52.dp)
        GlyphButton(
            if (player.isPlaying) Glyph.PAUSE else Glyph.PLAY, 30.dp, Crate.Ink,
            onClick = { AudioEngine.togglePlay() }, background = Crate.Amber, box = 66.dp
        )
        GlyphButton(Glyph.NEXT, 24.dp, Crate.Text, onClick = { AudioEngine.next() }, box = 52.dp)
        GlyphButton(Glyph.NEXT_CATEGORY, 18.dp, Crate.Muted, onClick = { AudioEngine.nextCategory() }, box = 42.dp)
    }
}

@Composable
private fun QueueRow(
    track: Track,
    index: Int,
    current: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit
) {
    var dragDistance by remember(track.id) { mutableStateOf(0f) }
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (current) Crate.SurfaceHigh else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("⠿", color = Crate.Muted, fontSize = 17.sp, modifier = Modifier
            .pointerInput(track.id, index) {
                detectDragGestures(
                    onDragEnd = {
                        if (dragDistance > 55f) onMove(1)
                        else if (dragDistance < -55f) onMove(-1)
                        dragDistance = 0f
                    },
                    onDragCancel = { dragDistance = 0f },
                    onDrag = { change, amount -> dragDistance += amount.y; change.consume() }
                )
            }.padding(horizontal = 6.dp))
        TrackArt(track, 40.dp, corner = 7.dp, px = 96)
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = if (current) Crate.Amber else Crate.Text, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist.ifBlank { "Unknown artist" }, color = Crate.Muted, fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatTime(track.durationMs), color = Crate.Muted, fontSize = 11.sp)
        if (!current) GlyphButton(Glyph.CLOSE, 13.dp, Crate.Muted, onClick = onRemove, box = 34.dp)
    }
}
