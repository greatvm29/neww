package com.relay.pacompanion

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Collection: what is on the phone, what is lined up for Poweramp, and the sync status. */
@Composable
fun CollectionScreen(vm: RelayViewModel) {
    val saved by vm.saved.collectAsStateWithLifecycle()
    val upNext by vm.upNext.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()
    val loadingId by vm.loadingId.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val askNotifications = LocalAskNotifications.current
    var segment by rememberSaveable { mutableIntStateOf(0) }

    ContentWidth {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScreenTitle("Collection", "Your files, and what Poweramp can stream from Relay.")

            SyncCard(count = upNext.size, lastSync = lastSync, onSync = vm::syncToPoweramp, onOpen = vm::openPoweramp)

            SegmentedTabs(listOf("On phone (${saved.size})", "Up Next (${upNext.size})"), segment) { segment = it }

            if (segment == 0) {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (saved.isEmpty()) {
                        item {
                            Text("Nothing saved yet. Tap the download arrow next to any song.",
                                color = Crate.Muted, modifier = Modifier.padding(16.dp))
                        }
                    }
                    items(saved, key = { it.uri.toString() }) { track ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.playSaved(track) }
                                .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LetterTile(track.title, 52)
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
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { askNotifications(); vm.saveAll(upNext) }, enabled = upNext.isNotEmpty()) { Text("Save all to phone") }
                    TextButton(onClick = { vm.addRecsToQueue(10) }) { Text("Add picks for you") }
                    TextButton(onClick = vm::clearQueue, enabled = upNext.isNotEmpty()) { Text("Clear") }
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    if (upNext.isEmpty()) {
                        item {
                            Text("Nothing lined up. In Discover, tap + next to a song.",
                                color = Crate.Muted, modifier = Modifier.padding(16.dp))
                        }
                    }
                    items(upNext, key = { it.id }) { song ->
                        SongRow(
                            song = song,
                            loading = loadingId == song.id,
                            selected = false, selecting = false,
                            jobs = jobs, savedIds = savedIds,
                            onPlay = { vm.play(song, "Streaming - Up Next") },
                            onSelect = {},
                            onSave = { askNotifications(); vm.save(song) },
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
    }
}

@Composable
private fun SyncCard(count: Int, lastSync: Long?, onSync: () -> Unit, onOpen: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Crate.Surface),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusChip(
                    if (lastSync == null) "Not synced yet" else "Sync requested",
                    if (lastSync == null) Crate.Muted else Crate.Mint
                )
            }
            Text(
                if (count == 0) "Up Next is empty."
                else "$count ${if (count == 1) "song" else "songs"} in Up Next" +
                    (lastSync?.let { "  \u2022  last sync " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) }.orEmpty()),
                color = Crate.Text
            )
            Text(
                "Poweramp only rescans while Relay is open, then shows them under Folders > Relay.",
                color = Crate.Muted, style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onSync, enabled = count > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)) { Text("Sync to Poweramp") }
                OutlinedButton(onClick = onOpen) { Text("Open Poweramp") }
            }
        }
    }
}
