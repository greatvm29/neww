package com.relay.pacompanion

import org.json.JSONObject

/** One YouTube result. Only this small bit of metadata is ever stored, never audio. */
data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val durationSec: Int
) {
    val label: String get() = if (artist.isBlank()) title else "$artist - $title"
    val thumbUrl: String get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
}

fun Song.toJson(): JSONObject =
    JSONObject().put("id", id).put("title", title).put("artist", artist).put("dur", durationSec)

fun songFromJson(o: JSONObject): Song =
    Song(o.getString("id"), o.optString("title"), o.optString("artist"), o.optInt("dur"))

fun Int.asClock(): String {
    if (this <= 0) return ""
    val m = this / 60
    val s = this % 60
    return "$m:${s.toString().padStart(2, '0')}"
}
