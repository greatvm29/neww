package com.musicconverter.app

import android.net.Uri

/** One audio file in the device's music library (a row from MediaStore). */
data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val relativePath: String,
    val dateAdded: Long,
    val albumArtist: String = "",
    val genre: String = "",
    val composer: String = "",
    val year: Int = 0,
    /** File name including extension, as reported by MediaStore. */
    val displayName: String = ""
) {
    /** True for files pressed by the converter (Music/MusicConverter). */
    val isCrate: Boolean
        get() = relativePath.startsWith("Music/${MusicLibrary.FOLDER_NAME}", ignoreCase = true)
}

/** A user-made playlist. Tracks are referenced by MediaStore id. */
data class Playlist(
    val id: String,
    val name: String,
    val trackIds: List<Long>
)

/** OFF, whole queue, current category (album/artist run), or the current track. */
enum class RepeatKind { OFF, ALL, CATEGORY, ONE }

/** OFF, shuffle songs, shuffle the order of categories (tracks stay in order), or both. */
enum class ShuffleKind { OFF, SONGS, CATEGORIES, BOTH }

/** Everything the UI needs to draw the player. Produced by [AudioEngine]. */
data class PlayerState(
    val connected: Boolean = false,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val shuffleKind: ShuffleKind = ShuffleKind.OFF,
    val repeat: RepeatKind = RepeatKind.OFF,
    val error: String? = null
) {
    val current: Track? get() = queue.getOrNull(index)
}

/** One parametric EQ band. */
data class ParametricBand(
    val enabled: Boolean = true,
    val freqHz: Float = 1000f,
    val gainDb: Float = 0f,
    val q: Float = 1f
)

/**
 * User-adjustable audio-processing settings. The EQ, preamp, tone, balance and limiter run in
 * the app's own DSP chain ([DspProcessor]); bass boost, stereo widening and loudness gain use
 * Android's device effects ([DspEngine]) and only work where the device offers them.
 */
data class DspSettings(
    val enabled: Boolean = true,
    val preampDb: Float = 0f,
    val graphicEnabled: Boolean = true,
    /** 5, 10 or 15 bands. */
    val graphicBands: Int = 10,
    /** Gain in dB per graphic band; missing entries are 0. */
    val graphicGains: List<Float> = emptyList(),
    val parametricEnabled: Boolean = true,
    val parametric: List<ParametricBand> = emptyList(),
    val bassDb: Float = 0f,
    val trebleDb: Float = 0f,
    /** -1 (left) .. 1 (right) */
    val balance: Float = 0f,
    val limiter: Boolean = true,
    val limiterCeilingDb: Float = -1f,
    /** 0..1000, device effect */
    val bassBoost: Int = 0,
    /** 0..1000, device effect (stereo widening) */
    val virtualizer: Int = 0,
    /** Extra loudness in millibels, 0..1500, device effect */
    val loudnessGainMb: Int = 0,
    val preset: String = "Flat"
)

/** Which of the device-provided effects exist on this device, filled in by [DspEngine]. */
data class DspCaps(
    val ready: Boolean = false,
    val bassBoost: Boolean = false,
    val virtualizer: Boolean = false,
    val loudness: Boolean = false
)

fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val m = total / 60
    val s = total % 60
    return "$m:${if (s < 10) "0" else ""}$s"
}
