package com.relay.pacompanion

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Four screens: Discover, Collection, Queue, Setup, with a playback bar that stays above them
 * (it controls Poweramp and shows whether the song is streaming or a saved file).
 */
@Composable
fun RelayRoot(vm: RelayViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showNow by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val jobs by vm.downloads.collectAsStateWithLifecycle()
    val activeSaves = jobs.values.count { it.state == Downloader.State.QUEUED || it.state == Downloader.State.WORKING }
    val askNotifications = rememberNotificationAsk()

    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    CompositionLocalProvider(LocalAskNotifications provides askNotifications) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snack) },
                bottomBar = {
                    Column {
                        PlaybackBar(vm, onOpen = { showNow = true })
                        NavigationBar(containerColor = Crate.Surface) {
                            NavigationBarItem(
                                selected = tab == 0, onClick = { tab = 0 },
                                icon = { Icon(Icons.Default.Search, contentDescription = null) },
                                label = { Text("Discover") }
                            )
                            NavigationBarItem(
                                selected = tab == 1, onClick = { tab = 1; vm.refreshSaved() },
                                icon = { Icon(Icons.Default.Favorite, contentDescription = null) },
                                label = { Text("Collection") }
                            )
                            NavigationBarItem(
                                selected = tab == 2, onClick = { tab = 2 },
                                icon = {
                                    BadgedBox(badge = { if (activeSaves > 0) Badge { Text("$activeSaves") } }) {
                                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null)
                                    }
                                },
                                label = { Text("Queue") }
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
                        0 -> DiscoverScreen(vm)
                        1 -> CollectionScreen(vm)
                        2 -> QueueScreen(vm)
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
}
