package com.relay.pacompanion

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RelayViewModel(private val app: Application) : AndroidViewModel(app) {

    val query = MutableStateFlow("")

    private val _results = MutableStateFlow<List<Song>>(emptyList())
    val results: StateFlow<List<Song>> = _results.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _nowPlaying = MutableStateFlow<Song?>(null)
    val nowPlaying: StateFlow<Song?> = _nowPlaying.asStateFlow()

    private val _paused = MutableStateFlow(true)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _engineNote = MutableStateFlow("")
    val engineNote: StateFlow<String> = _engineNote.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val upNext: StateFlow<List<Song>> = PickStore.items

    // Poweramp broadcasts a sticky "status changed" intent while we're in the foreground.
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            _paused.value = intent.getBooleanExtra("paused", true)
        }
    }

    init {
        // Warm up yt-dlp in the background so the first search/play isn't slow.
        viewModelScope.launch { runCatching { YtEngine.ensureReady(app) } }

        val sticky = ContextCompat.registerReceiver(
            app, statusReceiver, IntentFilter(PowerampBridge.ACTION_STATUS_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        sticky?.let { _paused.value = it.getBooleanExtra("paused", true) }
    }

    override fun onCleared() {
        runCatching { app.unregisterReceiver(statusReceiver) }
        super.onCleared()
    }

    fun powerampInstalled(): Boolean = PowerampBridge.isInstalled(app)

    // --- Search -----------------------------------------------------------------------------

    fun search() {
        val q = query.value.trim()
        if (q.isEmpty() || _busy.value) return
        _busy.value = true
        _status.value = "Searching..."
        viewModelScope.launch {
            try {
                val found = YtEngine.search(app, q)
                found.forEach { PickStore.remember(it) }
                _results.value = found
                _status.value = if (found.isEmpty()) "No results" else ""
            } catch (e: Exception) {
                _status.value = YtErrors.friendly(YtErrors.summarize(e))
            } finally {
                _busy.value = false
            }
        }
    }

    // --- Play / queue -----------------------------------------------------------------------

    /** Play now: resolve the stream first (so Poweramp doesn't wait), then hand it to Poweramp. */
    fun play(song: Song) {
        if (!PowerampBridge.isInstalled(app)) {
            _messages.tryEmit("Poweramp isn't installed")
            return
        }
        viewModelScope.launch {
            _messages.tryEmit("Loading ${song.label}...")
            try {
                withContext(Dispatchers.IO) { YtEngine.resolve(app, song.id) }
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: "Could not load this song")
                return@launch
            }
            _nowPlaying.value = song
            PowerampBridge.playNow(app, song)
        }
    }

    fun enqueue(song: Song) {
        PickStore.add(song)
        _messages.tryEmit("Added to Up Next")
    }

    fun remove(song: Song) = PickStore.remove(song.id)

    fun clearQueue() = PickStore.clear()

    // --- Poweramp controls ------------------------------------------------------------------

    fun togglePlayPause() = PowerampBridge.command(app, PowerampBridge.CMD_TOGGLE_PLAY_PAUSE)
    fun next() = PowerampBridge.command(app, PowerampBridge.CMD_NEXT)
    fun previous() = PowerampBridge.command(app, PowerampBridge.CMD_PREVIOUS)

    fun syncToPoweramp() {
        if (!PowerampBridge.isInstalled(app)) {
            _messages.tryEmit("Poweramp isn't installed")
            return
        }
        PowerampBridge.rescan(app)
        _messages.tryEmit("Asked Poweramp to rescan. Look for Relay under Folders.")
    }

    fun openPoweramp() = PowerampBridge.open(app)

    // --- Engine -----------------------------------------------------------------------------

    fun updateEngine() {
        _engineNote.value = "Updating yt-dlp..."
        viewModelScope.launch {
            _engineNote.value = try {
                YtEngine.updateNow(app)
            } catch (e: Exception) {
                YtErrors.friendly(YtErrors.summarize(e))
            }
        }
    }
}
