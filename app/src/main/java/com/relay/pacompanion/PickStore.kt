package com.relay.pacompanion

import android.content.Context
import android.provider.DocumentsContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap

/**
 * The "Up Next" list (song titles only) plus a small in-memory memory of recent search results,
 * so the provider can describe any track Poweramp asks about.
 */
object PickStore {
    private const val PREFS = "relay_picks"
    private const val KEY = "up_next"

    private val _items = MutableStateFlow<List<Song>>(emptyList())
    val items: StateFlow<List<Song>> = _items.asStateFlow()

    private val addedMap = ConcurrentHashMap<String, Long>()
    private val seen = ConcurrentHashMap<String, Song>()
    @Volatile private var ctx: Context? = null

    @Synchronized
    fun init(context: Context) {
        if (ctx != null) return
        val c = context.applicationContext ?: context
        ctx = c
        val raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            val list = ArrayList<Song>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val s = songFromJson(o)
                list.add(s)
                addedMap[s.id] = o.optLong("t", System.currentTimeMillis())
            }
            _items.value = list
        }
    }

    fun remember(song: Song) { seen[song.id] = song }

    fun find(id: String): Song? = seen[id] ?: _items.value.firstOrNull { it.id == id }

    fun addedAt(id: String): Long = addedMap[id] ?: System.currentTimeMillis()

    fun contains(id: String): Boolean = _items.value.any { it.id == id }

    @Synchronized
    fun add(song: Song) {
        remember(song)
        if (contains(song.id)) return
        addedMap[song.id] = System.currentTimeMillis()
        _items.value = _items.value + song
        persist()
    }

    /** Swaps in the enriched version of a queued song (same id), keeping its position. */
    @Synchronized
    fun update(song: Song) {
        remember(song)
        if (!contains(song.id)) return
        _items.value = _items.value.map { if (it.id == song.id) song else it }
        persist()
    }

    @Synchronized
    fun remove(id: String) {
        _items.value = _items.value.filterNot { it.id == id }
        persist()
    }

    @Synchronized
    fun clear() {
        _items.value = emptyList()
        persist()
    }

    private fun persist() {
        val c = ctx ?: return
        val arr = JSONArray()
        _items.value.forEach { s -> arr.put(s.toJson().put("t", addedAt(s.id))) }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
        // Tell anyone browsing the provider (Poweramp's scanner, file managers) the list changed.
        runCatching {
            val uri = DocumentsContract.buildChildDocumentsUri(RelayProvider.authority(c), RelayProvider.DOC_ROOT)
            c.contentResolver.notifyChange(uri, null)
        }
    }
}
