package com.lyricflow

import android.content.ComponentName
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService

object Now {
    @Volatile var controller: MediaController? = null
    @Volatile var title = ""
    @Volatile var artist = ""
    @Volatile var art: Bitmap? = null

    fun update(m: MediaMetadata?) {
        title = m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        Lyrics.load(title, artist)
    }

    fun position(): Long {
        val s = controller?.playbackState ?: return 0
        if (s.state != PlaybackState.STATE_PLAYING) return s.position
        return s.position + ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
    }
}

class Listener : NotificationListenerService() {
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = Now.update(metadata)
    }
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { attach(it.orEmpty()) }
    private val manager get() = getSystemService(MediaSessionManager::class.java)

    private fun attach(list: List<MediaController>) {
        val next = list.firstOrNull { it.packageName == "com.maxmpz.audioplayer" }
        Now.controller?.unregisterCallback(callback)
        Now.controller = next
        next?.registerCallback(callback)
        Now.update(next?.metadata)
    }

    override fun onListenerConnected() {
        Lyrics.init(applicationContext)
        val me = ComponentName(this, Listener::class.java)
        manager.addOnActiveSessionsChangedListener(sessions, me)
        attach(manager.getActiveSessions(me))
    }

    override fun onListenerDisconnected() {
        manager.removeOnActiveSessionsChangedListener(sessions)
        Now.controller?.unregisterCallback(callback)
        Now.controller = null
    }
}
