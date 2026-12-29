package com.relay.pacompanion

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** What Discover shows before you search: your For you picks, then recent searches. */
@Composable
fun ForYouFeed(vm: RelayViewModel, recents: List<String>, onPick: (String) -> Unit, onClear: () -> Unit) {
    val recs by vm.recs.collectAsStateWithLifecycle()
    val refreshing by vm.refreshingRecs.collectAsStateWithLifecycle()
    val enabled by vm.tasteEnabled.collectAsStateWithLifecycle()
    val taste by vm.taste.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()
    val loadingId by vm.loadingId.collectAsStateWithLifecycle()
    val askNotifications = LocalAskNotifications.current

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("For you", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (refreshing) {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp).size(20.dp), color = Crate.Amber, strokeWidth = 2.dp)
                } else if (enabled) {
                    IconButton(onClick = vm::refreshRecs) { Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Crate.Muted) }
                }
            }
        }

        when {
            !enabled -> item {
                InfoCardPadded("Learning is off", "Turn it on in Setup and Relay will suggest songs here.", Crate.Muted)
            }
            taste.events == 0 -> item {
                InfoCardPadded(
                    "Relay learns your taste",
                    "Play, queue or save a few songs and picks appear here, each with the reason it was chosen. " +
                        "Already have saved songs? Start from those.",
                    Crate.Amber
                ) {
                    OutlinedButton(onClick = vm::learnFromSaved, modifier = Modifier.padding(top = 6.dp)) { Text("Learn from my saved files") }
                }
            }
            recs.isEmpty() -> item {
                if (refreshing) SkeletonRows(3)
                else InfoCardPadded("Nothing to suggest yet", "Finding songs like the ones you like takes a few seconds.", Crate.Muted) {
                    OutlinedButton(onClick = vm::refreshRecs, modifier = Modifier.padding(top = 6.dp)) { Text("Find picks now") }
                }
            }
            else -> {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { recs.firstOrNull()?.let { vm.playRec(it) } },
                            colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)
                        ) { Text("Play top pick") }
                        OutlinedButton(onClick = { vm.addRecsToQueue(10) }) { Text("Add 10 to Up Next") }
                    }
                }
                items(recs, key = { "rec-" + it.song.id }) { rec ->
                    SongRow(
                        song = rec.song,
                        loading = loadingId == rec.song.id,
                        selected = false, selecting = false,
                        jobs = jobs, savedIds = savedIds,
                        onPlay = { vm.playRec(rec) },
                        onSelect = {},
                        onSave = { askNotifications(); vm.save(rec.song) },
                        extra = rec.reason,
                        trailing = {
                            IconButton(onClick = { vm.addRec(rec) }) {
                                Icon(Icons.Default.Add, contentDescription = "Add to Up Next", tint = Crate.Muted)
                            }
                            IconButton(onClick = { vm.dismissRec(rec) }) {
                                Icon(Icons.Default.Close, contentDescription = "Not for me", tint = Crate.Muted)
                            }
                        }
                    )
                }
            }
        }

        if (recents.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent searches", color = Crate.Muted, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClear) { Text("Clear") }
                }
            }
            items(recents, key = { "recent-$it" }) { r ->
                Text(
                    r, color = Crate.Text,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Crate.Surface)
                        .clickable { onPick(r) }.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun InfoCardPadded(title: String, body: String, color: androidx.compose.ui.graphics.Color, extra: @Composable (() -> Unit)? = null) {
    androidx.compose.foundation.layout.Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        InfoCard(title, body, color, extra)
    }
}
