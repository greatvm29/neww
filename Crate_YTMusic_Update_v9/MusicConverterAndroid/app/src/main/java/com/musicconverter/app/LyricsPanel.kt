package com.musicconverter.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Lyrics overlay for the player. Timed lyrics (the converter embeds them when the lengths
 * match) follow playback and scroll the current line into view; tapping a line seeks to it.
 * Plain lyrics are shown as scrollable text.
 */
@Composable
fun LyricsPanel(track: Track, positionMs: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    val state by produceState<LyricsState>(LyricsState.Loading, track.id) {
        val l = LyricsReader.load(context, track)
        value = if (l == null) LyricsState.None else LyricsState.Ready(l)
    }

    Column(Modifier.fillMaxSize().background(Crate.Ink.copy(alpha = 0.97f)).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Crate.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(track.artist.ifBlank { "Unknown artist" }, color = Crate.Muted, fontSize = 12.sp, maxLines = 1)
            }
            Pill("CLOSE", false, onClose)
        }
        val s = state
        if (s !is LyricsState.Ready) {
            Message(
                if (s == LyricsState.Loading) "Reading lyrics\u2026"
                else "This file has no embedded lyrics. Songs pressed by the converter include them " +
                    "when a match is found; other files only show lyrics if their tags carry them."
            )
        } else {
            run {
                val lyrics = s.lyrics
                if (lyrics.synced) {
                    val current = lyrics.lines.indexOfLast { it.timeMs <= positionMs }
                    val list = rememberLazyListState()
                    LaunchedEffect(current) {
                        if (current >= 0) list.animateScrollToItem((current - 3).coerceAtLeast(0))
                    }
                    LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 26.dp, vertical = 24.dp)) {
                        itemsIndexed(lyrics.lines) { i, line ->
                            Text(
                                line.text.ifBlank { "\u266A" },
                                color = if (i == current) Crate.Amber else if (i < current) Crate.Muted else Crate.Text,
                                fontSize = if (i == current) 22.sp else 18.sp,
                                fontWeight = if (i == current) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().clickable { AudioEngine.seekTo(line.timeMs) }.padding(vertical = 9.dp)
                            )
                        }
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(26.dp)) {
                        Text(lyrics.plain, color = Crate.Text, fontSize = 17.sp, lineHeight = 26.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

private sealed interface LyricsState {
    data object Loading : LyricsState
    data object None : LyricsState
    data class Ready(val lyrics: Lyrics) : LyricsState
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Crate.Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}
