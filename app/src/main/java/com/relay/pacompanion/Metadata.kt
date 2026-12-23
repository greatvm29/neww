package com.relay.pacompanion

import android.util.Log
import com.relay.pacompanion.core.TextMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Finds the accurate artist / title / album / genre / cover art for a song by looking it up on
 * Deezer (then iTunes). A result is only accepted when title AND artist agree
 * (scoring lives in core/TextMatch.java).
 */
object Metadata {
    private const val TAG = "Metadata"

    @Volatile private var itunesBlocked = false
    private val albumGenres = HashMap<Long, String>()

    private data class Candidate(
        val title: String, val artist: String, val album: String, val durationSec: Int,
        val coverUrl: String?, val albumId: Long, val genre: String
    )

    private class Scored(val candidate: Candidate, val score: Double)

    /** Returns the song upgraded with accurate metadata, or null if there is no confident match. */
    suspend fun match(song: Song): Song? = withContext(Dispatchers.IO) {
        val title = TextMatch.withoutFeat(song.title)
        val artist = if (song.artist.equals("Unknown", ignoreCase = true)) "" else TextMatch.withoutFeat(song.artist)

        val queries = ArrayList<String>()
        if (artist.isNotEmpty()) queries.add("$artist $title")
        queries.add(title)

        var best: Scored? = null
        for (query in queries.distinct()) {
            best = pickBest(song, searchDeezer(query))
            if (best != null) break
        }
        if (best == null) best = pickBest(song, searchItunes(queries[0]))

        val chosen = best
        if (chosen == null) null else applyMatch(song, withGenre(chosen.candidate))
    }

    private fun pickBest(song: Song, candidates: List<Candidate>): Scored? {
        var best: Scored? = null
        for (c in candidates) {
            val s = TextMatch.evaluate(song.title, song.artist, song.durationSec, c.title, c.artist, c.durationSec)
            if (!s.accepted) continue
            val current = best
            if (current == null || s.score > current.score) best = Scored(c, s.score)
        }
        return best
    }

    private fun applyMatch(song: Song, c: Candidate): Song = song.copy(
        title = c.title,
        artist = c.artist,
        album = c.album,
        genre = if (c.genre.isNotBlank()) c.genre else song.genre,
        coverUrl = c.coverUrl ?: song.coverUrl,
        verified = true
    )

    private fun withGenre(c: Candidate): Candidate {
        if (c.genre.isNotBlank() || c.albumId <= 0L) return c
        return c.copy(genre = albumGenre(c.albumId))
    }

    /** Deezer search results carry no genre; it comes from the album record (cached per album). */
    private fun albumGenre(albumId: Long): String {
        synchronized(albumGenres) { albumGenres[albumId]?.let { return it } }
        val body = Http.text("https://api.deezer.com/album/$albumId") ?: return ""
        val genre = try {
            val root = JSONObject(body)
            if (root.has("error")) "" else {
                val first = root.optJSONObject("genres")?.optJSONArray("data")?.optJSONObject(0)
                cleanGenre(first?.optString("name").orEmpty())
            }
        } catch (e: Exception) {
            ""
        }
        synchronized(albumGenres) { albumGenres[albumId] = genre }
        return genre
    }

    /** Poweramp splits genres at ";" and "//", so keep one plain value. */
    private fun cleanGenre(raw: String): String = raw.replace(";", ",").replace("//", "/").trim()

    private fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")

    private fun searchDeezer(query: String, attempt: Int = 0): List<Candidate> {
        return try {
            val body = Http.text("https://api.deezer.com/search?limit=8&q=${enc(query)}") ?: return emptyList()
            val root = JSONObject(body)
            if (root.has("error")) {
                // Deezer allows ~10 requests a second; wait a moment and try once more.
                if (attempt == 0) {
                    Thread.sleep(1200)
                    return searchDeezer(query, 1)
                }
                return emptyList()
            }
            val data = root.optJSONArray("data") ?: return emptyList()
            val out = ArrayList<Candidate>()
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                val artist = item.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                val album = item.optJSONObject("album")
                val albumTitle = album?.optString("title")?.trim().orEmpty()
                val albumId = album?.optLong("id", 0L) ?: 0L
                val cover = album?.optString("cover_xl")?.takeIf { it.startsWith("http") }
                    ?: album?.optString("cover_big")?.takeIf { it.startsWith("http") }
                if (title.isEmpty() || artist.isEmpty()) continue
                out.add(Candidate(title, artist, albumTitle, item.optInt("duration", 0), cover, albumId, ""))
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "Deezer lookup failed", e)
            emptyList()
        }
    }

    private fun searchItunes(query: String): List<Candidate> {
        if (itunesBlocked) return emptyList()
        return try {
            val result = Http.get(
                "https://itunes.apple.com/search?media=music&entity=song&limit=8&term=${enc(query)}"
            ) ?: return emptyList()
            if (result.code == 403 || result.code == 429) {
                itunesBlocked = true // rate limited: stop asking for the rest of this session
                return emptyList()
            }
            if (result.code != 200) return emptyList()

            val results = JSONObject(result.body.toString(Charsets.UTF_8)).optJSONArray("results") ?: return emptyList()
            val out = ArrayList<Candidate>()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val title = item.optString("trackName").trim()
                val artist = item.optString("artistName").trim()
                if (title.isEmpty() || artist.isEmpty()) continue
                val cover = item.optString("artworkUrl100").takeIf { it.startsWith("http") }
                    ?.replace("100x100bb", "600x600bb")
                val seconds = (item.optLong("trackTimeMillis", 0L) / 1000L).toInt()
                out.add(
                    Candidate(
                        title, artist, item.optString("collectionName").trim(), seconds, cover, 0L,
                        cleanGenre(item.optString("primaryGenreName"))
                    )
                )
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "iTunes lookup failed", e)
            emptyList()
        }
    }
}
