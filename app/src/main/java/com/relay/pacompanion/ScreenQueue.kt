package com.relay.pacompanion

import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Queue: saves that are pending, running, failed or finished. The record spins while one runs. */
@Composable
fun QueueScreen(vm: RelayViewModel) {
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val batch by vm.batch.collectAsStateWithLifecycle()
    val all = jobs.values.toList()
    val pending = all.filter { it.state == Downloader.State.QUEUED || it.state == Downloader.State.WORKING }
    val problems = all.filter { it.state == Downloader.State.FAILED || it.state == Downloader.State.CANCELLED }
    val done = all.filter { it.state == Downloader.State.DONE }.reversed()
    val working = pending.firstOrNull { it.state == Downloader.State.WORKING }

    // the record's label is the cover of the song being saved
    val cover = remember(working?.song?.id) {
        working?.let { Enricher.peek(it.song.id)?.coverJpeg }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }

    ContentWidth {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScreenTitle(
                "Queue",
                when {
                    pending.isNotEmpty() -> "Saving ${minOf(batch.finished + 1, batch.total)} of ${batch.total}. Keeps going if you leave the app."
                    all.isEmpty() -> "Saves you start appear here."
                    else -> "All done."
                }
            )
            Turntable(
                spinning = working != null,
                progress = (working?.progress ?: 0f) / 100f,
                cover = cover,
                glow = Crate.Coral,
                modifier = Modifier.fillMaxWidth().aspectRatio(2.1f).padding(horizontal = 16.dp)
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = vm::cancelAllSaves, enabled = pending.isNotEmpty()) { Text("Cancel all") }
                TextButton(onClick = vm::clearFinished, enabled = problems.isNotEmpty() || done.isNotEmpty()) { Text("Clear finished") }
            }

            LazyColumn(Modifier.fillMaxSize()) {
                if (pending.isNotEmpty()) item { SectionLabel("In progress") }
                items(pending, key = { "p-" + it.song.id }) { e ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.song.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Text(
                                    if (e.state == Downloader.State.QUEUED) "Waiting..." else
                                        "${e.phase.ifBlank { "Working" }}" +
                                            (if (e.progress > 0f && e.phase == "Downloading") "  ${e.progress.toInt()}%" else ""),
                                    color = Crate.Amber, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            IconButton(onClick = { vm.cancelSave(e.song.id) }) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Crate.Muted)
                            }
                        }
                        if (e.state == Downloader.State.WORKING && e.progress > 0f && e.phase == "Downloading") {
                            LinearProgressIndicator(
                                progress = { (e.progress / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = Crate.Amber
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp), color = Crate.Amber)
                        }
                    }
                }

                if (problems.isNotEmpty()) item { SectionLabel("Needs attention") }
                items(problems, key = { "f-" + it.song.id }) { e ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.song.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            Text(
                                if (e.state == Downloader.State.CANCELLED) "Cancelled" else (e.error ?: "Failed"),
                                color = if (e.state == Downloader.State.CANCELLED) Crate.Muted else Crate.Danger,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        OutlinedButton(onClick = { vm.retrySave(e.song.id) }) { Text("Retry") }
                    }
                }

                if (done.isNotEmpty()) item { SectionLabel("Finished") }
                items(done, key = { "d-" + it.song.id }) { e ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(e.song.label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text("Saved to Music/Relay" + (e.note?.let { "  \u2022  $it" }.orEmpty()), color = Crate.Mint,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), color = Crate.Muted, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp))
}
