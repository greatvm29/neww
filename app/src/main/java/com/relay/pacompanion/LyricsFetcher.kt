package com.relay.pacompanion

import android.util.Log
import com.relay.pacompanion.core.LyricsChooser
import com.relay.pacompanion.core.TextMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Lyrics from LRCLIB (free, no account). Timed (LRC) lyrics are only chosen when the track's real
 * length matches the lyrics' track (+-3 s); otherwise plain text. Logic: core/LyricsChooser.java.
 */
object LyricsFetcher {
    private const val TAG = "LyricsFetcher"
    private const val BASE = "https://lrclib.net/api"

    /** [text] is LRC text if [synced], otherwise plain lyrics. */
    class Result(val text: String, val synced: Boolean)

    suspend fun fetchRecords(song: Song): List<LyricsChooser.Record> = withContext(Dispatchers.IO) {
        val title = TextMatch.withoutFeat(song.title)
        val artist = if (song.artist.equals("Unknown", ignoreCase = true)) "" else TextMatch.withoutFeat(song.artist)
        val approxSeconds = song.durationSec.toDouble()

        val records = ArrayList<LyricsChooser.Record>()
        if (title.isBlank()) return@withContext records

        if (artist.isNotEmpty() && song.durationSec > 0) {
            val url = "$BASE/get?artist_name=${enc(artist)}&track_name=${enc(title)}" +
                (if (song.album.isNotBlank()) "&album_name=${enc(song.album)}" else "") +
                "&duration=${song.durationSec}"
            val body = textOrNull(url)
            if (body != null) {
                val record = try { parseRecord(JSONObject(body)) } catch (e: Exception) { null }
                if (record != null) records.add(record)
            }
        }

        // fuzzy search, unless the exact lookup already gave us timed lyrics that fit
        val preview = LyricsChooser.pick(title, artist, approxSeconds, records)
        if (preview == null || !preview.synced) {
            val url = if (artist.isNotEmpty()) "$BASE/search?track_name=${enc(title)}&artist_name=${enc(artist)}"
            else "$BASE/search?q=${enc(title)}"
            val body = textOrNull(url)
            if (body != null) {
                try {
                    val array = JSONArray(body)
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        parseRecord(obj)?.let { records.add(it) }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Could not read LRCLIB search result", e)
                }
            }
        }
        records
    }

    fun choose(song: Song, audioSeconds: Double, records: List<LyricsChooser.Record>): Result? {
        val title = TextMatch.withoutFeat(song.title)
        val artist = if (song.artist.equals("Unknown", ignoreCase = true)) "" else TextMatch.withoutFeat(song.artist)
        val choice = LyricsChooser.pick(title, artist, audioSeconds, records) ?: return null
        return Result(choice.text, choice.synced)
    }

    private fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")

    private fun textOrNull(url: String): String? {
        val result = Http.get(url) ?: return null
        return if (result.code == 200) result.body.toString(Charsets.UTF_8) else null
    }

    private fun parseRecord(obj: JSONObject): LyricsChooser.Record? {
        val record = LyricsChooser.Record()
        record.track = str(obj, "trackName")
        record.artist = str(obj, "artistName")
        record.album = str(obj, "albumName")
        record.durationSeconds = if (obj.isNull("duration")) 0.0 else obj.optDouble("duration", 0.0)
        record.plain = str(obj, "plainLyrics")
        record.synced = str(obj, "syncedLyrics")
        record.instrumental = obj.optBoolean("instrumental", false)
        return if (record.track.isEmpty()) null else record
    }

    private fun str(obj: JSONObject, key: String): String = if (obj.isNull(key)) "" else obj.optString(key)
}
