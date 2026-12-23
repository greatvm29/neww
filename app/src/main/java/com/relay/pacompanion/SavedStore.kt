package com.relay.pacompanion

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Remembers which YouTube songs were saved, so the Save button can show a check. */
object SavedStore {
    private const val PREFS = "relay_saved"
    private var prefs: SharedPreferences? = null

    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        _ids.value = p.all.keys.toSet()
    }

    @Synchronized
    fun mark(id: String, uri: Uri) {
        prefs?.edit()?.putString(id, uri.toString())?.apply()
        _ids.value = _ids.value + id
    }

    @Synchronized
    fun unmark(uri: Uri) {
        val p = prefs ?: return
        val hit = p.all.filterValues { it == uri.toString() }.keys
        if (hit.isEmpty()) return
        p.edit().apply { hit.forEach { remove(it) } }.apply()
        _ids.value = _ids.value - hit
    }
}
