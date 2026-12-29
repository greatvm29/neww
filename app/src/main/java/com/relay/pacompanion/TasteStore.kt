package com.relay.pacompanion

import android.content.Context
import android.content.SharedPreferences
import com.relay.pacompanion.core.Recommender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What Relay has learned about your taste: a list of events (you played / queued / saved / finished /
 * skipped / rejected a song), kept ONLY on this phone. The scoring lives in core/Recommender.java.
 */
object TasteStore {
    enum class Type(val verb: String, val weight: Double) {
        PLAY("played", 1.0),
        QUEUE("queued", 1.5),
        SAVE("saved", 3.0),
        FINISH("finished", 1.0),
        SKIP("skipped", -1.5),
        DISLIKE("disliked", -5.0) // "Not for me"
    }

    data class Summary(val events: Int = 0, val artists: List<String> = emptyList(), val genres: List<String> = emptyList())

    private const val MAX_EVENTS = 600
    private const val PREFS = "taste"

    private val events = ArrayList<Recommender.Event>()
    private var file: File? = null
    private var prefs: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _version = MutableStateFlow(0)
    /** Goes up on every change; the recommender refreshes (after a pause) when it moves. */
    val version: StateFlow<Int> = _version.asStateFlow()

    private val _summary = MutableStateFlow(Summary())
    val summary: StateFlow<Summary> = _summary.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val c = context.applicationContext ?: context
        file = File(c.filesDir, "taste.json")
        prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _enabled.value = prefs?.getBoolean("enabled", true) ?: true
        runCatching {
            val f = file
            if (f != null && f.isFile) {
                val arr = JSONArray(f.readText(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    events.add(
                        Recommender.Event(
                            o.optString("id"), o.optString("title"), o.optString("artist"), o.optString("genre"),
                            o.optString("verb", "played"), o.getDouble("w"), o.getLong("t")
                        )
                    )
                }
            }
        }
        refreshSummary()
    }

    @Synchronized
    fun snapshot(): List<Recommender.Event> = ArrayList(events)

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        prefs?.edit()?.putBoolean("enabled", on)?.apply()
    }

    /** Records that you did [type] to [song]. Does nothing while learning is switched off. */
    fun record(type: Type, song: Song) {
        val id = if (song.id.startsWith("file:")) "" else song.id
        add(type, id, song.title, song.artistShown, song.genre)
    }

    fun recordRaw(type: Type, title: String, artist: String, genre: String = "") =
        add(type, "", title, artist, genre)

    @Synchronized
    private fun add(type: Type, id: String, title: String, artist: String, genre: String) {
        if (!_enabled.value) return
        if (title.isBlank() && artist.isBlank()) return
        val now = System.currentTimeMillis()
        // the same thing twice within a minute is one tap, not two signals
        val last = events.lastOrNull { it.songId == id && it.verb == type.verb && id.isNotEmpty() }
        if (last != null && now - last.timeMs < 60_000L) return
        events.add(Recommender.Event(id, title, artist, genre, type.verb, type.weight, now))
        while (events.size > MAX_EVENTS) events.removeAt(0)
        changed()
    }

    /** Learns from files already saved on the phone (cold start). Skips ones it has already learned from. */
    @Synchronized
    fun importSaved(tracks: List<SavedTrack>): Int {
        if (!_enabled.value) return 0
        val known = events.filter { it.songId.isEmpty() }.map { Recommender.norm(it.artist) + "|" + Recommender.norm(it.title) }.toHashSet()
        var n = 0
        val now = System.currentTimeMillis()
        for (t in tracks) {
            val key = Recommender.norm(t.artist) + "|" + Recommender.norm(t.title)
            if (t.artist.isBlank() || !known.add(key)) continue
            events.add(Recommender.Event("", t.title, t.artist, "", Type.SAVE.verb, Type.SAVE.weight, now))
            n++
        }
        while (events.size > MAX_EVENTS) events.removeAt(0)
        if (n > 0) changed()
        return n
    }

    @Synchronized
    fun reset() {
        events.clear()
        changed()
    }

    private fun changed() {
        _version.value = _version.value + 1
        refreshSummary()
        val copy = ArrayList(events)
        val f = file ?: return
        scope.launch {
            runCatching {
                val arr = JSONArray()
                copy.forEach {
                    arr.put(
                        JSONObject().put("id", it.songId).put("title", it.title).put("artist", it.artist)
                            .put("genre", it.genre).put("verb", it.verb).put("w", it.weight).put("t", it.timeMs)
                    )
                }
                f.writeText(arr.toString(), Charsets.UTF_8)
            }
        }
    }

    private fun refreshSummary() {
        val p = Recommender.profile(ArrayList(events), System.currentTimeMillis(), Recommender.HALF_LIFE_DAYS)
        _summary.value = Summary(events.size, p.topArtists(4), p.topGenres(3))
    }
}
