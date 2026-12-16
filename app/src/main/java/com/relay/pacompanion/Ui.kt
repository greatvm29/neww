package com.relay.pacompanion

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage

// ============================================================================================
// Root
// ============================================================================================

@Composable
fun RelayRoot(vm: RelayViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showNow by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snack) },
            bottomBar = {
                Column {
                    MiniPlayer(vm, onOpen = { showNow = true })
                    NavigationBar(containerColor = Crate.Surface) {
                        NavigationBarItem(
                            selected = tab == 0, onClick = { tab = 0 },
                            icon = { Icon(Icons.Default.Search, contentDescription = null) },
                            label = { Text("Search") }
                        )
                        NavigationBarItem(
                            selected = tab == 1, onClick = { tab = 1 },
                            icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                            label = { Text("Up Next") }
                        )
                        NavigationBarItem(
                            selected = tab == 2, onClick = { tab = 2; vm.refreshSaved() },
                            icon = { Icon(Icons.Default.Favorite, contentDescription = null) },
                            label = { Text("Saved") }
                        )
                        NavigationBarItem(
                            selected = tab == 3, onClick = { tab = 3 },
                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            label = { Text("Setup") }
                        )
                    }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (tab) {
                    0 -> SearchScreen(vm)
                    1 -> UpNextScreen(vm)
                    2 -> SavedScreen(vm)
                    else -> SetupScreen(vm)
                }
            }
        }

        if (showNow) {
            BackHandler { showNow = false }
            NowPlayingScreen(vm, onClose = { showNow = false })
        }
    }
}

// ============================================================================================
// Little drawn icons (the core icon set has no media controls)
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
// Mini player + Now Playing (controls Poweramp)
// ============================================================================================

@Composable
private fun MiniPlayer(vm: RelayViewModel, onOpen: () -> Unit) {
    val song by vm.nowPlaying.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val loading by vm.loadingNow.collectAsStateWithLifecycle()
    val current = song ?: return

    Column(Modifier.background(Crate.SurfaceHigh)) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Crate.Amber)
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Cover(current.listCover, 44)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        loading -> "Loading stream, tags and lyrics..."
                        paused -> "${current.artistShown.ifBlank { "Poweramp" }} - paused"
                        else -> current.artistShown.ifBlank { "Playing in Poweramp" }
                    },
                    color = Crate.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = vm::previous) { GlyphIcon(Glyph.Prev, Crate.Text) }
            IconButton(onClick = vm::togglePlayPause) { GlyphIcon(if (paused) Glyph.Play else Glyph.Pause, Crate.Amber, Modifier.size(30.dp)) }
            IconButton(onClick = vm::next) { GlyphIcon(Glyph.Next, Crate.Text) }
        }
    }
}

@Composable
private fun NowPlayingScreen(vm: RelayViewModel, onClose: () -> Unit) {
    val song by vm.nowPlaying.collectAsStateWithLifecycle()
    val info by vm.nowInfo.collectAsStateWithLifecycle()
    val loading by vm.loadingNow.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()
    val s = song ?: return

    Column(
        Modifier.fillMaxSize().background(Crate.Ink).statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close", tint = Crate.Text) }
            Text("Now playing in Poweramp", color = Crate.Muted, style = MaterialTheme.typography.labelLarge)
        }

        AsyncImage(
            model = info?.song?.coverUrl ?: s.coverUrl ?: s.thumbUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(Crate.Surface)
        )
        Spacer(Modifier.height(18.dp))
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
            Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = vm::previous, modifier = Modifier.size(56.dp)) { GlyphIcon(Glyph.Prev, Crate.Text, Modifier.size(32.dp)) }
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(Crate.Amber).clickable(onClick = vm::togglePlayPause),
                contentAlignment = Alignment.Center
            ) { GlyphIcon(if (paused) Glyph.Play else Glyph.Pause, Crate.Ink, Modifier.size(36.dp)) }
            IconButton(onClick = vm::next, modifier = Modifier.size(56.dp)) { GlyphIcon(Glyph.Next, Crate.Text, Modifier.size(32.dp)) }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val job = jobs[s.id]
            val saved = s.id in savedIds || (job != null && job.state == Downloader.State.DONE)
            val working = job != null && (job.state == Downloader.State.WORKING || job.state == Downloader.State.QUEUED)
            Button(
                onClick = { vm.save(s) },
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
        if (job0(jobs, s)?.state == Downloader.State.FAILED) {
            Text(job0(jobs, s)?.error ?: "Save failed", color = Crate.Danger, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp))
        }
        TextButton(onClick = vm::openPoweramp) { Text("Open Poweramp") }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = Crate.Line)
        Text("Lyrics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        val lyrics = info?.plainLyrics.orEmpty()
        when {
            lyrics.isNotBlank() -> Text(lyrics, color = Crate.Text, style = MaterialTheme.typography.bodyLarge, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight)
            info != null -> Text("No lyrics found for this song.", color = Crate.Muted)
            else -> Text("Loading...", color = Crate.Muted)
        }
        Spacer(Modifier.height(32.dp))
    }
}

private fun job0(jobs: Map<String, Downloader.Job>, s: Song): Downloader.Job? = jobs[s.id]

// ============================================================================================
// Search
// ============================================================================================

@Composable
private fun SearchScreen(vm: RelayViewModel) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val fromLink by vm.fromLink.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            placeholder = { Text("Search songs, or paste a YouTube link") },
            trailingIcon = {
                IconButton(onClick = { vm.search() }) { Icon(Icons.Default.Search, contentDescription = "Search", tint = Crate.Amber) }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Crate.SurfaceHigh, unfocusedContainerColor = Crate.SurfaceHigh,
                focusedBorderColor = Crate.Amber, unfocusedBorderColor = Crate.Line
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.search() }),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Crate.Amber)
        if (status.isNotEmpty()) {
            Text(status, color = Crate.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (fromLink && results.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${results.size} songs", color = Crate.Muted, modifier = Modifier.weight(1f))
                Button(
                    onClick = { vm.saveAll(results) },
                    colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)
                ) { Text("Save all") }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(results, key = { it.id }) { song ->
                SongRow(
                    song = song, jobs = jobs, savedIds = savedIds,
                    onPlay = { vm.play(song) },
                    onSave = { vm.save(song) },
                    trailing = {
                        IconButton(onClick = { vm.enqueue(song) }) {
                            Icon(Icons.Default.Add, contentDescription = "Add to Up Next", tint = Crate.Muted)
                        }
                    }
                )
            }
        }
    }
}

// ============================================================================================
// Up Next
// ============================================================================================

@Composable
private fun UpNextScreen(vm: RelayViewModel) {
    val list by vm.upNext.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTitle("Up Next", "Plays in Poweramp's own queue: Folders > Relay, after you sync.")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = vm::syncToPoweramp, enabled = list.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)
            ) { Text("Sync to Poweramp") }
            OutlinedButton(onClick = vm::openPoweramp) { Text("Open Poweramp") }
            TextButton(onClick = vm::clearQueue, enabled = list.isNotEmpty()) { Text("Clear") }
        }
        if (list.isEmpty()) {
            Text("Nothing queued. Search for a song and tap + to add it.", color = Crate.Muted, modifier = Modifier.padding(16.dp))
        } else {
            TextButton(onClick = { vm.saveAll(list) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Save all to phone")
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { song ->
                SongRow(
                    song = song, jobs = jobs, savedIds = savedIds,
                    onPlay = { vm.play(song) },
                    onSave = { vm.save(song) },
                    trailing = {
                        IconButton(onClick = { vm.remove(song) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove", tint = Crate.Muted)
                        }
                    }
                )
            }
        }
    }
}

// ============================================================================================
// Saved (what Relay has put on the phone)
// ============================================================================================

@Composable
private fun SavedScreen(vm: RelayViewModel) {
    val saved by vm.saved.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val active = jobs.values.filter { it.state != Downloader.State.DONE }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTitle("Saved", "Files in Music/Relay. Poweramp finds them like any other music.")
        LazyColumn(Modifier.fillMaxSize()) {
            items(active, key = { "job-" + it.song.id }) { job ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(job.song.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    when (job.state) {
                        Downloader.State.FAILED ->
                            Text(job.error ?: "Failed", color = Crate.Danger, style = MaterialTheme.typography.bodySmall)
                        Downloader.State.QUEUED -> {
                            Text("Waiting...", color = Crate.Muted, style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp), color = Crate.Amber)
                        }
                        else -> {
                            Text("Saving ${job.progress.toInt()}%", color = Crate.Muted, style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(
                                progress = { (job.progress / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = Crate.Amber
                            )
                        }
                    }
                }
            }
            if (saved.isEmpty() && active.isEmpty()) {
                item { Text("Nothing saved yet. Tap the download arrow next to any song.", color = Crate.Muted, modifier = Modifier.padding(16.dp)) }
            }
            items(saved, key = { it.uri.toString() }) { track ->
                Row(
                    Modifier.fillMaxWidth().clickable { vm.playSaved(track) }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)).background(Crate.SurfaceHigh),
                        contentAlignment = Alignment.Center
                    ) { Text(track.title.take(1).uppercase(), color = Crate.Amber, fontWeight = FontWeight.Bold) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(
                            listOf(track.artist, track.durationSec.asClock()).filter { it.isNotBlank() }.joinToString("  \u2022  "),
                            color = Crate.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    IconButton(onClick = { vm.deleteSaved(track) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Crate.Muted)
                    }
                }
            }
        }
    }
}

// ============================================================================================
// Setup
// ============================================================================================

@Composable
private fun SetupScreen(vm: RelayViewModel) {
    val engineNote by vm.engineNote.collectAsStateWithLifecycle()
    val format by vm.format.collectAsStateWithLifecycle()
    val installed = vm.powerampInstalled()

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Setup", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        InfoCard(
            title = if (installed) "Poweramp found" else "Poweramp not found",
            body = if (installed) "Tap any song to play it in Poweramp." else "Install Poweramp (build 862 or newer), then come back.",
            color = if (installed) Crate.Mint else Crate.Danger
        )

        InfoCard(
            title = "Save format",
            body = "MP3 192 kbps: converted, tagged with cover and lyrics (same as the original Crate download).\n" +
                "M4A original: no conversion, much faster, no quality loss, same tags.",
            color = Crate.Amber
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                FormatButton("MP3 192k", format == Downloader.Format.MP3) { vm.setFormat(Downloader.Format.MP3) }
                FormatButton("M4A original", format == Downloader.Format.M4A) { vm.setFormat(Downloader.Format.M4A) }
            }
        }

        InfoCard(
            title = "Show Up Next inside Poweramp's library",
            body = "1. In Poweramp open Settings > Library > Music Folders.\n" +
                "2. Tap + and choose \"Relay\", then confirm.\n" +
                "3. Add songs here, tap Sync to Poweramp, and open Folders > Relay in Poweramp.\n\n" +
                "Songs there behave like normal tracks: queues, playlists, crossfade, EQ.",
            color = Crate.Amber
        )

        InfoCard(
            title = "Streaming leaves nothing behind",
            body = "Streamed audio goes from YouTube into Poweramp and is never written to storage. Only titles, " +
                "cover images and lyrics are cached, so replays are instant. Use Save to keep a song.",
            color = Crate.Amber
        )

        Button(onClick = vm::updateEngine, colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)) {
            Text("Update yt-dlp")
        }
        if (engineNote.isNotEmpty()) Text(engineNote, color = Crate.Muted)
        Text("If searches or playback start failing, update yt-dlp. YouTube changes often.",
            color = Crate.Muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun FormatButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}

@Composable
private fun InfoCard(title: String, body: String, color: Color, extra: @Composable (() -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = Crate.Surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = color, fontWeight = FontWeight.SemiBold)
            Text(body, color = Crate.Text, style = MaterialTheme.typography.bodyMedium)
            extra?.invoke()
        }
    }
}

// ============================================================================================
// Shared pieces
// ============================================================================================

@Composable
private fun ScreenTitle(title: String, subtitle: String) {
    Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Crate.Muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Cover(url: String, sizeDp: Int) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(6.dp)).background(Crate.SurfaceHigh)
    )
}

/** Poweramp-style library row: square art, title, "artist - album - length", actions on the right. */
@Composable
private fun SongRow(
    song: Song,
    jobs: Map<String, Downloader.Job>,
    savedIds: Set<String>,
    onPlay: () -> Unit,
    onSave: () -> Unit,
    trailing: @Composable () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(song.listCover, 56)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val sub = listOf(song.artistShown, song.album, song.durationSec.asClock())
                .filter { it.isNotBlank() }.joinToString("  \u2022  ")
            Text(sub, color = Crate.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        SaveButton(song, jobs, savedIds, onSave)
        trailing()
    }
}

/** Download arrow -> progress ring -> check mark. */
@Composable
private fun SaveButton(song: Song, jobs: Map<String, Downloader.Job>, savedIds: Set<String>, onSave: () -> Unit) {
    val job = jobs[song.id]
    val saved = song.id in savedIds || (job != null && job.state == Downloader.State.DONE)
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onSave), contentAlignment = Alignment.Center) {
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
