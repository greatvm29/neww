@file:OptIn(UnstableApi::class)

package com.musicconverter.app

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * Persisted playback and interface preferences. Every key here is read by real code:
 * the playback ones are applied to the ExoPlayer live (see [applyTo]), the interface ones by
 * the Now Playing and Library screens.
 */
object PlayerPrefs {
    const val FILE = "crate_ui_settings"

    // playback (applied to the player)
    const val SKIP_SILENCE = "skip_silence"
    const val SPEED = "playback_speed"
    const val PAUSE_ON_UNPLUG = "pause_on_unplug"
    const val RESUME_ON_START = "restore_queue"
    // interface
    const val DYNAMIC_BG = "dynamic_background"
    const val SHOW_VISUALIZER = "show_visualizer"
    const val PLAYER_LAYOUT = "player_layout"
    const val KEEP_SCREEN_ON = "keep_screen_on"
    const val ACCENT = "accent"
    const val LIST_ART = "list_artwork"
    // library
    const val LIBRARY_VIEW = "library_view_style"
    const val GROUP_FOLDERS_FIRST = "folders_first"
    const val HIDE_SHORT = "hide_short_tracks"
    const val SHORT_SECONDS = "short_track_seconds"

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** Applies the playback preferences now and whenever they change. Called by the service. */
    fun applyTo(context: Context, player: ExoPlayer) {
        val p = prefs(context)
        fun apply() {
            player.skipSilenceEnabled = p.getBoolean(SKIP_SILENCE, false)
            player.playbackParameters = PlaybackParameters(p.getFloat(SPEED, 1f).coerceIn(0.5f, 2f))
            player.setHandleAudioBecomingNoisy(p.getBoolean(PAUSE_ON_UNPLUG, true))
        }
        apply()
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == SKIP_SILENCE || key == SPEED || key == PAUSE_ON_UNPLUG) apply()
        }
        listener = l // SharedPreferences keeps only a weak reference
        p.registerOnSharedPreferenceChangeListener(l)
    }
}
