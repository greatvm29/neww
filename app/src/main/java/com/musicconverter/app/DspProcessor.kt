@file:OptIn(UnstableApi::class)

package com.musicconverter.app

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.musicconverter.app.core.DspChain
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The app's own DSP stage in the ExoPlayer audio pipeline: preamp, graphic + parametric EQ,
 * bass/treble, balance and limiter, all computed by [DspChain] on the PCM that is actually
 * played. It works on every device, independent of Android's audio-effect support.
 *
 * Only 16-bit PCM is processed (the service asks ExoPlayer for 16-bit output); any other
 * format passes through untouched rather than failing playback.
 */
class DspProcessor : BaseAudioProcessor() {

    private var chain: DspChain? = null
    private var channels = 2
    private var appliedSettings: DspSettings? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount < 1) {
            chain = null
            return AudioProcessor.AudioFormat.NOT_SET // inactive: audio passes through
        }
        channels = inputAudioFormat.channelCount
        chain = DspChain(inputAudioFormat.sampleRate, channels)
        appliedSettings = null
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val c = chain
        val out = replaceOutputBuffer(size)
        if (c == null) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val settings = DspStore.settings.value
        if (settings !== appliedSettings) {
            c.configure(DspStore.toParams(settings))
            appliedSettings = settings
        }
        val frameBytes = 2 * channels
        val frames = size / frameBytes
        val whole = frames * frameBytes
        if (!c.isBypass && frames > 0) {
            val src = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
            val samples = ShortArray(frames * channels)
            src.asShortBuffer().get(samples)
            c.process(samples, 0, frames)
            val dst = out.order(ByteOrder.nativeOrder())
            dst.asShortBuffer().put(samples)
            dst.position(dst.position() + whole)
            inputBuffer.position(inputBuffer.position() + whole)
        }
        // Bypass, or a trailing partial frame: copy bytes unchanged.
        if (inputBuffer.hasRemaining()) out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        chain?.reset()
    }

    override fun onReset() {
        chain = null
        appliedSettings = null
    }
}
