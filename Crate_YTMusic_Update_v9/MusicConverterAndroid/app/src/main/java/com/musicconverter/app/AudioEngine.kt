@file:OptIn(UnstableApi::class)

package com.musicconverter.app

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

/**
 * The UI's handle on playback. It connects to [PlaybackService] through a MediaController,
 * mirrors the player into [state], and remembers the queue between launches.
 * The player itself lives in the service, so it survives the UI being closed.
 */
object AudioEngine {

    private const val PREFS = "crate_player"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var controller: MediaController? = null
    private var connecting = false
    private var ticker: Job? = null
    private var sleepTimerJob: Job? = null
    private var repeatCategory = false
    private var shuffleKind = ShuffleKind.OFF
    /** Queue order before a category shuffle, so turning shuffle off can put it back. */
    private var originalIds: List<String>? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Connect (once) to the playback service, starting it if needed. Safe to call repeatedly. */
    fun connect(context: Context) {
        if (controller != null || connecting) return
        val app = context.applicationContext
        appContext = app
        connecting = true
        scope.launch {
            try {
                val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
                val c = MediaController.Builder(app, token).buildAsync().await()
                controller = c
                c.addListener(listener)
                publish()
                startTicker()
                restoreModes(app, c)
                restoreQueue(app, c)
            } catch (e: Exception) {
                _state.update { it.copy(connected = false, error = "Could not start the player: ${e.message ?: "unknown error"}") }
            } finally {
                connecting = false
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish()
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                player.currentMediaItem?.mediaId?.toLongOrNull()?.takeIf { it >= 0 }?.let(LocalLibrary::recordPlayed)
            }
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED
                )
            ) saveQueue()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (!repeatCategory || reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
            val c = controller ?: return
            val i = c.currentMediaItemIndex
            if (i <= 0) return
            val before = categoryKey(c.getMediaItemAt(i - 1))
            if (before.isBlank() || before == categoryKey(c.getMediaItemAt(i))) return
            // The category just finished: go back to its first track.
            c.seekToDefaultPosition(categoryStart(c, i - 1))
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!repeatCategory || playbackState != Player.STATE_ENDED) return
            val c = controller ?: return
            if (c.mediaItemCount == 0) return
            c.seekToDefaultPosition(categoryStart(c, c.mediaItemCount - 1))
            c.play()
        }

        override fun onPlayerError(error: PlaybackException) {
            val name = controller?.currentMediaItem?.mediaMetadata?.title?.toString() ?: "a track"
            _state.update { it.copy(error = "Couldn't play $name (unavailable, unsupported or no connection).") }
        }
    }

    private fun publish() {
        val c = controller ?: return
        val items = (0 until c.mediaItemCount).mapNotNull { i -> trackOf(c.getMediaItemAt(i)) }
        _state.update {
            it.copy(
                connected = true,
                queue = items,
                index = if (items.size == c.mediaItemCount) c.currentMediaItemIndex else -1,
                isPlaying = c.isPlaying,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                durationMs = if (c.duration > 0) c.duration else items.getOrNull(c.currentMediaItemIndex)?.durationMs ?: 0L,
                shuffle = shuffleKind != ShuffleKind.OFF,
                shuffleKind = shuffleKind,
                repeat = if (repeatCategory) RepeatKind.CATEGORY else when (c.repeatMode) {
                    Player.REPEAT_MODE_ONE -> RepeatKind.ONE
                    Player.REPEAT_MODE_ALL -> RepeatKind.ALL
                    else -> RepeatKind.OFF
                }
            )
        }
    }

    /** The position only moves while something is observing it, so a closed UI costs nothing. */
    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                delay(250)
                val c = controller ?: continue
                if (c.isPlaying && _state.subscriptionCount.value > 0) {
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    _state.update { it.copy(positionMs = pos) }
                }
            }
        }
    }

    // ---- queue -------------------------------------------------------------

    private fun trackOf(item: MediaItem): Track? {
        val id = item.mediaId.toLongOrNull() ?: return null
        return LocalLibrary.trackById(id) ?: (item.localConfiguration?.uri ?: item.requestMetadata.mediaUri)?.let { uri ->
            Track(
                id = id,
                uri = uri,
                title = item.mediaMetadata.title?.toString() ?: "Unknown",
                artist = item.mediaMetadata.artist?.toString() ?: "",
                album = item.mediaMetadata.albumTitle?.toString() ?: "",
                durationMs = item.mediaMetadata.extras?.getLong("durationMs") ?: 0L,
                relativePath = "",
                dateAdded = 0L
            )
        }
    }

    private fun itemOf(track: Track): MediaItem {
        val extras = Bundle().apply { putLong("durationMs", track.durationMs) }
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(track.uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(track.uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist.ifBlank { null })
                    .setAlbumTitle(track.album.ifBlank { null })
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    /** Replace the queue with [tracks] and start playing at [startIndex]. */
    fun play(tracks: List<Track>, startIndex: Int) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        _state.update { it.copy(error = null) }
        originalIds = null
        c.setMediaItems(tracks.map { itemOf(it) }, startIndex.coerceIn(0, tracks.size - 1), 0L)
        applyCategoryShuffle(c)
        c.prepare()
        c.play()
    }

    fun playNext(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            play(listOf(track), 0)
        } else {
            c.addMediaItem(c.currentMediaItemIndex + 1, itemOf(track))
        }
    }

    fun addToQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) play(listOf(track), 0) else c.addMediaItem(itemOf(track))
    }

    fun removeFromQueue(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    fun moveQueueItem(from: Int, to: Int) {
        val c = controller ?: return
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) {
            c.moveMediaItem(from, to)
        }
    }

    fun clearQueue() {
        val c = controller ?: return
        c.clearMediaItems()
    }

    fun skipTo(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) {
            c.seekToDefaultPosition(index)
            c.play()
        }
    }

    // ---- transport ---------------------------------------------------------

    fun pause() {
        controller?.pause()
    }

    fun startSleepTimer(minutes: Long) {
        sleepTimerJob?.cancel()
        sleepTimerJob = scope.launch {
            delay(minutes.coerceAtLeast(1L) * 60_000L)
            controller?.pause()
            sleepTimerJob = null
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    fun next() {
        controller?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    }

    fun previous() {
        controller?.seekToPrevious() // restarts the track if it has played for a few seconds
    }

    private fun categoryKey(item: MediaItem): String =
        item.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }
            ?: item.mediaMetadata.artist?.toString().orEmpty()

    /** Jump to the start of the previous contiguous album/category in the active queue. */
    fun previousCategory() {
        val c = controller ?: return
        val current = c.currentMediaItemIndex
        if (current <= 0) return
        val currentKey = c.currentMediaItem?.let(::categoryKey).orEmpty()
        if (currentKey.isBlank()) return
        var target = current - 1
        while (target >= 0 && categoryKey(c.getMediaItemAt(target)) == currentKey) target--
        if (target < 0) return
        val previousKey = categoryKey(c.getMediaItemAt(target))
        while (target > 0 && categoryKey(c.getMediaItemAt(target - 1)) == previousKey) target--
        c.seekToDefaultPosition(target)
    }

    /** Jump to the first track of the next contiguous album/category in the active queue. */
    fun nextCategory() {
        val c = controller ?: return
        val current = c.currentMediaItemIndex
        if (current < 0 || current >= c.mediaItemCount - 1) return
        val currentKey = c.currentMediaItem?.let(::categoryKey).orEmpty()
        if (currentKey.isBlank()) return
        var target = current + 1
        while (target < c.mediaItemCount && categoryKey(c.getMediaItemAt(target)) == currentKey) target++
        if (target < c.mediaItemCount) c.seekToDefaultPosition(target)
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun cycleShuffle() {
        setShuffle(
            when (shuffleKind) {
                ShuffleKind.OFF -> ShuffleKind.SONGS
                ShuffleKind.SONGS -> ShuffleKind.CATEGORIES
                ShuffleKind.CATEGORIES -> ShuffleKind.BOTH
                ShuffleKind.BOTH -> ShuffleKind.OFF
            }
        )
    }

    fun setShuffle(kind: ShuffleKind) {
        val c = controller ?: return
        val wasCategory = shuffleKind == ShuffleKind.CATEGORIES || shuffleKind == ShuffleKind.BOTH
        shuffleKind = kind
        val nowCategory = kind == ShuffleKind.CATEGORIES || kind == ShuffleKind.BOTH
        // Media3's own shuffle handles "songs"; category shuffles reorder the queue itself.
        c.shuffleModeEnabled = kind == ShuffleKind.SONGS
        if (wasCategory && !nowCategory) restoreOriginalOrder(c)
        if (nowCategory) {
            if (wasCategory) restoreOriginalOrder(c)
            applyCategoryShuffle(c)
        }
        saveModes()
        publish()
    }

    fun cycleRepeat() {
        setRepeat(
            when {
                repeatCategory -> RepeatKind.ONE
                controller?.repeatMode == Player.REPEAT_MODE_ONE -> RepeatKind.OFF
                controller?.repeatMode == Player.REPEAT_MODE_ALL -> RepeatKind.CATEGORY
                else -> RepeatKind.ALL
            }
        )
    }

    fun setRepeat(kind: RepeatKind) {
        val c = controller ?: return
        repeatCategory = kind == RepeatKind.CATEGORY
        c.repeatMode = when (kind) {
            RepeatKind.ALL -> Player.REPEAT_MODE_ALL
            RepeatKind.ONE -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        saveModes()
        publish()
    }

    /** First index of the contiguous run of the same category that contains [index]. */
    private fun categoryStart(c: MediaController, index: Int): Int {
        val key = categoryKey(c.getMediaItemAt(index))
        var start = index
        while (key.isNotBlank() && start > 0 && categoryKey(c.getMediaItemAt(start - 1)) == key) start--
        return start
    }

    /** Reorders whole categories (contiguous album/artist runs), keeping each run's track order. */
    private fun applyCategoryShuffle(c: MediaController) {
        if (shuffleKind != ShuffleKind.CATEGORIES && shuffleKind != ShuffleKind.BOTH) return
        val n = c.mediaItemCount
        if (n < 2) return
        val items = (0 until n).map { c.getMediaItemAt(it) }
        if (originalIds == null) originalIds = items.map { it.mediaId }
        val currentId = c.currentMediaItem?.mediaId
        val currentPos = c.currentPosition.coerceAtLeast(0L)
        val segments = ArrayList<MutableList<MediaItem>>()
        var lastKey = ""
        for (item in items) {
            val key = categoryKey(item)
            if (segments.isEmpty() || key.isBlank() || key != lastKey) segments.add(mutableListOf(item))
            else segments.last().add(item)
            lastKey = key
        }
        segments.shuffle()
        val first = segments.indexOfFirst { seg -> seg.any { it.mediaId == currentId } }
        if (first > 0) segments.add(0, segments.removeAt(first))
        if (shuffleKind == ShuffleKind.BOTH) {
            for ((i, seg) in segments.withIndex()) {
                seg.shuffle()
                if (i == 0) {
                    val at = seg.indexOfFirst { it.mediaId == currentId }
                    if (at > 0) seg.add(0, seg.removeAt(at))
                }
            }
        }
        val flat = segments.flatten()
        val start = flat.indexOfFirst { it.mediaId == currentId }.coerceAtLeast(0)
        c.setMediaItems(flat, start, currentPos)
    }

    private fun restoreOriginalOrder(c: MediaController) {
        val order = originalIds ?: return
        originalIds = null
        val items = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
        val pool = items.groupBy { it.mediaId }.mapValues { it.value.toMutableList() }
        val restored = ArrayList<MediaItem>()
        for (id in order) pool[id]?.let { if (it.isNotEmpty()) restored.add(it.removeAt(0)) }
        pool.values.forEach { restored.addAll(it) } // anything added since stays at the end
        if (restored.size != items.size) return
        val currentId = c.currentMediaItem?.mediaId
        c.setMediaItems(restored, restored.indexOfFirst { it.mediaId == currentId }.coerceAtLeast(0), c.currentPosition.coerceAtLeast(0L))
    }

    private fun saveModes() {
        val app = appContext ?: return
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("shuffle_kind", shuffleKind.name)
            .putBoolean("repeat_category", repeatCategory)
            .apply()
    }

    private fun restoreModes(app: Context, c: MediaController) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        shuffleKind = runCatching { ShuffleKind.valueOf(prefs.getString("shuffle_kind", "OFF") ?: "OFF") }.getOrDefault(ShuffleKind.OFF)
        repeatCategory = prefs.getBoolean("repeat_category", false)
        c.shuffleModeEnabled = shuffleKind == ShuffleKind.SONGS
        publish()
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    // ---- remembered queue --------------------------------------------------

    private fun saveQueue() {
        val app = appContext ?: return
        val c = controller ?: return
        val ids = JSONArray()
        for (i in 0 until c.mediaItemCount) c.getMediaItemAt(i).mediaId.toLongOrNull()?.let { ids.put(it) }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("queue", ids.toString())
            .putInt("index", c.currentMediaItemIndex)
            .putLong("position", c.currentPosition.coerceAtLeast(0L))
            .apply()
    }

    /** After a fresh start, put the last queue back (paused) so the mini-player is not empty. */
    private suspend fun restoreQueue(app: Context, c: MediaController) {
        if (c.mediaItemCount > 0) return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("queue", null) ?: return
        withTimeoutOrNull(5000) { LocalLibrary.tracks.first { it.isNotEmpty() } } ?: return
        val ids = try {
            JSONArray(raw).let { a -> (0 until a.length()).map { a.getLong(it) } }
        } catch (e: Exception) {
            return
        }
        val tracks = ids.mapNotNull { LocalLibrary.trackById(it) }
        if (tracks.isEmpty() || c.mediaItemCount > 0) return
        val savedIndex = prefs.getInt("index", 0)
        val savedId = ids.getOrNull(savedIndex)
        val index = tracks.indexOfFirst { it.id == savedId }.takeIf { it >= 0 } ?: 0
        c.setMediaItems(tracks.map { itemOf(it) }, index, if (tracks[index].id == savedId) prefs.getLong("position", 0L) else 0L)
        c.prepare() // stays paused
    }
}
