package com.relay.pacompanion

import android.content.Context
import android.net.Uri
import android.util.Log
import com.relay.pacompanion.core.TextMatch
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * yt-dlp wrapper.
 *  - search / playlist listing (metadata only)
 *  - resolve(): a temporary direct audio URL, used for streaming. No file is written.
 *  - downloadMp3(): the original Crate download, used only by the Save button.
 *
 * Speed notes: the "android_vr" client is tried first because it hands out direct URLs without
 * the JavaScript signature solving the default client needs (slow, and impossible on a phone);
 * the file size and link expiry are read from the URL itself, which saves a round trip;
 * several songs can be resolved in ONE yt-dlp start (resolveBatch), because starting Python
 * is a large part of the wait.
 */
object YtEngine {
    private const val TAG = "YtEngine"
    private const val PREFS = "engine"
    private const val KEY_LAST_UPDATE = "last_update"
    private const val UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val FORMAT = "bestaudio[ext=m4a]/bestaudio[protocol^=http]/best[protocol^=http]"
    private val CLIENTS = listOf<String?>("android_vr", "android", null)

    /** A direct, temporary audio URL for one video. */
    class Resolved(
        val url: String,
        val headers: Map<String, String>,
        val size: Long,
        val mime: String,
        val durationSec: Int,
        val expiresAt: Long
    )

    private val mutex = Mutex()
    @Volatile private var ready = false
    private val cache = ConcurrentHashMap<String, Resolved>()

    /** First run unpacks Python + yt-dlp (a few seconds). Later runs return immediately. */
    suspend fun ensureReady(context: Context) {
        if (ready) return
        mutex.withLock {
            if (!ready) {
                val app = context.applicationContext ?: context
                withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().init(app)
                    FFmpeg.getInstance().init(app)
                    autoUpdateIfStale(app)
                }
                ready = true
            }
        }
    }

    val isReady: Boolean get() = ready

    private fun autoUpdateIfStale(app: Context) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(KEY_LAST_UPDATE, 0L)
        if (System.currentTimeMillis() - last < UPDATE_INTERVAL_MS) return
        try {
            YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
            prefs.edit().putLong(KEY_LAST_UPDATE, System.currentTimeMillis()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "yt-dlp auto-update failed (continuing with the bundled version)", e)
        }
    }

    suspend fun updateNow(context: Context): String {
        ensureReady(context)
        val app = context.applicationContext ?: context
        return withContext(Dispatchers.IO) {
            val status = YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_LAST_UPDATE, System.currentTimeMillis()).apply()
            "yt-dlp update result: $status"
        }
    }

    // ---------------------------------------------------------------------------------------
    // Search and playlists (metadata only)
    // ---------------------------------------------------------------------------------------

    suspend fun search(context: Context, query: String, limit: Int = 20): List<Song> =
        listEntries(context, "ytsearch$limit:$query")

    /** A pasted YouTube link: a playlist, or a single video. */
    suspend fun listLink(context: Context, url: String): List<Song> = listEntries(context, url)

    private suspend fun listEntries(context: Context, target: String): List<Song> =
        withContext(Dispatchers.IO) {
            ensureReady(context)
            val request = YoutubeDLRequest(target).apply {
                addOption("--flat-playlist")
                addOption("--dump-json")
                addOption("--ignore-errors")
                addOption("--no-warnings")
            }
            parseEntries(YoutubeDL.getInstance().execute(request).out)
        }

    private fun parseEntries(out: String): List<Song> {
        val songs = ArrayList<Song>()
        val seen = HashSet<String>()
        out.lineSequence().map { it.trim() }.filter { it.startsWith("{") }.forEach { line ->
            val song = runCatching { entryToSong(JSONObject(line)) }.getOrNull() ?: return@forEach
            if (seen.add(song.id)) songs.add(song)
        }
        return songs
    }

    private fun entryToSong(e: JSONObject): Song? {
        val id = e.str("id") ?: return null
        val raw = e.str("title") ?: "Unknown"
        if (raw == "[Private video]" || raw == "[Deleted video]") return null
        val dur = if (e.isNull("duration")) 0 else e.optDouble("duration", 0.0).toInt()
        val artistField = e.str("artist")
        return if (artistField != null) {
            // YouTube supplied real music metadata for an official track
            Song(id, e.str("track") ?: TextMatch.cleanTitle(raw), artistField, dur, verified = true)
        } else {
            val g = TextMatch.guessArtistTitle(raw, e.str("channel") ?: e.str("uploader"))
            Song(id, g[1], if (g[0].isBlank()) "Unknown" else g[0], dur)
        }
    }

    /**
     * Lists several playlists / searches with ONE yt-dlp start. Each result carries the id of the
     * playlist it came from ("RD<videoId>" for a YouTube mix, the query text for a search).
     * Used by the recommender, which needs a few mixes and searches at once.
     */
    suspend fun listBatch(context: Context, targets: List<String>, perTarget: Int): List<Pair<String, Song>> =
        withContext(Dispatchers.IO) {
            if (targets.isEmpty()) return@withContext emptyList()
            ensureReady(context)
            val request = YoutubeDLRequest(targets).apply {
                addOption("--flat-playlist")
                addOption("--dump-json")
                addOption("--ignore-errors")
                addOption("--no-warnings")
                addOption("--playlist-end", perTarget.toString())
                addOption("--socket-timeout", "15")
            }
            val out = YoutubeDL.getInstance().execute(request).out
            val result = ArrayList<Pair<String, Song>>()
            out.lineSequence().map { it.trim() }.filter { it.startsWith("{") }.forEach { line ->
                runCatching {
                    val json = JSONObject(line)
                    val song = entryToSong(json) ?: return@runCatching
                    result.add((json.str("playlist_id") ?: "") to song)
                }
            }
            result
        }

    // ---------------------------------------------------------------------------------------
    // Streaming: resolve a temporary audio URL (blocking)
    // ---------------------------------------------------------------------------------------

    /** Anonymous clients first; the default client with your cookies only as a last resort. */
    private fun attempts(context: Context): List<Pair<String?, Boolean>> =
        CLIENTS.map { it to false } +
            if (CookieStore.has(context)) listOf<Pair<String?, Boolean>>(null to true) else emptyList()

    fun cached(videoId: String): Resolved? =
        cache[videoId]?.takeIf { it.expiresAt > System.currentTimeMillis() }

    private fun baseRequest(target: List<String>, client: String?): YoutubeDLRequest =
        YoutubeDLRequest(target).apply {
            addOption("-f", FORMAT)
            addOption("--dump-json")
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--socket-timeout", "15")
            if (client != null) addOption("--extractor-args", "youtube:player_client=$client")
        }

    fun resolve(context: Context, videoId: String, force: Boolean = false): Resolved {
        if (!force) cached(videoId)?.let { return it }
        runBlocking { ensureReady(context) }

        val errors = ArrayList<String>()
        for ((client, signedIn) in attempts(context)) {
            try {
                val request = baseRequest(listOf("https://www.youtube.com/watch?v=$videoId"), client)
                if (signedIn) request.addOption("--cookies", CookieStore.file(context).absolutePath)
                val out = YoutubeDL.getInstance().execute(request).out
                val line = out.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("{") }
                    ?: throw IOException("yt-dlp returned no data")
                return toResolved(JSONObject(line)).also { cache[videoId] = it }
            } catch (e: Exception) {
                val raw = YtErrors.summarize(e)
                errors.add(raw)
                if (!YtErrors.retryable(raw)) break
            }
        }
        val best = errors.firstOrNull { !YtErrors.retryable(it) } ?: errors.firstOrNull() ?: ""
        throw IOException(YtErrors.friendly(best))
    }

    /**
     * Resolves several songs with ONE yt-dlp start and fills the cache. Best effort: whatever
     * fails is simply resolved later, on demand. Used to get the next Up Next songs ready.
     */
    fun resolveBatch(context: Context, ids: List<String>) {
        val todo = ids.filter { cached(it) == null }
        if (todo.isEmpty()) return
        runBlocking { ensureReady(context) }
        try {
            val request = baseRequest(todo.map { "https://www.youtube.com/watch?v=$it" }, CLIENTS.first())
            request.addOption("--ignore-errors")
            val out = YoutubeDL.getInstance().execute(request).out
            out.lineSequence().map { it.trim() }.filter { it.startsWith("{") }.forEach { line ->
                runCatching {
                    val json = JSONObject(line)
                    cache[json.getString("id")] = toResolved(json)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Batch resolve failed (songs will be resolved one by one)", e)
        }
    }

    private fun toResolved(json: JSONObject): Resolved {
        val url = json.getString("url")
        val headers = HashMap<String, String>()
        json.optJSONObject("http_headers")?.let { h -> h.keys().forEach { k -> headers[k] = h.getString(k) } }

        val uri = Uri.parse(url)
        // YouTube puts the exact size ("clen") and the expiry (unix seconds) in the link itself
        var size = uri.getQueryParameter("clen")?.toLongOrNull() ?: json.optLong("filesize", 0L)
        if (size <= 0L) size = probeSize(url, headers)
        val expires = uri.getQueryParameter("expire")?.toLongOrNull()
            ?.let { it * 1000L - 5 * 60_000L } // 5 minutes of safety
            ?: (System.currentTimeMillis() + 30 * 60_000L)

        val mime = when (json.optString("ext")) {
            "m4a", "mp4" -> "audio/mp4"
            "webm" -> "audio/webm"
            "opus" -> "audio/ogg"
            else -> "audio/*"
        }
        val dur = if (json.isNull("duration")) 0 else json.optDouble("duration", 0.0).toInt()
        return Resolved(url, headers, size, mime, dur, expires)
    }

    /** Asks the server for byte 0 only, which reveals the total size in Content-Range. */
    private fun probeSize(url: String, headers: Map<String, String>): Long {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Range", "bytes=0-0")
            val code = conn.responseCode
            val range = conn.getHeaderField("Content-Range")
            if (code == 206 && range != null) {
                val total = range.substringAfterLast('/').toLongOrNull()
                if (total != null && total > 0) return total
            }
            val len = conn.contentLengthLong
            if (code == 200 && len > 0) return len
            throw IOException("Could not work out the file size (HTTP $code)")
        } finally {
            conn.disconnect()
        }
    }

    // ---------------------------------------------------------------------------------------
    // Save: the original Crate download (audio -> 192 kbps MP3), into a scratch folder
    // ---------------------------------------------------------------------------------------

    suspend fun downloadMp3(
        context: Context,
        song: Song,
        processId: String,
        onProgress: (Float) -> Unit,
        onPhase: (String) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        ensureReady(context)
        val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
        val output = File(dir, "${song.id}.mp3")

        val errors = ArrayList<String>()
        for ((client, signedIn) in attempts(context)) {
            ensureActive()
            if (output.exists()) output.delete()

            val request = YoutubeDLRequest(song.url).apply {
                addOption("-f", "bestaudio/best")
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", "192K")
                addOption("--no-playlist")
                addOption("--socket-timeout", "20")
                addOption("--retries", "3")
                // YouTube throttles long single downloads; asking in 10 MB pieces avoids that
                addOption("--http-chunk-size", "10M")
                addOption("--no-part")
                addOption("-o", File(dir, "${song.id}.%(ext)s").absolutePath)
                if (client != null) addOption("--extractor-args", "youtube:player_client=$client")
                if (signedIn) addOption("--cookies", CookieStore.file(context).absolutePath)
            }
            try {
                onPhase("Downloading")
                YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
                    if (line.contains("[ExtractAudio]") || line.contains("[ffmpeg]")) onPhase("Converting")
                    else onProgress(progress.coerceIn(0f, 100f))
                }
                if (output.isFile) return@withContext output
                errors.add("MP3 not created")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                Log.w(TAG, "Download attempt failed for ${song.url}", e)
                val raw = YtErrors.summarize(e)
                errors.add(raw)
                if (!YtErrors.retryable(raw)) break
            }
        }
        val best = errors.firstOrNull { !YtErrors.retryable(it) } ?: errors.firstOrNull() ?: ""
        throw IllegalStateException(YtErrors.friendly(best))
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }
}
