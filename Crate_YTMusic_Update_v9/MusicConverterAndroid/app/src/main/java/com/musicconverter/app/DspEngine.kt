package com.musicconverter.app

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Drives Android's audio effects (bass boost, virtualiser, loudness enhancer)
 * on the player's audio session, so the settings in [DspStore] genuinely change the sound.
 * Every effect is optional: devices without one simply report it as unsupported in [DspCaps].
 */
class DspEngine(private val scope: CoroutineScope) {

    private var bass: BassBoost? = null
    private var virt: Virtualizer? = null
    private var loud: LoudnessEnhancer? = null
    private var sessionId = 0
    private var job: Job? = null

    fun attach(audioSessionId: Int) {
        if (audioSessionId == sessionId && (bass != null || virt != null || loud != null)) return
        releaseEffects()
        sessionId = audioSessionId
        if (audioSessionId == 0) return

        bass = create { BassBoost(0, audioSessionId) }
        virt = create { Virtualizer(0, audioSessionId) }
        loud = create { LoudnessEnhancer(audioSessionId) }

        DspStore.publishCaps(
            DspCaps(
                ready = true,
                bassBoost = bass?.strengthSupported == true,
                virtualizer = virt?.strengthSupported == true,
                loudness = loud != null
            )
        )

        job?.cancel()
        job = scope.launch {
            DspStore.settings.collect { apply(it) }
        }
    }

    private fun <T : AudioEffect> create(factory: () -> T): T? =
        try {
            factory()
        } catch (e: Exception) {
            null // effect not available on this device / session
        }

    private fun apply(s: DspSettings) {
        try {
            bass?.let { b ->
                b.enabled = s.enabled && s.bassBoost > 0
                if (b.strengthSupported) b.setStrength(s.bassBoost.toShort())
            }
        } catch (e: Exception) {
            // ignore
        }
        try {
            virt?.let { v ->
                v.enabled = s.enabled && s.virtualizer > 0
                if (v.strengthSupported) v.setStrength(s.virtualizer.toShort())
            }
        } catch (e: Exception) {
            // ignore
        }
        try {
            loud?.let { l ->
                l.setTargetGain(s.loudnessGainMb)
                l.enabled = s.enabled && s.loudnessGainMb > 0
            }
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun releaseEffects() {
        job?.cancel()
        bass?.release(); virt?.release(); loud?.release()
        bass = null; virt = null; loud = null
    }

    fun release() {
        releaseEffects()
        sessionId = 0
        DspStore.publishCaps(DspCaps())
    }
}
