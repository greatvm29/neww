package com.relay.pacompanion

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * yt-dlp wrapper. It only ever asks yt-dlp for metadata and a direct stream URL.
 * It never downloads a file, so nothing is written to storage.
 */
object YtEngine {
    private const val TAG = "YtEngine"
    private const val PREFS = "engine"
    private const val KEY_LAST_UPDATE = "last_update"
    private const val UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val CACHE_TTL_MS = 30L * 60 * 1000 // stream links expire

    /** A direct, temporary audio URL for one video. */
    class Resolved(
        val url: String,
        val headers: Map<String, String>,
        val size: Long,
        val mime: String,
        val at: Long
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
                    autoUpdateIfStale(app)
                }
                ready = true
            }
        }
    }

    val isReady: Boolean get() = ready

    /** YouTube changes often; keep yt-dlp fresh. Best effort, at most once a day. */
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
    // Search
    // ---------------------------------------------------------------------------------------

    suspend fun search(context: Context, query: String, limit: Int = 20): List<Song> =
        withContext(Dispatchers.IO) {
            ensureReady(context)
            val request = YoutubeDLRequest("ytsearch$limit:$query").apply {
                addOption("--flat-playlist")
                addOption("--dump-json")
                addOption("--ignore-errors")
                addOption("--no-warnings")
            }
            val out = YoutubeDL.getInstance().execute(request).out

            val songs = ArrayList<Song>()
            val seenIds = HashSet<String>()
            out.lineSequence().map { it.trim() }.filter { it.startsWith("{") }.forEach { line ->
                val e = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
                val id = e.str("id") ?: return@forEach
                val raw = e.str("title") ?: "Unknown"
                if (raw == "[Private video]" || raw == "[Deleted video]") return@forEach

                var artist = e.str("artist") ?: ""
                var title = e.str("track") ?: raw
                if (artist.isBlank()) {
                    val dash = raw.indexOf(" - ")
                    if (dash > 0 && e.str("track") == null) {
                        artist = raw.substring(0, dash).trim()
                        title = raw.substring(dash + 3).trim()
                    } else {
                        artist = (e.str("channel") ?: e.str("uploader") ?: "").removeSuffix(" - Topic")
                    }
                }
                val dur = if (e.isNull("duration")) 0 else e.optDouble("duration", 0.0).toInt()
                if (seenIds.add(id)) songs.add(Song(id, title, artist, dur))
            }
            songs
        }

    // ---------------------------------------------------------------------------------------
    // Stream URL (blocking: called from Poweramp's provider thread and from our own UI scope)
    // ---------------------------------------------------------------------------------------

    fun resolve(context: Context, videoId: String, force: Boolean = false): Resolved {
        if (!force) {
            cache[videoId]?.let { if (System.currentTimeMillis() - it.at < CACHE_TTL_MS) return it }
        }
        runBlocking { ensureReady(context) }

        val errors = ArrayList<String>()
        // YouTube serves different formats to different "clients"; try the default, then two others.
        for (client in listOf<String?>(null, "android", "android_vr")) {
            try {
                val request = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId").apply {
                    // m4a (AAC) is the safest container for Poweramp's decoder; fall back to anything.
                    addOption("-f", "bestaudio[ext=m4a]/bestaudio[protocol^=http]/best[protocol^=http]")
                    addOption("--dump-json")
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--socket-timeout", "20")
                    if (client != null) addOption("--extractor-args", "youtube:player_client=$client")
                }
                val out = YoutubeDL.getInstance().execute(request).out
                val line = out.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("{") }
                    ?: throw IOException("yt-dlp returned no data")
                val json = JSONObject(line)

                val url = json.getString("url")
                val headers = HashMap<String, String>()
                json.optJSONObject("http_headers")?.let { h ->
                    h.keys().forEach { k -> headers[k] = h.getString(k) }
                }
                var size = json.optLong("filesize", 0L)
                if (size <= 0L) size = probeSize(url, headers)
                val mime = when (json.optString("ext")) {
                    "m4a", "mp4" -> "audio/mp4"
                    "webm" -> "audio/webm"
                    "opus" -> "audio/ogg"
                    else -> "audio/*"
                }
                return Resolved(url, headers, size, mime, System.currentTimeMillis())
                    .also { cache[videoId] = it }
            } catch (e: Exception) {
                val raw = YtErrors.summarize(e)
                errors.add(raw)
                if (!YtErrors.retryable(raw)) break
            }
        }
        val best = errors.firstOrNull { !YtErrors.retryable(it) } ?: errors.firstOrNull() ?: ""
        throw IOException(YtErrors.friendly(best))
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
            val range = conn.getHeaderField("Content-Range") // e.g. "bytes 0-0/3456789"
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

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }
}
