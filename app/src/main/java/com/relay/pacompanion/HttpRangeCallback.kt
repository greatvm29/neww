package com.relay.pacompanion

import android.os.HandlerThread
import android.os.ProxyFileDescriptorCallback
import android.system.ErrnoException
import android.system.OsConstants
import com.relay.pacompanion.core.Mp4Tagger
import java.io.IOException

/**
 * Makes a remote audio URL look like a normal, seekable file to Poweramp.
 *
 * Every read becomes an HTTP Range request against YouTube's CDN; bytes pass through a small
 * in-memory window and are never written to disk.
 *
 * When [plan] is set, Poweramp sees a TAGGED file: our rebuilt header (title, artist, album,
 * genre, lyrics, cover) followed by the original bytes shifted by plan.delta. That is how
 * streamed songs carry cover art and lyrics like real library tracks.
 */
class HttpRangeCallback(
    private var res: YtEngine.Resolved,
    private val plan: Mp4Tagger.Plan?,
    private val refresh: () -> YtEngine.Resolved,
    private val thread: HandlerThread
) : ProxyFileDescriptorCallback() {

    private val delta: Long = plan?.delta ?: 0L
    private var winStart = 0L
    private var win = ByteArray(0)

    override fun onGetSize(): Long = res.size + delta

    override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
        try {
            val total = res.size + delta
            if (offset >= total) return 0
            val want = minOf(size.toLong(), total - offset).toInt()
            val header = plan?.header
            var done = 0
            while (done < want) {
                val v = offset + done // position in the file Poweramp sees
                if (header != null && v < header.size) {
                    val n = minOf(want - done, header.size - v.toInt())
                    System.arraycopy(header, v.toInt(), data, done, n)
                    done += n
                    continue
                }
                val o = v - delta // position in the real stream
                if (o < winStart || o >= winStart + win.size) fill(o)
                val inWin = (o - winStart).toInt()
                val n = minOf(want - done, win.size - inWin)
                if (n <= 0) break
                System.arraycopy(win, inWin, data, done, n)
                done += n
            }
            return done
        } catch (e: ErrnoException) {
            throw e
        } catch (e: Exception) {
            throw ErrnoException("onRead", OsConstants.EIO)
        }
    }

    override fun onRelease() {
        win = ByteArray(0)
        thread.quitSafely()
    }

    /** Loads the window starting at [pos]. Re-resolves the link once if YouTube says it expired. */
    private fun fill(pos: Long) {
        var attempt = 0
        while (true) {
            try {
                val end = minOf(pos + WINDOW - 1, res.size - 1)
                win = Net.range(res, pos, end)
                winStart = pos
                return
            } catch (e: Net.LinkExpired) {
                if (attempt++ >= 1) throw e
                res = refresh()
            } catch (e: IOException) {
                if (attempt++ >= 2) throw e
                Thread.sleep(300)
            }
        }
    }

    private companion object {
        const val WINDOW = 512L * 1024
    }
}
