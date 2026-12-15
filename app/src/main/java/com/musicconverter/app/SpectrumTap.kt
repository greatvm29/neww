@file:OptIn(UnstableApi::class)

package com.musicconverter.app

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pass-through ExoPlayer audio processor that listens to the PCM actually being played and
 * keeps a live band spectrum for the visualiser. It needs no RECORD_AUDIO permission
 * (unlike android.media.audiofx.Visualizer) and never alters the audio.
 */
class SpectrumTap : BaseAudioProcessor() {

    companion object {
        const val BANDS = 32
        private const val N = 1024

        /** Latest band levels 0..1, written by the audio thread, read by the UI. */
        @Volatile
        var levels: FloatArray = FloatArray(BANDS)
            private set

        /** The UI sets this while a visualiser is on screen so no CPU is spent otherwise. */
        @Volatile
        var enabled: Boolean = false
    }

    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / (N - 1))).toFloat() }
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val ring = FloatArray(N)
    private var ringPos = 0
    private var filled = 0
    private var channels = 2
    private var sampleRate = 44100
    private var sinceLast = 0
    private val smoothed = FloatArray(BANDS)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        sampleRate = inputAudioFormat.sampleRate
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        if (enabled) {
            val tap = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
            val frameBytes = 2 * channels
            while (tap.remaining() >= frameBytes) {
                var sum = 0f
                for (c in 0 until channels) sum += tap.getShort() / 32768f
                ring[ringPos] = sum / channels
                ringPos = (ringPos + 1) % N
                if (filled < N) filled++
                sinceLast++
                if (sinceLast >= N / 2 && filled == N) {
                    sinceLast = 0
                    analyse()
                }
            }
        }
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() {
        ringPos = 0; filled = 0; sinceLast = 0
    }

    override fun onReset() {
        onFlush()
        levels = FloatArray(BANDS)
        smoothed.fill(0f)
    }

    private fun analyse() {
        for (i in 0 until N) {
            re[i] = ring[(ringPos + i) % N] * window[i]
            im[i] = 0f
        }
        fft()
        val out = FloatArray(BANDS)
        val nyquist = sampleRate / 2f
        val minHz = 40f
        val maxHz = minOf(16000f, nyquist)
        for (b in 0 until BANDS) {
            val f0 = minHz * Math.pow((maxHz / minHz).toDouble(), b / BANDS.toDouble()).toFloat()
            val f1 = minHz * Math.pow((maxHz / minHz).toDouble(), (b + 1) / BANDS.toDouble()).toFloat()
            val k0 = (f0 / nyquist * (N / 2)).toInt().coerceIn(1, N / 2 - 1)
            val k1 = (f1 / nyquist * (N / 2)).toInt().coerceIn(k0 + 1, N / 2)
            var peak = 0f
            for (k in k0 until k1) {
                val mag = sqrt(re[k] * re[k] + im[k] * im[k]) / (N / 4f)
                if (mag > peak) peak = mag
            }
            val db = 20f * log10(peak + 1e-6f)
            out[b] = ((db + 70f) / 70f).coerceIn(0f, 1f)
        }
        for (b in 0 until BANDS) {
            smoothed[b] = maxOf(out[b], smoothed[b] * 0.82f + out[b] * 0.18f)
        }
        levels = smoothed.copyOf()
    }

    /** In-place radix-2 FFT of [re]/[im]. */
    private fun fft() {
        var j = 0
        for (i in 1 until N) {
            var bit = N shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= N) {
            val ang = -2.0 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < N) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
