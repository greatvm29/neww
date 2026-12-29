package com.relay.pacompanion

import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** The few Deezer calls the recommender needs (public, no account). Blocking: call from IO. */
object DeezerApi {
    data class Artist(val id: Long, val name: String)

    private const val TTL_MS = 7L * 24 * 3600 * 1000
    private val ids = ConcurrentHashMap<String, Long>()
    private val relatedCache = ConcurrentHashMap<Long, Pair<Long, List<Artist>>>()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun json(url: String): JSONObject? {
        val body = Http.text(url) ?: return null
        return runCatching { JSONObject(body) }.getOrNull()?.takeIf { !it.has("error") }
    }

    fun artistId(name: String): Long? {
        val key = name.lowercase().trim()
        ids[key]?.let { return it }
        val data = json("https://api.deezer.com/search/artist?limit=1&q=${enc(name)}")?.optJSONArray("data") ?: return null
        val id = data.optJSONObject(0)?.optLong("id", 0L)?.takeIf { it > 0 } ?: return null
        ids[key] = id
        return id
    }

    /** Artists Deezer considers similar, closest first. */
    fun related(artistId: Long, limit: Int): List<Artist> {
        relatedCache[artistId]?.let { (at, list) -> if (System.currentTimeMillis() - at < TTL_MS) return list.take(limit) }
        val data = json("https://api.deezer.com/artist/$artistId/related?limit=$limit")?.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Artist>()
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val id = o.optLong("id", 0L)
            val name = o.optString("name").trim()
            if (id > 0 && name.isNotEmpty()) out.add(Artist(id, name))
        }
        relatedCache[artistId] = System.currentTimeMillis() to out
        return out
    }

    /** Titles of an artist's most popular tracks. */
    fun topTitles(artistId: Long, limit: Int): List<String> {
        val data = json("https://api.deezer.com/artist/$artistId/top?limit=$limit")?.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until data.length()) {
            val t = data.optJSONObject(i)?.optString("title")?.trim().orEmpty()
            if (t.isNotEmpty()) out.add(t)
        }
        return out
    }
}
