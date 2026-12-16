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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RelayViewModel(private val app: Application) : AndroidViewModel(app) {

    val query = MutableStateFlow("")

    private val _results = MutableStateFlow<List<Song>>(emptyList())
    val results: StateFlow<List<Song>> = _results.asStateFlow()

    /** True when the results came from a pasted playlist/video link (shows "Save all"). */
    private val _fromLink = MutableStateFlow(false)
    val fromLink: StateFlow<Boolean> = _fromLink.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _nowPlaying = MutableStateFlow<Song?>(null)
    val nowPlaying: StateFlow<Song?> = _nowPlaying.asStateFlow()

    /** Full metadata of the playing song (cover, lyrics). Null while it is still loading. */
    private val _nowInfo = MutableStateFlow<Enricher.Info?>(null)
    val nowInfo: StateFlow<Enricher.Info?> = _nowInfo.asStateFlow()

    private val _loadingNow = MutableStateFlow(false)
    val loadingNow: StateFlow<Boolean> = _loadingNow.asStateFlow()

    private val _paused = MutableStateFlow(true)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _engineNote = MutableStateFlow("")
    val engineNote: StateFlow<String> = _engineNote.asStateFlow()

    private val _saved = MutableStateFlow<List<SavedTrack>>(emptyList())
    val saved: StateFlow<List<SavedTrack>> = _saved.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val upNext: StateFlow<List<Song>> = PickStore.items
    val downloads: StateFlow<Map<String, Downloader.Job>> = Downloader.jobs
    val savedIds: StateFlow<Set<String>> = SavedStore.ids
    val format: StateFlow<Downloader.Format> = Downloader.format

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

        refreshSaved()
        // The Saved tab updates whenever a save finishes.
        viewModelScope.launch { Downloader.finished.collect { refreshSaved() } }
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
        val isLink = q.startsWith("http", ignoreCase = true) || q.contains("youtu.be/") || q.contains("youtube.com/")
        _busy.value = true
        _status.value = if (isLink) "Loading link..." else "Searching..."
        viewModelScope.launch {
            try {
                val found = if (isLink) YtEngine.listLink(app, q) else YtEngine.search(app, q)
                found.forEach { PickStore.remember(it) }
                _results.value = found
                _fromLink.value = isLink
                _status.value = if (found.isEmpty()) "No results" else ""
                enrichInBackground(found)
            } catch (e: Exception) {
                _status.value = YtErrors.friendly(YtErrors.summarize(e))
            } finally {
                _busy.value = false
            }
        }
    }

    /** Upgrades the first results to accurate artist / title / album / cover, three at a time. */
    private fun enrichInBackground(found: List<Song>) {
        viewModelScope.launch {
            for (batch in found.take(15).chunked(3)) {
                val done = batch.map { s -> async(Dispatchers.IO) { Enricher.quick(s) } }.awaitAll()
                _results.update { list ->
                    list.map { old -> done.firstOrNull { it.id == old.id } ?: old }
                }
                done.forEach { PickStore.remember(it) }
            }
        }
    }

    // --- Play / queue -----------------------------------------------------------------------

    /**
     * Play now. yt-dlp, metadata, cover and lyrics all load at the same time, THEN Poweramp is told
     * to open the song, so when it does there is nothing left to wait for.
     */
    fun play(song: Song) {
        if (!PowerampBridge.isInstalled(app)) {
            _messages.tryEmit("Poweramp isn't installed")
            return
        }
        _nowPlaying.value = song
        _nowInfo.value = null
        _loadingNow.value = true
        viewModelScope.launch {
            try {
                val ready = withContext(Dispatchers.IO) { Preparer.prepare(app, song) }
                val shown = ready.info?.song ?: song
                PickStore.remember(shown)
                _nowPlaying.value = shown
                _nowInfo.value = ready.info
                PowerampBridge.playNow(app, shown)
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: "Could not load this song")
            } finally {
                _loadingNow.value = false
            }
        }
    }

    fun playSaved(track: SavedTrack) {
        if (!PowerampBridge.isInstalled(app)) {
            _messages.tryEmit("Poweramp isn't installed")
            return
        }
        PowerampBridge.playUri(app, track.uri)
    }

    fun enqueue(song: Song) {
        PickStore.add(song)
        _messages.tryEmit("Added to Up Next")
        // get its tags, cover and lyrics ready now, so a Poweramp sync later finds them instantly
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val info = Enricher.full(song)
                PickStore.update(info.song)
            }
        }
        Preparer.prefetch(app, listOf(song))
    }

    fun remove(song: Song) = PickStore.remove(song.id)

    fun clearQueue() = PickStore.clear()

    // --- Save (the original download functionality) ------------------------------------------

    fun save(song: Song) {
        if (song.id in SavedStore.ids.value) {
            _messages.tryEmit("Already saved in Music/Relay")
            return
        }
        Downloader.save(app, listOf(song))
        _messages.tryEmit("Saving ${song.label}...")
    }

    fun saveAll(songs: List<Song>) {
        val todo = songs.filter { it.id !in SavedStore.ids.value && !Downloader.isBusy(it.id) }
        if (todo.isEmpty()) {
            _messages.tryEmit("Nothing new to save")
            return
        }
        Downloader.save(app, todo)
        _messages.tryEmit("Saving ${todo.size} songs...")
    }

    fun setFormat(f: Downloader.Format) = Downloader.setFormat(f)

    fun refreshSaved() {
        viewModelScope.launch(Dispatchers.IO) {
            _saved.value = runCatching { MusicLibrary.list(app) }.getOrDefault(emptyList())
        }
    }

    fun deleteSaved(track: SavedTrack) {
        viewModelScope.launch(Dispatchers.IO) {
            if (MusicLibrary.delete(app, track.uri)) {
                SavedStore.unmark(track.uri)
                _saved.value = _saved.value.filterNot { it.uri == track.uri }
            } else {
                _messages.tryEmit("Could not delete that file")
            }
        }
    }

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
