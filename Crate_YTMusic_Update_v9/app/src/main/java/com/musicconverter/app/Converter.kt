package com.musicconverter.app

import android.content.Context
import android.util.Log
import com.musicconverter.app.core.LyricsChooser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Application-wide state + orchestration. This is the Android equivalent of
 * ui.py's worker threads and converter.py's process_playlist().
 *
 * It lives outside any Activity so a conversion keeps running (inside
 * ConversionService) when the screen is off or the app is in the background.
 *
 * Speed: several songs ("lanes") are converted at the same time, and each song's cover art and
 * lyrics are fetched while its audio is still downloading.
 */
object Converter {

    private const val TAG = "Converter"
    private const val PREFS = "settings"
    private const val KEY_LANES = "lanes"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null
    /** yt-dlp processes currently running (so Stop can kill all of them). */
    private val activeProcesses = ConcurrentHashMap.newKeySet<String>()
    private var initialized = false

    /** What happened when tags/lyrics/cover were embedded into one MP3. */
    private class Embedded(val note: String, val syncedLyrics: Boolean, val plainLyrics: Boolean)

    /** A downloaded + tagged MP3 waiting to be saved. */
    private class Pressed(val file: File, val embedded: Embedded)

    private class Counters {
        val completed = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val synced = AtomicInteger(0)
        val plain = AtomicInteger(0)
        val done = AtomicInteger(0)
    }

    // Keeps online lookups under the services' rate limits when several run at once.
    private val throttleLock = Mutex()
    private var nextSlotAt = 0L

    private suspend fun throttle(minGapMs: Long) {
        throttleLock.withLock {
            val now = System.currentTimeMillis()
            val at = maxOf(now, nextSlotAt)
            nextSlotAt = at + minGapMs
            if (at > now) delay(at - now)
        }
    }

    // ---------------------------------------------------------------------
    // Startup + settings
    // ---------------------------------------------------------------------

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext

        val savedLanes = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LANES, 3)
        _state.update { s -> s.copy(lanes = savedLanes.coerceIn(1, 4)) }

        scope.launch {
            val saved = Storage.loadPlaylist(app)
            if (saved.isNotEmpty()) {
                _state.update { s ->
                    s.copy(
                        songs = saved.map { SongItem(it) },
                        progressLabel = "${saved.size} songs loaded.",
                        statusText = "Playlist ready."
                    )
                }
            }
            // Warm up yt-dlp/ffmpeg so the first extraction is quick.
            try {
                Engine.ensureReady(app)
            } catch (e: Exception) {
                Log.e(TAG, "Engine init failed", e)
            }
        }
    }

    /** How many songs are converted at the same time (1..4). */
    fun setLanes(context: Context, lanes: Int) {
        val n = lanes.coerceIn(1, 4)
        _state.update { s -> s.copy(lanes = n) }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY_LANES, n).apply()
    }

    // ---------------------------------------------------------------------
    // Playlist extraction + metadata matching   (ui.py: extract / extract_worker)
    // ---------------------------------------------------------------------

    fun extract(context: Context, rawUrl: String) {
        if (_state.value.busy) return
        val app = context.applicationContext
        val url = rawUrl.trim()

        if (url.isEmpty()) {
            showDialog("Missing URL", "Please enter a YouTube playlist URL.")
            return
        }

        _state.update { s ->
            s.copy(
                phase = Phase.EXTRACTING,
                songs = emptyList(),
                doneCount = 0,
                nowIndex = -1,
                summary = null,
                statusText = "Finding songs...",
                statusIsError = false,
                progressLabel = "Connecting to YouTube..."
            )
        }

        job = scope.launch {
            val processId = "extract"
            activeProcesses.add(processId)
            try {
                Engine.ensureReady(app)
                val songs = Engine.extractPlaylist(url, processId)
                activeProcesses.remove(processId)

                if (songs.isEmpty()) {
                    _state.update { s ->
                        s.copy(
                            phase = Phase.IDLE,
                            statusText = "No songs found.",
                            progressLabel = "Waiting for playlist...",
                            dialog = DialogInfo("Empty Playlist", "No songs could be extracted.")
                        )
                    }
                } else {
                    Storage.savePlaylist(app, songs)
                    _state.update { s ->
                        s.copy(
                            songs = songs.map { SongItem(it) },
                            phase = Phase.MATCHING,
                            doneCount = 0,
                            matchTotal = songs.size,
                            statusText = "Looking up artists, genres and cover art...",
                            statusIsError = false,
                            progressLabel = "Matching artist names and cover art..."
                        )
                    }
                    runMatching(app, songs.indices.toList(), unmarkChanged = false)
                }
            } catch (e: CancellationException) {
                finishCancelled(app)
            } catch (e: Exception) {
                Log.e(TAG, "Extraction failed", e)
                fail(e)
            } finally {
                activeProcesses.remove(processId)
            }
        }
    }

    /** Retries the online lookup for songs still marked Unverified. */
    fun matchUnverified(context: Context) {
        if (_state.value.busy) return
        val app = context.applicationContext
        val indices = _state.value.songs.mapIndexedNotNull { i, item ->
            if (item.song.verified) null else i
        }
        if (indices.isEmpty()) return

        _state.update { s ->
            s.copy(
                phase = Phase.MATCHING,
                doneCount = 0,
                matchTotal = indices.size,
                summary = null,
                statusText = "Looking up artists, genres and cover art...",
                statusIsError = false,
                progressLabel = "Matching artist names and cover art..."
            )
        }
        job = scope.launch {
            try {
                runMatching(app, indices, unmarkChanged = true)
            } catch (e: CancellationException) {
                finishCancelled(app)
            } catch (e: Exception) {
                Log.e(TAG, "Matching failed", e)
                fail(e)
            }
        }
    }

    /** Looks songs up three at a time (spaced out to respect the services' rate limits). */
    private suspend fun runMatching(app: Context, indices: List<Int>, unmarkChanged: Boolean) {
        val total = indices.size
        val matched = AtomicInteger(0)
        val finished = AtomicInteger(0)
        val changedUrls = ConcurrentHashMap.newKeySet<String>()
        val gate = Semaphore(3)

        coroutineScope {
            for (index in indices) {
                launch {
                    gate.withPermit {
                        ensureActive()
                        val current = _state.value.songs.getOrNull(index)?.song
                        if (current != null) {
                            throttle(110L)
                            _state.update { s ->
                                s.copy(nowIndex = index, progressLabel = "Matching: ${current.title}")
                            }

                            val found = try {
                                Metadata.match(current)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Match failed for ${current.title}", e)
                                null
                            }

                            if (found != null) {
                                matched.incrementAndGet()
                                val metadataChanged = found.copy(verified = current.verified) != current
                                if (metadataChanged) changedUrls.add(current.url)

                                _state.update { s ->
                                    val list = s.songs.toMutableList()
                                    if (index in list.indices) {
                                        val resetStatus = unmarkChanged && metadataChanged
                                        list[index] = list[index].copy(
                                            song = found,
                                            status = if (resetStatus) SongStatus.PENDING else list[index].status,
                                            error = if (resetStatus) null else list[index].error
                                        )
                                    }
                                    s.copy(songs = list)
                                }
                            }
                        }
                        val n = finished.incrementAndGet()
                        _state.update { s -> s.copy(doneCount = maxOf(s.doneCount, n)) }
                    }
                }
            }
        }

        Storage.savePlaylist(app, _state.value.songs.map { item -> item.song })
        if (unmarkChanged && changedUrls.isNotEmpty()) {
            Storage.unmarkProcessed(app, changedUrls)
        }

        val matchedCount = matched.get()
        _state.update { s ->
            s.copy(
                phase = Phase.IDLE,
                doneCount = 0,
                matchTotal = 0,
                progressLabel = "${s.songs.size} songs ready - $matchedCount of $total matched online.",
                statusText = if (matchedCount < total) {
                    "Songs marked Unverified: tap one to check or edit it."
                } else {
                    "Playlist ready. Tap any song to edit it."
                },
                statusIsError = false
            )
        }
    }

    private fun finishCancelled(app: Context) {
        val songs = _state.value.songs.map { item -> item.song }
        if (songs.isNotEmpty()) Storage.savePlaylist(app, songs)
        _state.update { s ->
            s.copy(
                phase = Phase.IDLE,
                doneCount = 0,
                matchTotal = 0,
                statusText = "Stopped. Songs not matched are marked Unverified.",
                progressLabel = if (s.songs.isEmpty()) "Waiting for playlist..." else "${s.songs.size} songs loaded."
            )
        }
    }

    // ---------------------------------------------------------------------
    // Editing songs (title / artist / album / genre / cover art)
    // ---------------------------------------------------------------------

    /**
     * Saves edits to one song and marks it as checked. If the metadata changed, the song goes
     * back to Pending and is forgotten from the "already converted" list, so the next run
     * converts it again.
     */
    fun updateSong(context: Context, index: Int, updated: Song) {
        if (_state.value.busy) return
        val app = context.applicationContext
        val old = _state.value.songs.getOrNull(index)?.song ?: return

        val reviewed = updated.copy(verified = true)
        val metadataChanged = old.copy(verified = true) != reviewed
        if (!metadataChanged && old.verified) return

        _state.update { s ->
            val list = s.songs.toMutableList()
            if (index in list.indices) {
                list[index] = if (metadataChanged) {
                    list[index].copy(song = reviewed, status = SongStatus.PENDING, error = null, note = null, progress = 0f)
                } else {
                    list[index].copy(song = reviewed)
                }
            }
            s.copy(songs = list)
        }
        scope.launch {
            if (metadataChanged) Storage.unmarkProcessed(app, setOf(reviewed.url))
            Storage.savePlaylist(app, _state.value.songs.map { item -> item.song })
        }
    }

    /**
     * Applies the given values to every song. Null / blank values are left alone.
     * Pass coverMode (+ coverPath for CUSTOM) to change all covers. ONLINE only applies to
     * songs that have a matched cover.
     */
    fun applyToAll(
        context: Context,
        artist: String? = null,
        album: String? = null,
        genre: String? = null,
        coverMode: CoverMode? = null,
        coverPath: String? = null
    ) {
        if (_state.value.busy) return
        val app = context.applicationContext
        val current = _state.value.songs

        val updatedSongs = current.map { item ->
            var song = item.song
            if (!artist.isNullOrBlank()) song = song.copy(artist = artist.trim(), verified = true)
            if (!album.isNullOrBlank()) song = song.copy(album = album.trim())
            if (!genre.isNullOrBlank()) song = song.copy(genre = genre.trim())
            if (coverMode != null) {
                if (coverMode == CoverMode.ONLINE) {
                    if (song.coverUrl != null) song = song.copy(coverMode = CoverMode.ONLINE, coverPath = null)
                } else {
                    song = song.copy(
                        coverMode = coverMode,
                        coverPath = if (coverMode == CoverMode.CUSTOM) coverPath else null
                    )
                }
            }
            song
        }

        val changedUrls = current.indices
            .filter { i -> current[i].song != updatedSongs[i] }
            .map { i -> current[i].song.url }
            .toSet()
        if (changedUrls.isEmpty()) return

        _state.update { s ->
            s.copy(
                songs = s.songs.mapIndexed { i, item ->
                    val newSong = updatedSongs.getOrNull(i)
                    if (newSong != null && newSong != item.song) {
                        item.copy(song = newSong, status = SongStatus.PENDING, error = null, note = null, progress = 0f)
                    } else {
                        item
                    }
                }
            )
        }
        scope.launch {
            Storage.unmarkProcessed(app, changedUrls)
            Storage.savePlaylist(app, _state.value.songs.map { item -> item.song })
        }
    }

    // ---------------------------------------------------------------------
    // Conversion   (ui.py: convert / convert_worker, converter.py: process_playlist)
    // ---------------------------------------------------------------------

    /**
     * Starts converting. Sets the CONVERTING phase synchronously so callers
     * (the foreground service) can immediately observe it.
     */
    fun convert(context: Context) {
        val current = _state.value
        if (current.busy || current.songs.isEmpty()) return
        val app = context.applicationContext
        val songs = current.songs.map { it.song }
        val lanes = current.lanes

        _state.update { s ->
            s.copy(
                phase = Phase.CONVERTING,
                songs = s.songs.map { item ->
                    item.copy(status = SongStatus.PENDING, error = null, note = null, progress = 0f)
                },
                doneCount = 0,
                nowIndex = -1,
                startedAt = System.currentTimeMillis(),
                summary = null,
                statusText = "Pressing...",
                statusIsError = false,
                progressLabel = "Starting..."
            )
        }

        job = scope.launch { runConversion(app, songs, lanes) }
    }

    private suspend fun safeCover(song: Song): ByteArray? =
        try {
            CoverArt.coverBytes(song)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Cover lookup failed for ${song.title}", e)
            null
        }

    private suspend fun safeLyricRecords(song: Song): List<LyricsChooser.Record> =
        try {
            LyricsFetcher.fetchRecords(song)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Lyrics lookup failed for ${song.title}", e)
            emptyList()
        }

    /**
     * Writes title / artist / album artist / album / genre / lyrics / cover art into the MP3.
     * Lyrics are embedded as timed (LRC) text only when the MP3's real length matches the lyrics'
     * track, otherwise as plain text. A failure here never loses the song - it is saved untagged.
     */
    private fun embedTags(
        mp3: File,
        song: Song,
        cover: ByteArray?,
        records: List<LyricsChooser.Record>
    ): Embedded {
        return try {
            val seconds = Id3Tagger.durationSeconds(mp3)
            val lyrics = LyricsFetcher.choose(song, seconds, records)
            val artist = if (song.artist.equals("Unknown", ignoreCase = true)) "" else song.artist

            Id3Tagger.write(
                mp3,
                Id3Tagger.TagData(
                    title = song.title,
                    artist = artist,
                    album = song.album,
                    genre = song.genre,
                    lyrics = lyrics?.text.orEmpty(),
                    coverJpeg = cover
                )
            )

            if (lyrics == null) {
                Embedded("No lyrics found", false, false)
            } else if (lyrics.synced) {
                Embedded("Synced lyrics", true, false)
            } else {
                Embedded("Plain lyrics", false, true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Tagging failed for ${song.title}; saving without tags", e)
            Embedded("Saved without tags", false, false)
        }
    }

    /** Downloads, tags and saves ONE song. Cover art and lyrics are fetched while it downloads. */
    private suspend fun pressOne(
        app: Context,
        index0: Int,
        song: Song,
        total: Int,
        processed: MutableSet<String>,
        counters: Counters
    ) {
        val started = System.currentTimeMillis()
        val processId = "convert-${index0 + 1}"
        activeProcesses.add(processId)

        _state.update { s -> s.copy(nowIndex = index0, progressLabel = "Pressing: ${song.title}") }
        setStatus(index0, SongStatus.CONVERTING)

        try {
            val pressed = coroutineScope {
                val coverJob = async { safeCover(song) }
                val lyricsJob = async { safeLyricRecords(song) }

                var lastReported = -10f
                val mp3 = Engine.downloadMp3(app, song, processId) { percent ->
                    if (percent - lastReported >= 1f || percent >= 100f) {
                        lastReported = percent
                        setProgress(index0, percent)
                    }
                }
                setProgress(index0, 100f)
                Pressed(mp3, embedTags(mp3, song, coverJob.await(), lyricsJob.await()))
            }

            MusicLibrary.save(app, pressed.file, song)
            LocalLibrary.refresh(app) // new MP3 appears in the player library
            Storage.markProcessed(app, song)
            processed.add(song.url)

            counters.completed.incrementAndGet()
            if (pressed.embedded.syncedLyrics) counters.synced.incrementAndGet()
            if (pressed.embedded.plainLyrics) counters.plain.incrementAndGet()

            val seconds = (System.currentTimeMillis() - started) / 1000
            setStatus(
                index0,
                SongStatus.COMPLETED,
                done = counters.done.incrementAndGet(),
                note = "${pressed.embedded.note} \u00B7 ${seconds}s"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Killing the yt-dlp process on Stop surfaces as an exception here.
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Failed: ${song.title} (${song.url})", e)
            counters.failed.incrementAndGet()
            setStatus(
                index0,
                SongStatus.FAILED,
                done = counters.done.incrementAndGet(),
                error = Engine.summarizeError(e)
            )
        } finally {
            activeProcesses.remove(processId)
        }
    }

    private suspend fun runConversion(app: Context, songs: List<Song>, lanes: Int) {
        val counters = Counters()
        var cancelled = false
        var fatal: Exception? = null
        val total = songs.size

        try {
            Engine.ensureReady(app)
            Storage.clearWorkDir(app)
            val processed: MutableSet<String> = ConcurrentHashMap.newKeySet()
            processed.addAll(Storage.loadProcessed(app))
            val gate = Semaphore(lanes.coerceIn(1, 4))

            coroutineScope {
                for ((i, song) in songs.withIndex()) {
                    launch {
                        if (song.url in processed) {
                            counters.skipped.incrementAndGet()
                            setStatus(i, SongStatus.SKIPPED, done = counters.done.incrementAndGet())
                        } else {
                            gate.withPermit {
                                pressOne(app, i, song, total, processed, counters)
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            cancelled = true
        } catch (e: Exception) {
            Log.e(TAG, "Conversion aborted", e)
            fatal = e
        }

        val error = fatal
        _state.update { s ->
            s.copy(
                phase = Phase.IDLE,
                songs = s.songs.map { item ->
                    if (item.status == SongStatus.CONVERTING) {
                        item.copy(status = SongStatus.PENDING, progress = 0f)
                    } else {
                        item
                    }
                },
                doneCount = if (!cancelled && error == null) total else s.doneCount,
                progressLabel = if (error != null) {
                    "Could not start."
                } else if (cancelled) {
                    "Stopped."
                } else {
                    "All pressed!"
                },
                statusText = if (error != null) {
                    "An error occurred."
                } else if (cancelled) {
                    "Stopped. Press again to resume - finished songs are skipped."
                } else {
                    "All tasks completed."
                },
                statusIsError = error != null,
                summary = if (error == null) {
                    Summary(
                        total,
                        counters.completed.get(),
                        counters.failed.get(),
                        counters.skipped.get(),
                        cancelled,
                        counters.synced.get(),
                        counters.plain.get()
                    )
                } else {
                    null
                },
                dialog = if (error != null) DialogInfo("Error", error.message ?: error.toString()) else s.dialog
            )
        }
    }

    fun cancel() {
        job?.cancel()
        activeProcesses.toList().forEach { id -> Engine.cancelProcess(id) }
    }

    // ---------------------------------------------------------------------
    // Misc actions
    // ---------------------------------------------------------------------

    fun updateEngine(context: Context) {
        if (_state.value.busy) return
        val app = context.applicationContext
        _state.update { s ->
            s.copy(phase = Phase.UPDATING, statusText = "Updating yt-dlp...", statusIsError = false)
        }
        job = scope.launch {
            try {
                val result = Engine.updateNow(app)
                _state.update { s ->
                    s.copy(
                        phase = Phase.IDLE,
                        statusText = "Ready",
                        dialog = DialogInfo("Update yt-dlp", result)
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Update failed", e)
                fail(e)
            }
        }
    }

    /** ui.py: clear() - clears the screen and the saved playlist, keeps conversion history. */
    fun clear(context: Context) {
        if (_state.value.busy) return
        val app = context.applicationContext
        _state.update { s ->
            s.copy(
                songs = emptyList(),
                doneCount = 0,
                nowIndex = -1,
                summary = null,
                progressLabel = "Waiting for playlist...",
                statusText = "Ready",
                statusIsError = false
            )
        }
        scope.launch {
            Storage.clearPlaylist(app)
            Storage.clearCovers(app)
        }
    }

    /** reset.py: forget the saved playlist and which songs were already converted. */
    fun resetHistory(context: Context) {
        if (_state.value.busy) return
        val app = context.applicationContext
        Storage.clearPlaylist(app)
        Storage.clearProcessed(app)
        Storage.clearCovers(app)
        _state.update { s ->
            s.copy(
                songs = emptyList(),
                doneCount = 0,
                nowIndex = -1,
                summary = null,
                progressLabel = "Waiting for playlist...",
                statusText = "Ready",
                statusIsError = false,
                dialog = DialogInfo(
                    "History cleared",
                    "The saved playlist and the list of converted songs were reset. " +
                        "MP3 files already in Music/${MusicLibrary.FOLDER_NAME} were not touched."
                )
            )
        }
    }

    fun dismissDialog() = _state.update { s -> s.copy(dialog = null) }
    fun dismissSummary() = _state.update { s -> s.copy(summary = null) }

    private fun showDialog(title: String, message: String) =
        _state.update { s -> s.copy(dialog = DialogInfo(title, message)) }

    private fun fail(e: Exception) =
        _state.update { s ->
            s.copy(
                phase = Phase.IDLE,
                doneCount = 0,
                matchTotal = 0,
                statusText = "An error occurred.",
                statusIsError = true,
                progressLabel = if (s.songs.isEmpty()) "Waiting for playlist..." else "${s.songs.size} songs loaded.",
                dialog = DialogInfo("Error", e.message ?: e.toString())
            )
        }

    private fun setProgress(index: Int, percent: Float) =
        _state.update { s ->
            val list = s.songs.toMutableList()
            if (index in list.indices) list[index] = list[index].copy(progress = percent)
            s.copy(songs = list)
        }

    private fun setStatus(
        index: Int,
        status: SongStatus,
        done: Int? = null,
        error: String? = null,
        note: String? = null
    ) =
        _state.update { s ->
            val list = s.songs.toMutableList()
            if (index in list.indices) {
                val item = list[index]
                val progress = if (status == SongStatus.CONVERTING) {
                    item.progress
                } else if (status == SongStatus.COMPLETED) {
                    100f
                } else {
                    0f
                }
                list[index] = item.copy(status = status, error = error, note = note, progress = progress)
            }
            s.copy(songs = list, doneCount = if (done != null) maxOf(s.doneCount, done) else s.doneCount)
        }
}
