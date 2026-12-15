package com.musicconverter.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class CrateTab(val label: String, val glyph: Glyph) {
    PLAYER("PLAYER", Glyph.PLAY),
    LIBRARY("LIBRARY", Glyph.LIST),
    EQUALIZER("EQUALIZER", Glyph.SLIDERS),
    SEARCH("SEARCH", Glyph.SEARCH),
    MENU("MENU", Glyph.MORE),
    PRESS("PRESS", Glyph.DISC),
    SETTINGS("SETTINGS", Glyph.SLIDERS)
}

/** Poweramp-style navigation: player, library, equalizer, search and menu. */
@Composable
fun CrateRootScreen(sharedUrl: String?, onSharedUrlConsumed: () -> Unit) {
    val context = LocalContext.current
    var tabName by rememberSaveable { mutableStateOf(CrateTab.PRESS.name) }
    val tab = CrateTab.valueOf(tabName)
    val holder: SaveableStateHolder = rememberSaveableStateHolder()
    val player by AudioEngine.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { AudioEngine.connect(context) }
    LaunchedEffect(sharedUrl) { if (sharedUrl != null) tabName = CrateTab.PRESS.name }
    BackHandler(enabled = tab != CrateTab.PRESS) {
        tabName = if (tab == CrateTab.SETTINGS) CrateTab.MENU.name else CrateTab.PRESS.name
    }

    Column(modifier = Modifier.fillMaxSize().background(Crate.Ink)) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
            holder.SaveableStateProvider(tabName) {
                when (tab) {
                    CrateTab.PLAYER -> NowPlayingScreen(
                        onOpenLibrary = { tabName = CrateTab.LIBRARY.name },
                        onOpenDsp = { tabName = CrateTab.EQUALIZER.name },
                        onOpenConverter = { tabName = CrateTab.PRESS.name }
                    )
                    CrateTab.LIBRARY -> LibraryScreen(onGoToPress = { tabName = CrateTab.PRESS.name })
                    CrateTab.EQUALIZER -> DspScreen()
                    CrateTab.SEARCH -> SearchHub()
                    CrateTab.MENU -> MenuScreen(
                        onOpenPress = { tabName = CrateTab.PRESS.name },
                        onOpenSettings = { tabName = CrateTab.SETTINGS.name }
                    )
                    CrateTab.PRESS -> MainScreen(
                        sharedUrl = sharedUrl,
                        onSharedUrlConsumed = onSharedUrlConsumed,
                        playing = player.isPlaying,
                        onOpenPlayer = { tabName = CrateTab.PLAYER.name },
                        onOpenLibrary = { tabName = CrateTab.LIBRARY.name },
                        onOpenEqualizer = { tabName = CrateTab.EQUALIZER.name },
                        onOpenSettings = { tabName = CrateTab.SETTINGS.name },
                        onPlayPressed = { count ->
                            // The songs just pressed are the newest files in Crate's own folder.
                            val fresh = LocalLibrary.tracks.value.filter { it.isCrate }
                                .sortedByDescending { it.dateAdded }.take(count).reversed()
                            if (fresh.isNotEmpty()) {
                                AudioEngine.play(fresh, 0)
                                tabName = CrateTab.PLAYER.name
                            }
                        }
                    )
                    CrateTab.SETTINGS -> SettingsScreen(onBack = { tabName = CrateTab.MENU.name }, onOpenEqualizer = { tabName = CrateTab.EQUALIZER.name })
                }
            }
        }

        if (player.current != null && tab != CrateTab.PLAYER && tab != CrateTab.PRESS) {
            MiniPlayer(player, onOpen = { tabName = CrateTab.PLAYER.name })
        }
        if (tab != CrateTab.PRESS && tab != CrateTab.SETTINGS) {
            CrateTabBar(selected = tab, onSelect = { tabName = it.name })
        }
    }
}

@Composable
private fun MiniPlayer(player: PlayerState, onOpen: () -> Unit) {
    val track = player.current ?: return
    val fraction = if (player.durationMs > 0) (player.positionMs.toFloat() / player.durationMs).coerceIn(0f, 1f) else 0f
    Column(modifier = Modifier.fillMaxWidth().background(Crate.SurfaceHigh).clickable(onClick = onOpen)) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TrackArt(track, 40.dp, corner = 7.dp, px = 96)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Crate.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist.ifBlank { "Unknown artist" }, color = Crate.Muted, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlyphButton(Glyph.PREV, 19.dp, Crate.Text, onClick = { AudioEngine.previous() }, box = 38.dp)
            GlyphButton(if (player.isPlaying) Glyph.PAUSE else Glyph.PLAY, 21.dp, Crate.Amber,
                onClick = { AudioEngine.togglePlay() }, box = 42.dp)
            GlyphButton(Glyph.NEXT, 19.dp, Crate.Text, onClick = { AudioEngine.next() }, box = 38.dp)
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(Crate.Line)) {
            Box(Modifier.fillMaxWidth(fraction).height(2.dp).background(Crate.AccentBrush))
        }
    }
}

@Composable
private fun CrateTabBar(selected: CrateTab, onSelect: (CrateTab) -> Unit) {
    val tabs = listOf(CrateTab.LIBRARY, CrateTab.EQUALIZER, CrateTab.PRESS, CrateTab.SEARCH, CrateTab.MENU)
    Row(
        modifier = Modifier.fillMaxWidth().background(Crate.Ink).navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(28.dp)).background(Crate.Surface).padding(vertical = 8.dp)
    ) {
        tabs.forEach { tab ->
            val active = tab == selected
            Column(
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable { onSelect(tab) }.padding(vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (tab == CrateTab.PRESS) {
                    // The converter is the app's home: a filled centre button.
                    Box(
                        Modifier.size(width = 52.dp, height = 30.dp).clip(RoundedCornerShape(50)).background(Crate.AccentBrush),
                        contentAlignment = Alignment.Center
                    ) { GlyphIcon(tab.glyph, Crate.Ink, Modifier.size(22.dp)) }
                } else {
                    GlyphIcon(tab.glyph, if (active) Crate.Amber else Crate.Muted, Modifier.size(25.dp))
                }
            }
        }
    }
}
