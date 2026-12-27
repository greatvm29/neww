package com.lyricflow

import android.graphics.*
import android.media.audiofx.Visualizer
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.*

class Renderer {
    private var viz: Visualizer? = null
    private var level = 0f
    private var scroll = 0f
    private var lastArt: Bitmap? = null
    private var tiny: Bitmap? = null
    private var colors = intArrayOf(0xFF7C4DFF.toInt(), 0xFF00E5FF.toInt(), 0xFFFF4081.toInt())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

    fun start() {
        if (viz != null) return
        viz = runCatching {
            Visualizer(0).apply {
                captureSize = Visualizer.getCaptureSizeRange()[0]
                enabled = true
            }
        }.getOrNull()
    }

    fun stop() { viz?.release(); viz = null }

    private fun beat() {
        val v = viz ?: return
        val wave = ByteArray(v.captureSize)
        if (v.getWaveForm(wave) != Visualizer.SUCCESS) return
        val rms = sqrt(wave.map { ((it.toInt() and 255) - 128f).pow(2) }.average()).toFloat() / 64f
        level += (rms.coerceAtMost(1f) - level) * if (rms > level) 0.5f else 0.12f
    }

    private fun palette() {
        val art = Now.art
        if (art === lastArt) return
        lastArt = art
        tiny = art?.let { Bitmap.createScaledBitmap(it.copy(Bitmap.Config.ARGB_8888, false), 8, 8, true) }
        val t = tiny ?: return
        colors = intArrayOf(t.getPixel(1, 1), t.getPixel(6, 2), t.getPixel(3, 6)).map { c ->
            val hsv = FloatArray(3)
            Color.colorToHSV(c, hsv)
            hsv[1] = max(hsv[1], 0.55f)
            hsv[2] = max(hsv[2], 0.85f)
            Color.HSVToColor(hsv)
        }.toIntArray()
    }

    fun draw(c: Canvas, w: Float, h: Float) {
        beat()
        palette()
        val t = (System.currentTimeMillis() % 62832) / 1000f
        c.drawColor(Color.BLACK)
        paint.reset()
        paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
        tiny?.let { paint.alpha = 110; c.drawBitmap(it, null, RectF(-w / 4, -h / 8, w * 1.25f, h * 1.125f), paint) }
        paint.alpha = 255
        colors.forEachIndexed { i, col ->
            val x = w * (0.5f + 0.4f * sin(t * (0.3f + i * 0.1f) + i * 2))
            val y = h * (0.5f + 0.4f * cos(t * 0.2f + i * 2))
            val r = w * (0.7f + level * 0.5f)
            paint.shader = RadialGradient(x, y, r, (col and 0xFFFFFF) or 0x66000000, col and 0xFFFFFF, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, paint)
        }
        // Flowing edge light
        val sweep = SweepGradient(w / 2, h / 2, colors + colors[0], null)
        sweep.setLocalMatrix(Matrix().apply { setRotate(t * 40, w / 2, h / 2) })
        paint.shader = sweep
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = w * (0.015f + level * 0.04f)
        paint.maskFilter = BlurMaskFilter(w * 0.025f, BlurMaskFilter.Blur.NORMAL)
        c.drawRoundRect(0f, 0f, w, h, w * 0.08f, w * 0.08f, paint)
        drawLyrics(c, w, h)
    }

    private fun drawLyrics(c: Canvas, w: Float, h: Float) {
        val lines = Lyrics.lines
        val active = lines.activeAt(Now.position())
        scroll += (active - scroll) * 0.12f
        if (abs(active - scroll) > 4) scroll = active.toFloat()
        val size = w * 0.065f
        val gap = size * 4
        fun put(s: String, y: Float, focus: Float) {
            text.textSize = size * (1f + 0.2f * focus + 0.08f * level * focus)
            text.color = Color.WHITE
            text.alpha = (80 + 175 * focus).toInt()
            text.setShadowLayer(size * focus * (0.4f + level), 0f, 0f, colors[0])
            val l = StaticLayout.Builder.obtain(s, 0, s.length, text, (w * 0.86f).toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            c.save()
            c.translate(w * 0.07f, y - l.height / 2)
            l.draw(c)
            c.restore()
        }
        if (lines.isEmpty()) {
            put(Now.title.ifEmpty { "Play something in Poweramp" }, h / 2, 1f)
            put(Now.artist, h / 2 + gap, 0f)
            return
        }
        for (i in active - 1..active + 2) {
            val line = lines.getOrNull(i) ?: continue
            val d = i - scroll
            put(line.text.ifEmpty { "♪" }, h / 2 + d * gap, (1 - abs(d)).coerceIn(0f, 1f))
        }
    }
}
