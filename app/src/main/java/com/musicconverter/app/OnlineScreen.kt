package com.musicconverter.app

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

import android.net.Uri
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Search tab: on-device search, YouTube search (played natively via yt-dlp), and saved songs. */
@Composable
fun SearchHub() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("online_saved", Context.MODE_PRIVATE) }
    var mode by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Song>()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(prefs.all.mapValues { it.value.toString() }) }

    fun search() {
        val q = query.trim()
        if (q.isEmpty() || busy) return
        busy = true
        status = "Searching..."
        scope.launch {
            try {
                Engine.ensureReady(context)
                results = Engine.extractPlaylist("ytsearch20:$q", "search")
                status = if (results.isEmpty()) "No results" else ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = Engine.summarizeError(e)
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth()) {
            listOf("On device", "YouTube", "Saved").forEachIndexed { i, label ->
                TextButton(onClick = { mode = i }, modifier = Modifier.weight(1f)) {
                    Text(label, color = if (mode == i) Crate.Amber else Crate.Muted)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (mode) {
                0 -> SearchScreen()
                1 -> Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Search songs", color = Crate.Muted) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                    if (status.isNotEmpty()) Text(status, color = Crate.Muted, modifier = Modifier.padding(16.dp))
                    LazyColumn {
                        items(results, key = { it.url }) { song ->
                            val title = "${song.artist} - ${song.title}"
                            SongRow(title, if (song.url in saved) "Saved" else "Save", {
                                AudioEngine.play(results.map { YtStream.track(it) }, results.indexOf(song))
                            }) {
                                prefs.edit().putString(song.url, title).apply()
                                saved = saved + (song.url to title)
                            }
                        }
                    }
                }
                else -> LazyColumn {
                    val list = saved.entries.toList()
                    items(list, key = { it.key }) { (link, title) ->
                        SongRow(title, "Remove", {
                            // Links saved by the old web view work too: only the video id matters.
                            val tracks = list.mapNotNull { (url, name) ->
                                Uri.parse(url).getQueryParameter("v")?.let {
                                    url to YtStream.track(Song(title = name, artist = "", url = "https://www.youtube.com/watch?v=$it"))
                                }
                            }
                            val at = tracks.indexOfFirst { it.first == link }
                            if (at >= 0) AudioEngine.play(tracks.map { it.second }, at)
                        }) {
                            prefs.edit().remove(link).apply()
                            saved = saved - link
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongRow(title: String, action: String, onPlay: () -> Unit, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(start = 16.dp)) {
        Text(title, color = Crate.Text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 14.dp))
        TextButton(onClick = onAction) { Text(action, color = Crate.Muted) }
    }
}
