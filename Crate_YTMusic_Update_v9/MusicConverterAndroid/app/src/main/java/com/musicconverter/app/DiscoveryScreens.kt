@file:OptIn(ExperimentalFoundationApi::class)

package com.musicconverter.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun SearchScreen() {
    val tracks by LocalLibrary.tracks.collectAsState()
    val player by AudioEngine.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var recent by rememberSaveable { mutableStateOf(listOf<String>()) }
    val q = query.trim()
    val results = remember(tracks, q) {
        if (q.isBlank()) emptyList() else tracks.filter {
            it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) ||
                it.albumArtist.contains(q, true) || it.genre.contains(q, true) || it.composer.contains(q, true)
        }.take(500)
    }

    Column(Modifier.fillMaxSize().background(Crate.Ink)) {
        Text("SEARCH", color = Crate.Text, fontSize = 21.sp, fontWeight = FontWeight.Black,
            letterSpacing = 4.sp, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Songs, albums, artists, genres…", color = Crate.Muted) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Crate.Text, unfocusedTextColor = Crate.Text,
                focusedBorderColor = Crate.Amber, unfocusedBorderColor = Crate.Line,
                cursorColor = Crate.Amber
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)
        )
        if (q.isBlank()) {
            Text("RECENT SEARCHES", color = Crate.Muted, fontSize = 11.sp, letterSpacing = 2.sp,
                modifier = Modifier.padding(start = 22.dp, top = 22.dp, bottom = 8.dp))
            if (recent.isEmpty()) {
                Text("Search your music collection by track, album, artist, genre or composer.",
                    color = Crate.Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            } else {
                recent.forEach { term ->
                    Row(Modifier.fillMaxWidth().clickable { query = term }.padding(horizontal = 22.dp, vertical = 10.dp)) {
                        Text(term, color = Crate.Text, modifier = Modifier.weight(1f))
                        Text("↗", color = Crate.Muted)
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${results.size} TRACKS", color = Crate.Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
                if (results.isNotEmpty()) Pill("PLAY ALL", true, {
                    recent = (listOf(q) + recent.filterNot { it.equals(q, true) }).take(8)
                    AudioEngine.play(results, 0)
                })
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
                if (results.isEmpty()) item {
                    Text("No matches found.", color = Crate.Muted, fontSize = 13.sp, modifier = Modifier.padding(22.dp))
                }
                items(results, key = { it.id }) { track ->
                    var menu by remember(track.id) { mutableStateOf(false) }
                    val artistLine = track.artist.ifBlank { "Unknown artist" }
                    val albumLine = track.album.ifBlank { "Unknown album" }
                    Row(
                        Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                recent = (listOf(q) + recent.filterNot { it.equals(q, true) }).take(8)
                                AudioEngine.play(results, results.indexOfFirst { it.id == track.id })
                            },
                            onLongClick = { menu = true }
                        ).padding(horizontal = 20.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArt(track, 46.dp, corner = 7.dp, px = 96)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = if (track.id == player.current?.id) Crate.Amber else Crate.Text,
                                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$artistLine · $albumLine",
                                color = Crate.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box {
                            Text("⋮", color = Crate.Muted, fontSize = 22.sp,
                                modifier = Modifier.clickable { menu = true }.padding(horizontal = 8.dp))
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Play next") }, onClick = { menu = false; AudioEngine.playNext(track) })
                                DropdownMenuItem(text = { Text("Add to queue") }, onClick = { menu = false; AudioEngine.addToQueue(track) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MenuScreen(onOpenPress: () -> Unit, onOpenSettings: () -> Unit) {
    var showAbout by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Crate.Ink)) {
        Text("MORE", color = Crate.Text, fontSize = 21.sp, fontWeight = FontWeight.Black,
            letterSpacing = 4.sp, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 18.dp))
        MenuRow("Music converter", "Download and prepare tracks for your library", Glyph.DISC, onOpenPress)
        MenuRow("Settings", "Playback, library, interface and audio options", Glyph.SLIDERS, onOpenSettings)
        MenuRow("About Crate", "Version, acknowledgements and open-source notices", Glyph.LIST) { showAbout = true }
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false }, containerColor = Crate.Surface,
            title = { Text("Crate", color = Crate.Text) },
            text = { Text("A local music player and music preparation tool. Playback is powered by Android Media3; audio effects depend on device support.", color = Crate.Muted) },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Close", color = Crate.Amber) } }
        )
    }
}

@Composable
private fun MenuRow(title: String, subtitle: String, glyph: Glyph, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Crate.SurfaceHigh), contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, Crate.Amber, Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Crate.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Crate.Muted, fontSize = 11.sp)
        }
        Text("›", color = Crate.Muted, fontSize = 22.sp)
    }
}

private enum class SettingsPage(val title: String, val subtitle: String) {
    ROOT("SETTINGS", ""),
    INTERFACE("INTERFACE", "Player layout, background, keep screen on"),
    PLAYBACK("PLAYBACK", "Speed, skip silence, headset behaviour, queue"),
    LIBRARY("LIBRARY", "View style, folders, short tracks"),
    AUDIO("AUDIO", "Equalizer, limiter and output profiles"),
    ABOUT("ABOUT", "What is and is not supported")
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenEqualizer: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { PlayerPrefs.prefs(context) }
    var page by rememberSaveable { mutableStateOf(SettingsPage.ROOT.name) }
    val current = SettingsPage.valueOf(page)
    androidx.activity.compose.BackHandler(enabled = current != SettingsPage.ROOT) { page = SettingsPage.ROOT.name }

    Column(Modifier.fillMaxSize().background(Crate.Ink).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("\u2039", color = Crate.Amber, fontSize = 28.sp,
                modifier = Modifier.clickable { if (current == SettingsPage.ROOT) onBack() else page = SettingsPage.ROOT.name }.padding(end = 14.dp))
            Text(current.title, color = Crate.Text, fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (current) {
                SettingsPage.ROOT -> RootSettings { page = it.name }
                SettingsPage.INTERFACE -> InterfaceSettings(prefs)
                SettingsPage.PLAYBACK -> PlaybackSettings(prefs)
                SettingsPage.LIBRARY -> LibrarySettings(prefs)
                SettingsPage.AUDIO -> AudioSettings(onOpenEqualizer)
                SettingsPage.ABOUT -> AboutSettings()
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RootSettings(onSelect: (SettingsPage) -> Unit) {
    SettingsPage.entries.filter { it != SettingsPage.ROOT }.forEach { entry ->
        MenuRow(entry.title.lowercase().replaceFirstChar { it.uppercase() }, entry.subtitle, Glyph.SLIDERS) { onSelect(entry) }
    }
}

@Composable
private fun AudioSettings(onOpenEqualizer: () -> Unit) {
    MenuRow("Open equalizer", "Graphic and parametric EQ, preamp, tone, balance, limiter", Glyph.SLIDERS, onOpenEqualizer)
    SettingsNote("Equalizer, preamp, tone, balance and limiter settings are saved automatically and can be kept " +
        "separately for speaker, wired headset, Bluetooth and USB outputs (Equalizer \u203a Output).")
}

@Composable
private fun AboutSettings() {
    SettingsNote(
        "Supported: local MP3/FLAC/AAC/OGG/WAV playback through Android's decoders (whatever your device supports), " +
            "queue and playlists (M3U/M3U8 import and export), embedded lyrics, app-side equalizer and limiter, " +
            "ExoPlayer playback, playlist downloading and tagging."
    )
    SettingsNote(
        "Not supported: bit-perfect or exclusive USB output, DSD, ReplayGain, crossfade, Android Auto, widgets and skins. " +
            "The app does not display output specifications it cannot measure."
    )
}

@Composable
private fun InterfaceSettings(prefs: android.content.SharedPreferences) {
    var dynamicBackground by remember { mutableStateOf(prefs.getBoolean(PlayerPrefs.DYNAMIC_BG, true)) }
    var showVisualizer by remember { mutableStateOf(prefs.getBoolean(PlayerPrefs.SHOW_VISUALIZER, true)) }
    var keepOn by remember { mutableStateOf(prefs.getBoolean(PlayerPrefs.KEEP_SCREEN_ON, false)) }
    var layout by remember { mutableStateOf(prefs.getString(PlayerPrefs.PLAYER_LAYOUT, "Default") ?: "Default") }
    SettingSwitch("Dynamic artwork background", "Tint the player background from the current cover", dynamicBackground) {
        dynamicBackground = it; prefs.edit().putBoolean(PlayerPrefs.DYNAMIC_BG, it).apply()
    }
    SettingSwitch("Spectrum visualizer", "Show the live spectrum on the player screen", showVisualizer) {
        showVisualizer = it; prefs.edit().putBoolean(PlayerPrefs.SHOW_VISUALIZER, it).apply()
    }
    SettingSwitch("Keep screen on in player", "Stops the display from sleeping while the player is open", keepOn) {
        keepOn = it; prefs.edit().putBoolean(PlayerPrefs.KEEP_SCREEN_ON, it).apply()
    }
    SettingsHeader("PLAYER LAYOUT")
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Default", "Alternative", "Full cover").forEach { option ->
            Pill(option.uppercase(), layout == option, {
                layout = option; prefs.edit().putString(PlayerPrefs.PLAYER_LAYOUT, option).apply()
            }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PlaybackSettings(prefs: android.content.SharedPreferences) {
    var skipSilence by remember { mutableStateOf(prefs.getBoolean(PlayerPrefs.SKIP_SILENCE, false)) }
    var speed by remember { mutableStateOf(prefs.getFloat(PlayerPrefs.SPEED, 1f)) }
    var pauseOnUnplug by remember { mutableStateOf(prefs.getBoolean(PlayerPrefs.PAUSE_ON_UNPLUG, true)) }
    SettingSwitch("Pause when headphones disconnect", "Pause when wired or Bluetooth output is lost", pauseOnUnplug) {
        pauseOnUnplug = it; prefs.edit().putBoolean(PlayerPrefs.PAUSE_ON_UNPLUG, it).apply()
    }
    SettingSwitch("Skip silence", "Skips silent stretches inside tracks", skipSilence) {
        skipSilence = it; prefs.edit().putBoolean(PlayerPrefs.SKIP_SILENCE, it).apply()
    }
    SettingsHeader("PLAYBACK SPEED  ${"%.2f".format(speed)}x")
    androidx.compose.material3.Slider(
        value = speed,
        onValueChange = { speed = (it * 20).roundToInt() / 20f },
        onValueChangeFinished = { prefs.edit().putFloat(PlayerPrefs.SPEED, speed).apply() },
        valueRange = 0.5f..2f,
        modifier = Modifier.padding(horizontal = 18.dp),
        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Crate.Amber, activeTrackColor = Crate.Amber, inactiveTrackColor = Crate.Line)
    )
    Row(Modifier.padding(horizontal = 18.dp)) { Pill("RESET TO 1.00x", speed == 1f, { speed = 1f; prefs.edit().putFloat(PlayerPrefs.SPEED, 1f).apply() }) }
    SettingsNote("Speed changes keep the pitch of the music natural where the device supports it.")
}

@Composable
private fun LibrarySettings(prefs: android.content.SharedPreferences) {
    var view by remember { mutableStateOf(prefs.getString(PlayerPrefs.LIBRARY_VIEW, "List") ?: "List") }
    var hideShort by remember { mutableStateOf(prefs.getBoolean(PlayerPrefs.HIDE_SHORT, false)) }
    var shortSeconds by remember { mutableStateOf(prefs.getInt(PlayerPrefs.SHORT_SECONDS, 30)) }
    SettingsHeader("DEFAULT VIEW STYLE FOR ALBUMS, ARTISTS AND OTHER GROUPS")
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("List", "Compact", "Grid").forEach { option ->
            Pill(option.uppercase(), view == option, {
                view = option; prefs.edit().putString(PlayerPrefs.LIBRARY_VIEW, option).apply()
            }, Modifier.weight(1f))
        }
    }
    SettingSwitch("Hide short tracks", "Leave out tracks shorter than ${shortSeconds}s (sound effects, voice notes)", hideShort) {
        hideShort = it; prefs.edit().putBoolean(PlayerPrefs.HIDE_SHORT, it).apply()
    }
    if (hideShort) {
        androidx.compose.material3.Slider(
            value = shortSeconds.toFloat(),
            onValueChange = { shortSeconds = it.roundToInt() },
            onValueChangeFinished = { prefs.edit().putInt(PlayerPrefs.SHORT_SECONDS, shortSeconds).apply() },
            valueRange = 10f..120f,
            modifier = Modifier.padding(horizontal = 18.dp),
            colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Crate.Amber, activeTrackColor = Crate.Amber, inactiveTrackColor = Crate.Line)
        )
    }
}

@Composable
private fun SettingsHeader(text: String) {
    Text(text, color = Crate.Muted, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.padding(start = 22.dp, top = 20.dp, bottom = 8.dp, end = 18.dp))
}

@Composable
private fun SettingsNote(text: String) {
    Text(text, color = Crate.Muted, fontSize = 12.sp, modifier = Modifier.padding(22.dp))
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 22.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Crate.Text, fontSize = 14.sp)
            Text(subtitle, color = Crate.Muted, fontSize = 11.sp)
        }
        Pill(if (checked) "ON" else "OFF", checked, { onChange(!checked) })
    }
}
