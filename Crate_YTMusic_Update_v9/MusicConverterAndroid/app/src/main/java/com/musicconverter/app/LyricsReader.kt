package com.musicconverter.app

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.provider.OpenableColumns
import com.musicconverter.app.core.Id3Reader
import com.musicconverter.app.core.Lrc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lyrics of one track: timed lines when the tag carries [mm:ss.xx] stamps, otherwise plain text. */
data class Lyrics(val lines: List<Lrc.Line>, val plain: String) {
    val synced: Boolean get() = lines.size >= 2
}

/** Technical facts about the audio file, read from the file itself (never guessed). */
data class AudioInfo(
    val mime: String,
    val sampleRate: Int,
    val channels: Int,
    val bitrateKbps: Int,
    val sizeBytes: Long
)

/** Reads what the converter embedded (USLT lyrics) and the file's real audio parameters. */
object LyricsReader {

    private const val MAX_TAG_BYTES = 12 * 1024 * 1024
    private val cache = object : android.util.LruCache<Long, Lyrics>(32) {}
    private val missing: MutableSet<Long> = java.util.Collections.synchronizedSet(HashSet<Long>())

    /** Embedded lyrics, or null when the file has none. Runs off the main thread. */
    suspend fun load(context: Context, track: Track): Lyrics? {
        cache.get(track.id)?.let { return it }
        if (track.id in missing) return null
        val result = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(track.uri)?.use { input ->
                    val head = ByteArray(10)
                    var got = 0
                    while (got < 10) {
                        val n = input.read(head, got, 10 - got)
                        if (n <= 0) break
                        got += n
                    }
                    val total = Id3Reader.headLength(head)
                    if (got < 10 || total <= 10) return@use null
                    val size = total.coerceAtMost(MAX_TAG_BYTES)
                    val data = ByteArray(size)
                    System.arraycopy(head, 0, data, 0, 10)
                    var pos = 10
                    while (pos < size) {
                        val n = input.read(data, pos, size - pos)
                        if (n <= 0) break
                        pos += n
                    }
                    val text = Id3Reader.read(data.copyOf(pos)).lyrics
                    if (text.isBlank()) null else Lyrics(Lrc.parse(text), text)
                }
            } catch (e: Exception) {
                null
            }
        }
        if (result != null) cache.put(track.id, result) else missing.add(track.id)
        return result
    }

    /** Forget cached lyrics (e.g. after the converter rewrote tags). */
    fun invalidate() {
        cache.evictAll()
        missing.clear()
    }

    suspend fun audioInfo(context: Context, track: Track): AudioInfo? = withContext(Dispatchers.IO) {
        try {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, track.uri, null)
                var info: AudioInfo? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (!mime.startsWith("audio/")) continue
                    val rate = if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) f.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
                    val ch = if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0
                    val br = if (f.containsKey(MediaFormat.KEY_BIT_RATE)) f.getInteger(MediaFormat.KEY_BIT_RATE) / 1000 else 0
                    info = AudioInfo(mime, rate, ch, br, fileSize(context, track))
                    break
                }
                info
            } finally {
                extractor.release()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun fileSize(context: Context, track: Track): Long =
        try {
            context.contentResolver.query(track.uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        } catch (e: Exception) {
            0L
        }
}
