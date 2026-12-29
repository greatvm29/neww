package com.relay.pacompanion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Discover: search, results, selecting tracks, choosing the save format. */
@Composable
fun DiscoverScreen(vm: RelayViewModel) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val fromLink by vm.fromLink.collectAsStateWithLifecycle()
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val savedIds by vm.savedIds.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val loadingId by vm.loadingId.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val format by vm.format.collectAsStateWithLifecycle()
    val askNotifications = LocalAskNotifications.current
    val installed = vm.powerampInstalled()

    ContentWidth {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScreenTitle("Discover", "Search YouTube. Tap to play in Poweramp, arrow to keep.") {
                StatusChip(if (installed) "Poweramp" else "No Poweramp", if (installed) Crate.Mint else Crate.Danger)
            }

            OutlinedTextField(
                value = query,
                onValueChange = { vm.query.value = it },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                placeholder = { Text("Search songs, or paste a YouTube link") },
                trailingIcon = {
                    IconButton(onClick = { vm.search() }) {
                        Icon(Icons.Default.Search, contentDescription = "Search", tint = Crate.Amber)
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Crate.SurfaceHigh, unfocusedContainerColor = Crate.SurfaceHigh,
                    focusedBorderColor = Crate.Amber, unfocusedBorderColor = Crate.Line
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search() }),
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)
            )

            // format selection
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Save as", color = Crate.Muted, style = MaterialTheme.typography.bodySmall)
                FormatPill("MP3 192k", format == Downloader.Format.MP3) { vm.setFormat(Downloader.Format.MP3) }
                FormatPill("M4A original", format == Downloader.Format.M4A) { vm.setFormat(Downloader.Format.M4A) }
            }

            if (selection.isNotEmpty()) {
                SelectionBar(
                    count = selection.size,
                    onSave = { askNotifications(); vm.saveSelected() },
                    onQueue = vm::queueSelected,
                    onClear = vm::clearSelection
                )
            } else if (fromLink && results.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${results.size} songs", color = Crate.Muted, modifier = Modifier.weight(1f))
                    Button(
                        onClick = { askNotifications(); vm.saveAll(results) },
                        colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)
                    ) { Text("Save all") }
                }
            }

            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = Crate.Amber)
            if (status.isNotEmpty()) {
                Text(status, color = Crate.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }

            when {
                busy && results.isEmpty() -> SkeletonRows()
                results.isEmpty() -> ForYouFeed(vm, recents, onPick = { vm.search(it) }, onClear = vm::clearRecents)
                else -> LazyColumn(Modifier.fillMaxSize().alpha(if (busy) 0.5f else 1f)) {
                    items(results, key = { it.id }) { song ->
                        SongRow(
                            song = song,
                            loading = loadingId == song.id,
                            selected = song.id in selection,
                            selecting = selection.isNotEmpty(),
                            jobs = jobs, savedIds = savedIds,
                            onPlay = { vm.play(song) },
                            onSelect = { vm.toggleSelect(song.id) },
                            onSave = { askNotifications(); vm.save(song) },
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
    }
}

@Composable
private fun FormatPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Crate.Amber else Color.Transparent)
            .border(1.dp, if (selected) Crate.Amber else Crate.Line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(label, color = if (selected) Crate.Ink else Crate.Text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SelectionBar(count: Int, onSave: () -> Unit, onQueue: () -> Unit, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp)).background(Crate.SurfaceHigh).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("$count selected", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Button(onClick = onSave, colors = ButtonDefaults.buttonColors(containerColor = Crate.Amber, contentColor = Crate.Ink)) { Text("Save") }
        OutlinedButton(onClick = onQueue) { Text("Up Next") }
        TextButton(onClick = onClear) { Text("Clear") }
    }
}
