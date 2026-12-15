@file:OptIn(UnstableApi::class)

package com.musicconverter.app

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Owns the ExoPlayer, the media session (lock-screen / notification controls, headset
 * buttons) and the DSP effects. Runs as a foreground media service while playing, so
 * music keeps going when the app is closed or the screen is off.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private var dsp: DspEngine? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()

        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false) // keep 16-bit PCM so the visualiser tap can read it
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(DspProcessor(), SpectrumTap()))
                    .build()
        }

        // Local files pass straight through; "ytm:" items are resolved by yt-dlp when loaded.
        val app = applicationContext
        val sources = ResolvingDataSource.Factory(DefaultDataSource.Factory(this)) { spec ->
            if (spec.uri.scheme != YtStream.SCHEME) spec
            else {
                val stream = YtStream.resolve(app, spec.uri.schemeSpecificPart)
                spec.buildUpon().setUri(stream.url).setHttpRequestHeaders(stream.headers).build()
            }
        }

        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val engine = DspEngine(scope)
        dsp = engine
        engine.attach(player.audioSessionId)

        watchOutputDevices()
        PlayerPrefs.applyTo(this, player)

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                engine.attach(audioSessionId)
            }

            override fun onPlayerError(error: PlaybackException) {
                // A missing / unsupported file must not stop the queue: skip to the next track.
                player.currentMediaItem?.localConfiguration?.uri
                    ?.takeIf { it.scheme == YtStream.SCHEME }
                    ?.let { YtStream.forget(it.schemeSpecificPart) }
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                } else {
                    player.prepare()
                }
            }
        })

        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>
                ): ListenableFuture<MutableList<MediaItem>> {
                    // Controllers send items with only a media id / request URI: give them a playable URI.
                    val resolved = mediaItems.map { item ->
                        val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                        if (uri != null) item.buildUpon().setUri(uri).build() else item
                    }.toMutableList()
                    return Futures.immediateFuture(resolved)
                }
            })
            .build()
    }

    /** Tells [DspStore] which kind of output is active so per-output profiles can switch. */
    private fun watchOutputDevices() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        fun refresh() {
            val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            fun has(vararg types: Int) = outs.any { it.type in types }
            val bleTypes = if (Build.VERSION.SDK_INT >= 31)
                intArrayOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER) else intArrayOf()
            val kind = when {
                has(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET) -> DspStore.OutputKind.USB
                has(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, *bleTypes) -> DspStore.OutputKind.BLUETOOTH
                has(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET) -> DspStore.OutputKind.WIRED
                else -> DspStore.OutputKind.SPEAKER
            }
            DspStore.onOutputChanged(kind)
        }
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh()
        }
        deviceCallback = cb
        am.registerAudioDeviceCallback(cb, null)
        refresh()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        // Keep playing in the background; if nothing is playing there is no reason to stay alive.
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        deviceCallback?.let { (getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.unregisterAudioDeviceCallback(it) }
        deviceCallback = null
        dsp?.release()
        dsp = null
        SpectrumTap.enabled = false
        scope.cancel()
        super.onDestroy()
    }
}
