package com.relay.pacompanion

import android.content.Context
import com.relay.pacompanion.core.Lrc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes a song look like a real library track: accurate artist/title/album/genre, cover art and
 * lyrics. Used for everything that is streamed (so it reads seamlessly in Poweramp) and for saves.
 *
 * Results are cached (memory + a small folder of JSON/JPEG files) so replays are instant.
 * Only text and a small cover image are kept, never audio.
 */
object Enricher {
    class Info(val song: Song, val lyrics: LyricsFetcher.Result?, val coverJpeg: ByteArray?) {
        /** Lyrics as readable plain text (timestamps removed). */
        val plainLyrics: String
            get() {
                val l = lyrics ?: return ""
                return if (l.synced) Lrc.toPlain(Lrc.parse(l.text)) else l.text
            }
    }

    private const val MAX_FILES = 500

    private val mem = ConcurrentHashMap<String, Info>()
    private val quickMem = ConcurrentHashMap<String, Song>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    @Volatile private var dir: File? = null

    fun init(context: Context) {
        if (dir != null) return
        dir = File(context.filesDir, "enrich").apply { mkdirs() }
    }

    /** What we already know, no network. */
    fun peek(id: String): Info? {
        mem[id]?.let { return it }
        return readDisk(id)?.also { mem[id] = it }
    }

    /** Network lookup of artist/title/album/genre/cover URL only: fast, used for result lists. */
    suspend fun quick(song: Song): Song {
        peek(song.id)?.let { return it.song }
        quickMem[song.id]?.let { return it }
        if (song.coverUrl != null) return song // already matched
        val matched = runCatching { Metadata.match(song) }.getOrNull() ?: song
        quickMem[song.id] = matched
        return matched
    }

    /** Everything needed to play or save with full tags: metadata, cover JPEG and lyrics. */
    suspend fun full(song: Song): Info = withContext(Dispatchers.IO) {
        peek(song.id)?.let { return@withContext it }
        val lock = locks.getOrPut(song.id) { Mutex() }
        lock.withLock {
            peek(song.id)?.let { return@withLock it }
            val matched = quick(song)
            coroutineScope {
                // all three run at the same time
                val cover = async { runCatching { Covers.coverBytes(matched, 500) }.getOrNull() }
                val records = async { runCatching { LyricsFetcher.fetchRecords(matched) }.getOrNull().orEmpty() }
                val lyrics = LyricsFetcher.choose(matched, song.durationSec.toDouble(), records.await())
                Info(matched, lyrics, cover.await()).also { store(it) }
            }
        }
    }

    // ---- disk cache ---------------------------------------------------------------------------

    private fun store(info: Info) {
        mem[info.song.id] = info
        val d = dir ?: return
        runCatching {
            val json = JSONObject().put("song", info.song.toJson())
            info.lyrics?.let { json.put("lyrics", JSONObject().put("text", it.text).put("synced", it.synced)) }
            File(d, "${info.song.id}.json").writeText(json.toString(), Charsets.UTF_8)
            info.coverJpeg?.let { File(d, "${info.song.id}.jpg").writeBytes(it) }
            prune(d)
        }
    }

    private fun readDisk(id: String): Info? {
        val d = dir ?: return null
        val f = File(d, "$id.json")
        if (!f.isFile) return null
        return runCatching {
            val json = JSONObject(f.readText(Charsets.UTF_8))
            val lyrics = json.optJSONObject("lyrics")?.let {
                LyricsFetcher.Result(it.getString("text"), it.optBoolean("synced", false))
            }
            val cover = File(d, "$id.jpg").takeIf { it.isFile }?.readBytes()
            Info(songFromJson(json.getJSONObject("song")), lyrics, cover)
        }.getOrNull()
    }

    private fun prune(d: File) {
        val files = d.listFiles() ?: return
        if (files.size <= MAX_FILES) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES + 50).forEach { it.delete() }
    }
}
