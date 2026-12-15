package com.relay.pacompanion

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage

@Composable
fun RelayRoot(vm: RelayViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            Column {
                NowPlayingBar(vm)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = tab == 0, onClick = { tab = 0 },
                        icon = { Icon(Icons.Default.Search, contentDescription = null) },
                        label = { Text("Search") }
                    )
                    NavigationBarItem(
                        selected = tab == 1, onClick = { tab = 1 },
                        icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        label = { Text("Up Next") }
                    )
                    NavigationBarItem(
                        selected = tab == 2, onClick = { tab = 2 },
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
                else -> SetupScreen(vm)
            }
        }
    }
}

// --------------------------------------------------------------------------------------------
// Now playing strip (controls Poweramp)
// --------------------------------------------------------------------------------------------

@Composable
private fun NowPlayingBar(vm: RelayViewModel) {
    val song by vm.nowPlaying.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val current = song ?: return
    Row(
        Modifier.fillMaxWidth().background(RelayColors.Surface).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(current, 40)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(
                if (paused) "Paused in Poweramp" else "Playing in Poweramp",
                color = RelayColors.Muted, style = MaterialTheme.typography.bodySmall
            )
        }
        TextButton(onClick = vm::previous) { Text("Prev") }
        TextButton(onClick = vm::togglePlayPause) { Text(if (paused) "Play" else "Pause") }
        TextButton(onClick = vm::next) { Text("Next") }
    }
}

// --------------------------------------------------------------------------------------------
// Search
// --------------------------------------------------------------------------------------------

@Composable
private fun SearchScreen(vm: RelayViewModel) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            singleLine = true,
            placeholder = { Text("Search songs on YouTube") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.search() }),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotEmpty()) {
            Text(status, color = RelayColors.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(results, key = { it.id }) { song ->
                SongRow(
                    song = song,
                    onClick = { vm.play(song) },
                    actionIcon = Icons.Default.Add,
                    actionLabel = "Add to Up Next",
                    onAction = { vm.enqueue(song) }
                )
            }
        }
    }
}

// --------------------------------------------------------------------------------------------
// Up Next
// --------------------------------------------------------------------------------------------

@Composable
private fun UpNextScreen(vm: RelayViewModel) {
    val list by vm.upNext.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "Up Next", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)
        )
        Text(
            "These songs appear in Poweramp under Folders > Relay once you sync.",
            color = RelayColors.Muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(onClick = vm::syncToPoweramp, enabled = list.isNotEmpty()) { Text("Sync to Poweramp") }
            OutlinedButton(onClick = vm::openPoweramp) { Text("Open Poweramp") }
            TextButton(onClick = vm::clearQueue, enabled = list.isNotEmpty()) { Text("Clear") }
        }
        if (list.isEmpty()) {
            Text(
                "Nothing queued. Search for a song and tap + to add it.",
                color = RelayColors.Muted, modifier = Modifier.padding(16.dp)
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { song ->
                SongRow(
                    song = song,
                    onClick = { vm.play(song) },
                    actionIcon = Icons.Default.Delete,
                    actionLabel = "Remove",
                    onAction = { vm.remove(song) }
                )
            }
        }
    }
}

// --------------------------------------------------------------------------------------------
// Setup
// --------------------------------------------------------------------------------------------

@Composable
private fun SetupScreen(vm: RelayViewModel) {
    val engineNote by vm.engineNote.collectAsStateWithLifecycle()
    val installed = vm.powerampInstalled()

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Setup", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        InfoCard(
            title = if (installed) "Poweramp found" else "Poweramp not found",
            body = if (installed) "Tap any song to play it in Poweramp."
            else "Install Poweramp (build 862 or newer), then come back.",
            good = installed
        )

        InfoCard(
            title = "Optional: show Up Next inside Poweramp's library",
            body = "1. In Poweramp open Settings > Library > Music Folders.\n" +
                "2. Tap + and choose \"Relay\", then confirm.\n" +
                "3. Add songs here, tap Sync to Poweramp, and open Folders > Relay in Poweramp.\n\n" +
                "Songs there behave like normal tracks: queues, playlists, crossfade, EQ.",
            good = null
        )

        InfoCard(
            title = "Nothing is saved",
            body = "Audio is streamed straight from YouTube into Poweramp and is never written to storage. " +
                "Only the titles in your Up Next list and cover thumbnails are kept.",
            good = null
        )

        Button(onClick = vm::updateEngine) { Text("Update yt-dlp") }
        if (engineNote.isNotEmpty()) Text(engineNote, color = RelayColors.Muted)
        Text(
            "If searches or playback start failing, update yt-dlp. YouTube changes often.",
            color = RelayColors.Muted, style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun InfoCard(title: String, body: String, good: Boolean?) {
    Card(colors = CardDefaults.cardColors(containerColor = RelayColors.Surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val color = when (good) {
                true -> RelayColors.Good
                false -> RelayColors.Bad
                null -> RelayColors.Accent
            }
            Text(title, color = color, fontWeight = FontWeight.SemiBold)
            Text(body, color = RelayColors.Text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// --------------------------------------------------------------------------------------------
// Shared bits
// --------------------------------------------------------------------------------------------

@Composable
private fun Cover(song: Song, sizeDp: Int) {
    AsyncImage(
        model = song.thumbUrl,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(6.dp)).background(RelayColors.Surface)
    )
}

@Composable
private fun SongRow(
    song: Song,
    onClick: () -> Unit,
    actionIcon: ImageVector,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(song, 52)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val sub = listOf(song.artist, song.durationSec.asClock()).filter { it.isNotBlank() }.joinToString(" - ")
            Text(sub, color = RelayColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onAction) { Icon(actionIcon, contentDescription = actionLabel) }
    }
}
