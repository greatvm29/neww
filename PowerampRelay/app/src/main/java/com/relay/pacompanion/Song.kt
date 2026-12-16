package com.relay.pacompanion

import org.json.JSONObject

/**
 * One YouTube result. Starts with a best guess from YouTube's title/channel and is upgraded
 * (accurate artist, title, album, genre, cover) by [Enricher]. Never holds audio.
 */
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val durationSec: Int,
    val album: String = "",
    val genre: String = "",
    /** Cover art URL found by the online lookup (Deezer / iTunes). Null = use YouTube's thumbnail. */
    val coverUrl: String? = null,
    /** True when artist/title came from an online match or from YouTube's own music metadata. */
    val verified: Boolean = false
) {
    /** The artist as shown to people ("Unknown" is only a placeholder for matching). */
    val artistShown: String get() = if (artist.equals("Unknown", ignoreCase = true)) "" else artist
    val label: String get() = if (artistShown.isBlank()) title else "$artistShown - $title"
    val url: String get() = "https://www.youtube.com/watch?v=$id"
    val thumbUrl: String get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    /** Small square-ish picture for lists. */
    val listCover: String get() = coverUrl?.let { smallerCoverUrl(it) } ?: thumbUrl
}

/** Deezer / iTunes cover URLs carry their size; ask for a smaller one for list thumbnails. */
fun smallerCoverUrl(url: String): String =
    url.replace("1000x1000", "250x250").replace("600x600bb", "300x300bb")

fun Song.toJson(): JSONObject =
    JSONObject().put("id", id).put("title", title).put("artist", artist).put("dur", durationSec)
        .put("album", album).put("genre", genre).put("cover", coverUrl ?: JSONObject.NULL)
        .put("verified", verified)

fun songFromJson(o: JSONObject): Song =
    Song(
        id = o.getString("id"),
        title = o.optString("title"),
        artist = o.optString("artist"),
        durationSec = o.optInt("dur"),
        album = o.optString("album"),
        genre = o.optString("genre"),
        coverUrl = if (o.isNull("cover")) null else o.optString("cover").takeIf { it.isNotBlank() },
        verified = o.optBoolean("verified", false)
    )

fun Int.asClock(): String {
    if (this <= 0) return ""
    val m = this / 60
    val s = this % 60
    return "$m:${s.toString().padStart(2, '0')}"
}
