package com.relay.pacompanion

import android.content.Context
import com.relay.pacompanion.core.Mp4Tagger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap

/**
 * Gets a song ready to stream, as fast as possible, by doing everything that doesn't depend on
 * anything else AT THE SAME TIME:
 *
 *   yt-dlp (stream URL)  |  metadata + cover + lyrics  |  then the first 256 KB (the MP4 header)
 *
 * The result is cached, so when Poweramp opens the song a moment later (or again) nothing is waited for.
 */
object Preparer {
    class Ready(
        val resolved: YtEngine.Resolved,
        /** Tags to inject into the stream, or null when the stream can't be tagged (served as is). */
        val plan: Mp4Tagger.Plan?,
        val info: Enricher.Info?
    )

    private const val HEAD_BYTES = 256 * 1024L
    private val cache = ConcurrentHashMap<String, Ready>()
    private val locks = ConcurrentHashMap<String, Any>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun cached(id: String): Ready? =
        cache[id]?.takeIf { it.resolved.expiresAt > System.currentTimeMillis() }

    /** Blocking. Safe to call from Poweramp's provider thread or from a coroutine on IO. */
    fun prepare(context: Context, song: Song, force: Boolean = false): Ready {
        if (!force) cached(song.id)?.let { return it }
        return synchronized(locks.getOrPut(song.id) { Any() }) {
            val again = if (force) null else cached(song.id)
            if (again != null) {
                again
            } else {
                val ready = runBlocking(Dispatchers.IO) {
                    coroutineScope {
                        val infoJob = async { runCatching { Enricher.full(song) }.getOrNull() }
                        val resolved = async { YtEngine.resolve(context, song.id, force) }.await()
                        val headJob = async {
                            if (resolved.mime != "audio/mp4") null
                            else runCatching { Net.range(resolved, 0, minOf(HEAD_BYTES, resolved.size) - 1) }.getOrNull()
                        }
                        val info = infoJob.await()
                        val head = headJob.await()
                        val plan = if (head != null && info != null) Mp4Tagger.plan(head, head.size, tagsOf(info)) else null
                        Ready(resolved, plan, info)
                    }
                }
                cache[song.id] = ready
                ready
            }
        }
    }

    /** Background: get the next songs ready (one yt-dlp start for all of them). */
    fun prefetch(context: Context, songs: List<Song>) {
        val todo = songs.filter { cached(it.id) == null }
        if (todo.isEmpty()) return
        val app = context.applicationContext ?: context
        scope.launch {
            runCatching { YtEngine.resolveBatch(app, todo.map { it.id }) }
            todo.forEach { s -> launch { runCatching { Enricher.full(s) } } }
        }
    }

    private fun tagsOf(info: Enricher.Info): Mp4Tagger.Tags {
        val t = Mp4Tagger.Tags()
        t.title = info.song.title
        t.artist = info.song.artistShown
        t.albumArtist = info.song.artistShown
        t.album = info.song.album
        t.genre = info.song.genre
        t.lyrics = info.lyrics?.text.orEmpty()
        t.coverJpeg = info.coverJpeg
        return t
    }
}
