package com.relay.pacompanion

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import com.relay.pacompanion.core.Id3Writer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException

/**
 * The Save button: Crate's original download, restored.
 *
 *  MP3 (default, same as Crate): yt-dlp downloads + converts to 192 kbps MP3, then ID3v2.3 tags
 *      (title, artist, album artist, album, genre, cover, lyrics - timed when they fit) are written.
 *  M4A: copies the original stream (no re-encoding, fastest, no quality loss) with the same
 *      tags injected into its header.
 *
 * Either way the file lands in Music/Relay, where Poweramp picks it up. Metadata, cover and lyrics
 * come from the same [Enricher] cache as streaming, so a saved song matches the streamed one.
 */
object Downloader {
    enum class Format { MP3, M4A }
    enum class State { QUEUED, WORKING, DONE, FAILED }

    data class Job(
        val song: Song,
        val state: State,
        val progress: Float = 0f,   // 0..100
        val note: String? = null,
        val error: String? = null
    )

    private const val TAG = "Downloader"
    private const val PREFS = "downloader"
    private const val KEY_FORMAT = "format"
    private const val CHUNK = 1024L * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(2) // two songs at a time
    private var prefs: SharedPreferences? = null

    private val _jobs = MutableStateFlow<Map<String, Job>>(emptyMap())
    val jobs: StateFlow<Map<String, Job>> = _jobs.asStateFlow()

    private val _format = MutableStateFlow(Format.MP3)
    val format: StateFlow<Format> = _format.asStateFlow()

    /** Goes up by one every time a song finishes saving (the Saved tab refreshes on it). */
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

    fun save(context: Context, songs: List<Song>) {
        val app = context.applicationContext ?: context
        val fresh = songs.filter { !isBusy(it.id) && it.id !in SavedStore.ids.value }
        if (fresh.isEmpty()) return
        fresh.forEach { s -> put(Job(s, State.QUEUED)) }
        DownloadService.start(app) // after the jobs exist, so the service sees them
        fresh.forEach { s -> scope.launch { gate.withPermit { press(app, s) } } }
    }

    private fun put(job: Job) = _jobs.update { it + (job.song.id to job) }

    private fun progress(id: String, percent: Float) = _jobs.update { map ->
        val j = map[id] ?: return@update map
        map + (id to j.copy(progress = percent))
    }

    private suspend fun press(app: Context, song0: Song) {
        put(Job(song0, State.WORKING))
        try {
            val info = Enricher.full(song0) // accurate artist/title/album/genre + cover + lyrics
            val song = info.song
            val uri = if (_format.value == Format.MP3) pressMp3(app, song, info) else pressM4a(app, song)
            SavedStore.mark(song0.id, uri)

            val note = when {
                info.lyrics == null -> "No lyrics found"
                info.lyrics.synced -> "Synced lyrics"
                else -> "Plain lyrics"
            }
            put(Job(song, State.DONE, 100f, note = note))
            _finished.update { it + 1 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Save failed: ${song0.label}", e)
            put(Job(song0, State.FAILED, error = YtErrors.friendly(e.message ?: YtErrors.summarize(e))))
        }
    }

    private suspend fun pressMp3(app: Context, song: Song, info: Enricher.Info): Uri {
        val mp3 = YtEngine.downloadMp3(app, song, "save-${song.id}") { progress(song.id, it) }
        try {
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
            return MusicLibrary.write(app, song, "mp3", "audio/mpeg") { it.write(tagged) }
        } finally {
            mp3.delete() // the scratch copy never stays
        }
    }

    private fun pressM4a(app: Context, song: Song): Uri {
        var ready = Preparer.prepare(app, song)
        return MusicLibrary.write(app, song, "m4a", "audio/mp4") { out ->
            var pos = 0L
            ready.plan?.let { plan ->
                out.write(plan.header) // tagged header replaces the original one
                pos = plan.originalEnd
            }
            var retried = false
            while (pos < ready.resolved.size) {
                val end = minOf(pos + CHUNK - 1, ready.resolved.size - 1)
                try {
                    val chunk = Net.range(ready.resolved, pos, end)
                    out.write(chunk)
                    pos += chunk.size
                    progress(song.id, pos * 100f / ready.resolved.size)
                } catch (e: Net.LinkExpired) {
                    if (retried) throw e
                    retried = true
                    ready = Preparer.prepare(app, song, force = true)
                } catch (e: IOException) {
                    throw e
                }
            }
        }
    }
}
