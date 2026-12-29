package com.relay.pacompanion

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import com.relay.pacompanion.core.Id3Writer
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * The Save button: Crate's original download, restored, and made much faster.
 *
 *  MP3 (default, same as Crate): yt-dlp downloads + converts to 192 kbps MP3, then ID3v2.3 tags
 *      (title, artist, album artist, album, genre, cover, lyrics - timed when they fit) are written.
 *  M4A: copies the original stream with FOUR parallel range requests (no re-encoding, no quality
 *      loss) with the same tags injected into its header.
 *
 * Speed: the artist/cover/lyrics lookups run WHILE the audio downloads (they used to run first),
 * three songs are saved at once, and every stage is timed (see [Timing]).
 * Files land in Music/Relay, where Poweramp picks them up.
 */
object Downloader {
    enum class Format { MP3, M4A }
    enum class State { QUEUED, WORKING, DONE, FAILED, CANCELLED }

    data class Entry(
        val song: Song,
        val state: State,
        val progress: Float = 0f,   // 0..100
        val phase: String = "",
        val note: String? = null,
        val error: String? = null
    )

    /** Counts for the current run of saves ("3 of 10"); resets when everything has finished. */
    data class Batch(val total: Int = 0, val finished: Int = 0, val failed: Int = 0)

    private const val TAG = "Downloader"
    private const val PREFS = "downloader"
    private const val KEY_FORMAT = "format"
    private const val CHUNK = 2L * 1024 * 1024
    private const val PARALLEL = 4

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3) // three songs at a time
    private val running = ConcurrentHashMap<String, Job>()
    private var prefs: SharedPreferences? = null

    private val _jobs = MutableStateFlow<Map<String, Entry>>(emptyMap())
    val jobs: StateFlow<Map<String, Entry>> = _jobs.asStateFlow()

    private val _batch = MutableStateFlow(Batch())
    val batch: StateFlow<Batch> = _batch.asStateFlow()

    private val _format = MutableStateFlow(Format.MP3)
    val format: StateFlow<Format> = _format.asStateFlow()

    /** Goes up by one every time a song finishes saving (the Saved list refreshes on it). */
    private val _finished = MutableStateFlow(0)
    val finished: StateFlow<Int> = _finished.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _format.value = runCatching { Format.valueOf(p.getString(KEY_FORMAT, "MP3") ?: "MP3") }.getOrDefault(Format.MP3)
    }

    fun setFormat(f: Format) {
        _format.value = f
        prefs?.edit()?.putString(KEY_FORMAT, f.name)?.apply()
    }

    fun isBusy(id: String): Boolean = _jobs.value[id]?.state.let { it == State.QUEUED || it == State.WORKING }

    val active: Boolean get() = _jobs.value.values.any { it.state == State.QUEUED || it.state == State.WORKING }

    // ---- public actions ---------------------------------------------------------------------

    fun save(context: Context, songs: List<Song>) {
        val app = context.applicationContext ?: context
        val fresh = songs.filter { !isBusy(it.id) && it.id !in SavedStore.ids.value }
        if (fresh.isEmpty()) return
        if (!active) _batch.value = Batch()
        _batch.update { it.copy(total = it.total + fresh.size) }
        fresh.forEach { put(Entry(it, State.QUEUED, phase = "Waiting")) }
        DownloadService.start(app) // after the jobs exist, so the service sees them
        fresh.forEach { launchOne(app, it) }
    }

    fun retry(context: Context, id: String) {
        val entry = _jobs.value[id] ?: return
        if (entry.state == State.FAILED || entry.state == State.CANCELLED) save(context, listOf(entry.song))
    }

    fun cancel(id: String) {
        running[id]?.cancel()
        runCatching { YoutubeDL.getInstance().destroyProcessById("save-$id") }
    }

    fun cancelAll() {
        _jobs.value.filterValues { it.state == State.QUEUED || it.state == State.WORKING }.keys.forEach { cancel(it) }
    }

    fun clearFinished() {
        _jobs.update { m -> m.filterValues { it.state == State.QUEUED || it.state == State.WORKING } }
    }

    // ---- internals --------------------------------------------------------------------------

    private fun launchOne(app: Context, song: Song) {
        running[song.id] = scope.launch {
            try {
                gate.withPermit { press(app, song) }
            } catch (e: CancellationException) {
                put(Entry(song, State.CANCELLED, phase = "Cancelled"))
                bump(failed = false)
                throw e
            } finally {
                running.remove(song.id)
            }
        }
    }

    private fun put(entry: Entry) = _jobs.update { it + (entry.song.id to entry) }

    private fun progress(id: String, percent: Float, phase: String? = null) = _jobs.update { map ->
        val e = map[id] ?: return@update map
        map + (id to e.copy(progress = percent, phase = phase ?: e.phase))
    }

    private fun phase(id: String, phase: String) = _jobs.update { map ->
        val e = map[id] ?: return@update map
        map + (id to e.copy(phase = phase))
    }

    private fun bump(failed: Boolean) = _batch.update {
        it.copy(finished = it.finished + 1, failed = it.failed + if (failed) 1 else 0)
    }

    private suspend fun press(app: Context, song0: Song) {
        put(Entry(song0, State.WORKING, phase = "Starting"))
        val timing = Timing.start(song0.label)
        try {
            val format = _format.value
            val result = coroutineScope {
                // artist / cover / lyrics are looked up WHILE the audio downloads
                val lookup = async { Enricher.full(song0).also { timing.mark("lookups") } }
                if (format == Format.MP3) pressMp3(app, song0, lookup, timing) else pressM4a(app, song0, timing)
            }
            val (song, uri, lyrics) = result
            SavedStore.mark(song0.id, uri)
            TasteStore.record(TasteStore.Type.SAVE, song)

            val note = when {
                lyrics == null -> "No lyrics found"
                lyrics.synced -> "Synced lyrics"
                else -> "Plain lyrics"
            }
            put(Entry(song, State.DONE, 100f, "Done", note = note))
            bump(failed = false)
            _finished.update { it + 1 }
            timing.finish("saved")
        } catch (e: CancellationException) {
            timing.finish("cancelled")
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Save failed: ${song0.label}", e)
            put(Entry(song0, State.FAILED, phase = "Failed", error = YtErrors.friendly(e.message ?: YtErrors.summarize(e))))
            bump(failed = true)
            timing.finish("failed")
        }
    }

    private data class Saved(val song: Song, val uri: Uri, val lyrics: LyricsFetcher.Result?)

    private suspend fun pressMp3(app: Context, song0: Song, lookup: Deferred<Enricher.Info>, timing: Timing.Run): Saved {
        val mp3 = YtEngine.downloadMp3(
            app, song0, "save-${song0.id}",
            onProgress = { progress(song0.id, it, "Downloading") },
            onPhase = { phase(song0.id, it) }
        )
        timing.mark("download+convert")
        try {
            val info = lookup.await()
            phase(song0.id, "Tagging")
            val song = info.song
            val tags = Id3Writer.Tags().apply {
                title = song.title
                artist = song.artistShown
                albumArtist = song.artistShown // lets Poweramp keep an album under one artist
                album = song.album
                genre = song.genre
                lyrics = info.lyrics?.text.orEmpty()
                coverJpeg = info.coverJpeg ?: Covers.coverBytes(song, 600)
            }
            val tagged = Id3Writer.retag(mp3.readBytes(), tags)
            val uri = MusicLibrary.write(app, song, "mp3", "audio/mpeg") { it.write(tagged) }
            timing.mark("tag+write")
            return Saved(song, uri, info.lyrics)
        } finally {
            mp3.delete() // the scratch copy never stays
        }
    }

    private suspend fun pressM4a(app: Context, song0: Song, timing: Timing.Run): Saved = withContext(Dispatchers.IO) {
        phase(song0.id, "Preparing")
        val holder = arrayOf(Preparer.prepare(app, song0))
        timing.mark("prepare")
        val song = holder[0].info?.song ?: song0
        phase(song0.id, "Downloading")
        val uri = MusicLibrary.write(app, song, "m4a", "audio/mp4") { out ->
            runBlocking { copyParallel(app, song0, holder, out) { progress(song0.id, it) } }
        }
        timing.mark("download+write")
        Saved(song, uri, holder[0].info?.lyrics)
    }

    /** Fetches the stream in 2 MB pieces, four at a time, and writes them in order. */
    private suspend fun copyParallel(
        app: Context,
        song: Song,
        holder: Array<Preparer.Ready>,
        out: OutputStream,
        onProgress: (Float) -> Unit
    ) = coroutineScope {
        val total = holder[0].resolved.size
        var pos = 0L
        holder[0].plan?.let { plan ->
            out.write(plan.header) // tagged header replaces the original one
            pos = plan.originalEnd
        }
        var refreshed = false
        var failures = 0
        while (pos < total) {
            ensureActive()
            val ready = holder[0]
            val starts = ArrayList<Long>()
            var p = pos
            while (p < total && starts.size < PARALLEL) { starts.add(p); p += CHUNK }
            try {
                val parts = starts.map { s ->
                    val end = minOf(s + CHUNK - 1, total - 1)
                    async(Dispatchers.IO) { Net.range(ready.resolved, s, end) to (end - s + 1) }
                }.awaitAll()
                // write only after every piece arrived complete, so the file can never get out of order
                if (parts.any { (bytes, expected) -> bytes.size.toLong() != expected }) throw IOException("Short read")
                parts.forEach { (bytes, _) -> out.write(bytes); pos += bytes.size }
                onProgress(pos * 100f / total)
            } catch (e: Net.LinkExpired) {
                if (refreshed) throw e
                refreshed = true
                holder[0] = Preparer.prepare(app, song, force = true)
            } catch (e: IOException) {
                if (++failures > 3) throw e
                kotlinx.coroutines.delay(400)
            }
        }
    }
}
