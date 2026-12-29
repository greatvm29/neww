package com.relay.pacompanion

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.min

/** Cover art as JPEG bytes (square), from the online match or YouTube's thumbnail. Blocking. */
object Covers {

    fun coverBytes(song: Song, size: Int): ByteArray? {
        val online = song.coverUrl?.let { fetchUrlSquare(it, size) }
        val bitmap = online ?: fetchYoutubeSquare(song.id, size)
        return bitmap?.let { toJpeg(it) }
    }

    private fun fetchUrlSquare(url: String, size: Int): Bitmap? {
        val bytes = Http.bytes(url) ?: return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return scaleDown(squareCrop(bitmap), size)
    }

    private fun fetchYoutubeSquare(videoId: String, size: Int): Bitmap? {
        for (name in listOf("maxresdefault", "hqdefault")) {
            val bitmap = fetchUrlSquare("https://i.ytimg.com/vi/$videoId/$name.jpg", size)
            if (bitmap != null) return bitmap
        }
        return null
    }

    /** Centre square crop. YouTube's 4:3 thumbnails have black bars baked in; drop those first. */
    private fun squareCrop(source: Bitmap): Bitmap {
        var bitmap = source
        val ratio = bitmap.width.toFloat() / bitmap.height.toFloat()
        if (abs(ratio - 4f / 3f) < 0.02f) {
            val height = (bitmap.width * 9f / 16f).toInt()
            val top = (bitmap.height - height) / 2
            bitmap = Bitmap.createBitmap(bitmap, 0, top, bitmap.width, height)
        }
        val side = min(bitmap.width, bitmap.height)
        val left = (bitmap.width - side) / 2
        val top = (bitmap.height - side) / 2
        return Bitmap.createBitmap(bitmap, left, top, side, side)
    }

    private fun scaleDown(square: Bitmap, limit: Int): Bitmap =
        if (square.width <= limit) square else Bitmap.createScaledBitmap(square, limit, limit, true)

    private fun toJpeg(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return out.toByteArray()
    }
}
