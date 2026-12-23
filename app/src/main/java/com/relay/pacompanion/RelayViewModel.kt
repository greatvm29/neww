package com.relay.pacompanion

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

@OptIn(FlowPreview::class)
class RelayViewModel(private val app: Application) : AndroidViewModel(app) {

    // ---- Discover ---------------------------------------------------------------------------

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

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    private val _recents = MutableStateFlow<List<String>>(emptyList())
    val recents: StateFlow<List<String>> = _recents.asStateFlow()

    private class CachedSearch(val songs: List<Song>, val fromLink: Boolean, val at: Long)
    private val searchCache = HashMap<String, CachedSearch>()

    // ---- Playback context (Poweramp is the player; this mirrors it) --------------------------

    private val _nowPlaying = MutableStateFlow<Song?>(null)
    val nowPlaying: StateFlow<Song?> = _nowPlaying.asStateFlow()

    /** Full metadata of the playing song (cover, lyrics). Null while loading, or for saved files. */
    private val _nowInfo = MutableStateFlow<Enricher.Info?>(null)
    val nowInfo: StateFlow<Enricher.Info?> = _nowInfo.asStateFlow()

    /** True = streamed from YouTube, false = a file saved on the phone. */
    private val _nowIsStream = MutableStateFlow(true)
    val nowIsStream: StateFlow<Boolean> = _nowIsStream.asStateFlow()

    private val _nowSource = MutableStateFlow("")
    val nowSource: StateFlow<String> = _nowSource.asStateFlow()

    /** Id of the song being loaded right now (its row shows a spinner). */
    private val _loadingId = MutableStateFlow<String?>(null)
    val loadingId: StateFlow<String?> = _loadingId.asStateFlow()

    private val _paused = MutableStateFlow(true)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    /** 0..1, for the tonearm. Poweramp reports the position; between reports it is estimated. */
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private var anchorPos = 0.0
    private var anchorAt = SystemClock.elapsedRealtime()
    private val playToken = AtomicInteger(0)

    // ---- Collection / Queue / Setup ---------------------------------------------------------

    private val _saved = MutableStateFlow<List<SavedTrack>>(emptyList())
    val saved: StateFlow<List<SavedTrack>> = _saved.asStateFlow()

    private val _lastSync = MutableStateFlow<Long?>(null)
    val lastSync: StateFlow<Long?> = _lastSync.asStateFlow()

    private val _engineNote = MutableStateFlow("")
    val engineNote: StateFlow<String> = _engineNote.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val upNext: StateFlow<List<Song>> = PickStore.items
    val downloads: StateFlow<Map<String, Downloader.Entry>> = Downloader.jobs
    val batch: StateFlow<Downloader.Batch> = Downloader.batch
    val savedIds: StateFlow<Set<String>> = SavedStore.ids
    val format: StateFlow<Downloader.Format> = Downloader.format
    val timings: StateFlow<List<String>> = Timing.recent

    // ---- Recommendations ---------------------------------------------------------------------

    val recs: StateFlow<List<Recommendations.Rec>> = Recommendations.recs
    val refreshingRecs: StateFlow<Boolean> = Recommendations.refreshing
    val tasteEnabled: StateFlow<Boolean> = TasteStore.enabled
    val taste: StateFlow<TasteStore.Summary> = TasteStore.summary

    private var playStartedAt = 0L

    private val uiPrefs = app.getSharedPreferences("relay_ui", Context.MODE_PRIVATE)

    // Poweramp broadcasts a sticky "status changed" intent while we're in the foreground.
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onPowerampStatus(intent)
    }

    init {
        // Warm up yt-dlp in the background so the first search/play isn't slow.
        viewModelScope.launch { runCatching { YtEngine.ensureReady(app) } }

        val sticky = ContextCompat.registerReceiver(
            app, statusReceiver, IntentFilter(PowerampBridge.ACTION_STATUS_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        sticky?.let { onPowerampStatus(it) }

        _recents.value = uiPrefs.getString("recents", "")?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
        _lastSync.value = uiPrefs.getLong("last_sync", 0L).takeIf { it > 0L }

        // Recommendations: show the cached list at once, refresh quietly a few seconds after launch, and
        // again 45 s after your taste changes (a pause in activity, so it never competes with playing).
        viewModelScope.launch {
            delay(4_000)
            if (!_busy.value && _loadingId.value == null) Recommendations.refresh(app)
        }
        viewModelScope.launch {
            TasteStore.version.drop(1).debounce(45_000).collect {
                if (!_busy.value && _loadingId.value == null) Recommendations.refresh(app, force = true)
            }
        }

        refreshSaved()
        // The Saved list updates whenever a save finishes.
        viewModelScope.launch { Downloader.finished.collect { refreshSaved() } }

        // Tonearm position: Poweramp's reported position + the time since
        viewModelScope.launch {
            while (true) {
                delay(500)
                val s = _nowPlaying.value
                if (s != null && s.durationSec > 0 && !_paused.value && _loadingId.value == null) {
                    val pos = anchorPos + (SystemClock.elapsedRealtime() - anchorAt) / 1000.0
                    _progress.value = (pos / s.durationSec).coerceIn(0.0, 1.0).toFloat()
                }
            }
        }
    }

    private fun onPowerampStatus(intent: Intent) {
        val nowPaused = intent.getBooleanExtra("paused", true)
        val reported = intent.getIntExtra("pos", -1)
        val s = _nowPlaying.value
        if (reported >= 0) {
            // "pos" is seconds; tolerate milliseconds
            val seconds = if (s != null && s.durationSec > 0 && reported > s.durationSec * 2) reported / 1000.0 else reported.toDouble()
            anchorPos = seconds
            anchorAt = SystemClock.elapsedRealtime()
        } else if (_paused.value && !nowPaused) {
            anchorAt = SystemClock.elapsedRealtime() // resumed
        } else if (!_paused.value && nowPaused) {
            anchorPos += (SystemClock.elapsedRealtime() - anchorAt) / 1000.0 // frozen
        }
        _paused.value = nowPaused
    }

    override fun onCleared() {
        runCatching { app.unregisterReceiver(statusReceiver) }
        super.onCleared()
    }

    fun powerampInstalled(): Boolean = PowerampBridge.isInstalled(app)

    // ---- Search -----------------------------------------------------------------------------

    fun search(override: String? = null) {
        if (override != null) query.value = override
        val q = query.value.trim()
        if (q.isEmpty() || _busy.value) return
        val isLink = q.startsWith("http", ignoreCase = true) || q.contains("youtu.be/") || q.contains("youtube.com/")
        _selection.value = emptySet()

        searchCache[q]?.takeIf { SystemClock.elapsedRealtime() - it.at < 10 * 60_000L }?.let { hit ->
            _results.value = hit.songs
            _fromLink.value = hit.fromLink
            _status.value = ""
            return
        }

        _busy.value = true
        _status.value = when {
            !YtEngine.isReady -> "Starting the search engine (first run only)..."
            isLink -> "Loading link..."
            else -> "Searching..."
        }
        if (!isLink) remember(q)
        viewModelScope.launch {
            try {
                val found = if (isLink) YtEngine.listLink(app, q) else YtEngine.search(app, q)
                found.forEach { PickStore.remember(it) }
                _results.value = found
                _fromLink.value = isLink
                _status.value = if (found.isEmpty()) "No results" else ""
                if (found.isNotEmpty()) searchCache[q] = CachedSearch(found, isLink, SystemClock.elapsedRealtime())
                enrichInBackground(found)
            } catch (e: Exception) {
                _status.value = YtErrors.friendly(YtErrors.summarize(e))
            } finally {
                _busy.value = false
            }
        }
    }

    private fun remember(q: String) {
        val list = (listOf(q) + _recents.value.filterNot { it.equals(q, ignoreCase = true) }).take(8)
        _recents.value = list
        uiPrefs.edit().putString("recents", list.joinToString("\n")).apply()
    }

    fun clearRecents() {
        _recents.value = emptyList()
        uiPrefs.edit().remove("recents").apply()
    }

    /** Upgrades the first results to accurate artist / title / album / cover, three at a time. */
    private fun enrichInBackground(found: List<Song>) {
        viewModelScope.launch {
            for (batch in found.take(15).chunked(3)) {
                val done = batch.map { s -> async(Dispatchers.IO) { Enricher.quick(s) } }.awaitAll()
                _results.update { list -> list.map { old -> done.firstOrNull { it.id == old.id } ?: old } }
                done.forEach { PickStore.remember(it) }
            }
        }
    }

    // ---- Selection (long-press a result) ----------------------------------------------------

    fun toggleSelect(id: String) = _selection.update { if (id in it) it - id else it + id }

    fun clearSelection() { _selection.value = emptySet() }

    private fun selectedSongs(): List<Song> = _results.value.filter { it.id in _selection.value }

    fun saveSelected() {
        val songs = selectedSongs()
        clearSelection()
        saveAll(songs)
    }

    fun queueSelected() {
        val songs = selectedSongs()
        clearSelection()
        songs.forEach { addToQueue(it) }
        _messages.tryEmit("Added ${songs.size} to Up Next")
    }

    // ---- Play -------------------------------------------------------------------------------

    /**
     * Play now. The OLD song is paused the instant you tap (it used to keep playing during the
     * load), then yt-dlp, metadata, cover and lyrics load at the same time, and only then is
     * Poweramp told to open the new song, so there is nothing left to wait for.
     */
    fun play(song: Song, source: String = "Streaming") {
        if (!PowerampBridge.isInstalled(app)) {
            _messages.tryEmit("Poweramp isn't installed")
            return
        }
        if (_loadingId.value == song.id) return
        judgeCurrent()
        PowerampBridge.pause(app)

        val token = playToken.incrementAndGet()
        _loadingId.value = song.id
        _nowPlaying.value = song
        _nowInfo.value = null
        _nowIsStream.value = true
        _nowSource.value = source
        _progress.value = 0f
        viewModelScope.launch {
            try {
                val ready = withContext(Dispatchers.IO) { Preparer.prepare(app, song) }
                if (token != playToken.get()) return@launch // a newer tap took over
                val shown = ready.info?.song ?: song
                PickStore.remember(shown)
                _nowPlaying.value = shown
                _nowInfo.value = ready.info
                anchorPos = 0.0
                anchorAt = SystemClock.elapsedRealtime()
                playStartedAt = anchorAt
                TasteStore.record(TasteStore.Type.PLAY, shown)
                PowerampBridge.playNow(app, shown)
            } catch (e: Exception) {
                if (token == playToken.get()) _messages.tryEmit(e.message ?: "Could not load this song")
            } finally {
                if (token == playToken.get()) _loadingId.value = null
            }
        }
    }

    fun playSaved(track: SavedTrack) {
        if (!PowerampBridge.isInstalled(app)) {
            _messages.tryEmit("Poweramp isn't installed")
            return
        }
        judgeCurrent()
        playToken.incrementAndGet()
        _loadingId.value = null
        TasteStore.recordRaw(TasteStore.Type.PLAY, track.title, track.artist)
        _nowPlaying.value = Song("file:${track.uri.lastPathSegment}", track.title, track.artist, track.durationSec)
        _nowInfo.value = null
        _nowIsStream.value = false
        _nowSource.value = "Saved file"
        _progress.value = 0f
        anchorPos = 0.0
        anchorAt = SystemClock.elapsedRealtime()
        PowerampBridge.playUri(app, track.uri)
    }

    // ---- Up Next ----------------------------------------------------------------------------

    fun enqueue(song: Song) {
        addToQueue(song)
        _messages.tryEmit("Added to Up Next")
    }

    /** [learn] = false for songs Relay itself suggested: adding those says nothing about your taste. */
    private fun addToQueue(song: Song, learn: Boolean = true) {
        PickStore.add(song)
        // get its tags, cover and lyrics ready now, so a Poweramp sync later finds them instantly
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val info = Enricher.full(song)
                PickStore.update(info.song)
                if (learn) TasteStore.record(TasteStore.Type.QUEUE, info.song)
            }
        }
        Preparer.prefetch(app, listOf(song))
    }

    fun remove(song: Song) = PickStore.remove(song.id)

    fun clearQueue() = PickStore.clear()

    // ---- Save (the original download functionality) ------------------------------------------

    fun save(song: Song) {
        if (song.id in SavedStore.ids.value) {
            _messages.tryEmit("Already saved in Music/Relay")
            return
        }
        if (Downloader.isBusy(song.id)) {
            _messages.tryEmit("Already saving this one")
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
        _messages.tryEmit(if (todo.size == 1) "Saving ${todo[0].label}..." else "Saving ${todo.size} songs...")
    }

    fun cancelSave(id: String) = Downloader.cancel(id)
    fun cancelAllSaves() = Downloader.cancelAll()
    fun retrySave(id: String) = Downloader.retry(app, id)
    fun clearFinished() = Downloader.clearFinished()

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

    // ---- Poweramp controls ------------------------------------------------------------------

    fun togglePlayPause() = PowerampBridge.command(app, PowerampBridge.CMD_TOGGLE_PLAY_PAUSE)
    fun next() {
        judgeCurrent()
        PowerampBridge.command(app, PowerampBridge.CMD_NEXT)
    }

    fun previous() {
        judgeCurrent()
        PowerampBridge.command(app, PowerampBridge.CMD_PREVIOUS)
    }

    /**
     * What happened to the song that is about to be replaced? Heard to the end = liked it;
     * dropped within the first quarter = a skip. Judged once, only for streamed songs.
     */
    private fun judgeCurrent() {
        val s = _nowPlaying.value ?: return
        if (!_nowIsStream.value || _loadingId.value != null || playStartedAt == 0L) return
        val heardMs = SystemClock.elapsedRealtime() - playStartedAt
        val p = _progress.value
        when {
            p >= 0.8f -> TasteStore.record(TasteStore.Type.FINISH, s)
            p < 0.25f && heardMs in 4_000L..600_000L -> TasteStore.record(TasteStore.Type.SKIP, s)
        }
        playStartedAt = 0L
    }

    fun syncToPoweramp() {
        if (!PowerampBridge.isInstalled(app)) {
            _messages.tryEmit("Poweramp isn't installed")
            return
        }
        PowerampBridge.rescan(app)
        val now = System.currentTimeMillis()
        _lastSync.value = now
        uiPrefs.edit().putLong("last_sync", now).apply()
        _messages.tryEmit("Asked Poweramp to rescan. Look for Relay under Folders.")
    }

    fun openPoweramp() = PowerampBridge.open(app)

    // ---- Recommendations: actions -------------------------------------------------------------

    fun refreshRecs() {
        viewModelScope.launch { Recommendations.refresh(app, force = true) }
    }

    fun playRec(rec: Recommendations.Rec) = play(rec.song, "Streaming - For you")

    fun addRec(rec: Recommendations.Rec) {
        addToQueue(rec.song) // choosing a suggestion IS a signal, so this one learns
        _messages.tryEmit("Added to Up Next")
    }

    /** "Not for me": hides it and teaches the recommender to avoid it. */
    fun dismissRec(rec: Recommendations.Rec) {
        Recommendations.dismiss(rec.song)
        _messages.tryEmit("Got it, fewer like that")
    }

    fun addRecsToQueue(count: Int = 10) {
        val picks = Recommendations.recs.value.map { it.song }.filter { s -> PickStore.items.value.none { it.id == s.id } }.take(count)
        if (picks.isEmpty()) {
            _messages.tryEmit("No new recommendations to add yet")
            return
        }
        addSuggestions(picks)
        _messages.tryEmit("Added ${picks.size} recommendations to Up Next")
    }

    /** Songs like this one: YouTube's mix for it, ranked by your taste, added to Up Next. */
    fun startRadio(song: Song) {
        _messages.tryEmit("Building a radio from ${song.title}...")
        viewModelScope.launch {
            val list = try {
                Recommendations.radio(app, song)
            } catch (e: Exception) {
                emptyList()
            }
            if (list.isEmpty()) {
                _messages.tryEmit("Couldn't find similar songs right now")
            } else {
                addSuggestions(list)
                _messages.tryEmit("Radio: ${list.size} songs added to Up Next. Sync to Poweramp to hear them in order.")
            }
        }
    }

    private fun addSuggestions(songs: List<Song>) {
        songs.forEach { PickStore.add(it) }
        viewModelScope.launch(Dispatchers.IO) {
            songs.chunked(3).forEach { batch ->
                batch.map { s -> async { runCatching { Enricher.full(s) }.getOrNull() } }.awaitAll()
                    .forEach { info -> info?.let { PickStore.update(it.song) } }
            }
        }
        Preparer.prefetch(app, songs.take(2))
    }

    fun learnFromSaved() {
        viewModelScope.launch(Dispatchers.IO) {
            val n = TasteStore.importSaved(_saved.value)
            _messages.tryEmit(if (n > 0) "Learned from $n saved songs" else "No new saved songs to learn from")
            if (n > 0) Recommendations.refresh(app, force = true)
        }
    }

    fun setTasteEnabled(on: Boolean) = TasteStore.setEnabled(on)

    fun resetTaste() {
        TasteStore.reset()
        _messages.tryEmit("Taste reset. Nothing is remembered.")
    }

    // ---- Engine -----------------------------------------------------------------------------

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
