package com.musicconverter.app

import android.content.Context
import android.net.Uri
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** Turns a "ytm:VIDEOID" queue item into a real audio stream URL with yt-dlp, just before it plays. */
object YtStream {
    const val SCHEME = "ytm"

    class Stream(val url: Uri, val headers: Map<String, String>, val at: Long)

    private val cache = ConcurrentHashMap<String, Stream>()
    private const val TTL_MS = 60L * 60 * 1000 // stream links expire

    fun track(song: Song) = Track(
        // Negative ids can never clash with MediaStore ids.
        id = -(song.videoId.hashCode().toLong() and 0xffffffffL) - 1,
        uri = Uri.parse("$SCHEME:${song.videoId}"),
        title = song.title,
        artist = song.artist,
        album = "",
        durationMs = song.durationSec * 1000L,
        relativePath = "",
        dateAdded = 0L
    )

    fun forget(videoId: String) { cache.remove(videoId) }

    /** Blocking: only call from ExoPlayer's loader thread. */
    @Synchronized
    fun resolve(context: Context, videoId: String): Stream {
        cache[videoId]?.let { if (System.currentTimeMillis() - it.at < TTL_MS) return it }
        var failure: Exception? = null
        for (client in listOf(null, "android", "android_vr")) {
            try {
                runBlocking { Engine.ensureReady(context) }
                val request = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId").apply {
                    addOption("-f", "bestaudio[protocol^=http]/best[protocol^=http]")
                    addOption("--dump-json")
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--socket-timeout", "20")
                    if (client != null) addOption("--extractor-args", "youtube:player_client=$client")
                }
                val json = JSONObject(YoutubeDL.getInstance().execute(request).out.trim())
                val headers = HashMap<String, String>()
                json.optJSONObject("http_headers")?.let { h ->
                    h.keys().forEach { headers[it] = h.getString(it) }
                }
                return Stream(Uri.parse(json.getString("url")), headers, System.currentTimeMillis())
                    .also { cache[videoId] = it }
            } catch (e: Exception) {
                failure = e
            }
        }
        throw IOException("yt-dlp could not get a stream", failure)
    }
}
