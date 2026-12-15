package com.relay.pacompanion

import android.os.HandlerThread
import android.os.ProxyFileDescriptorCallback
import android.system.ErrnoException
import android.system.OsConstants
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Makes a remote audio URL look like a normal, seekable file to Poweramp.
 *
 * Poweramp reads from a file descriptor; every read here becomes an HTTP Range request against
 * YouTube's CDN. Bytes pass through a small in-memory window and are never written to disk.
 */
class HttpRangeCallback(
    private var res: YtEngine.Resolved,
    private val refresh: () -> YtEngine.Resolved,
    private val thread: HandlerThread
) : ProxyFileDescriptorCallback() {

    private class LinkExpired(code: Int) : IOException("HTTP $code")

    private var winStart = 0L
    private var win = ByteArray(0)

    override fun onGetSize(): Long = res.size

    override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
        try {
            val total = res.size
            if (offset >= total) return 0
            val want = minOf(size.toLong(), total - offset).toInt()
            var done = 0
            while (done < want) {
                val pos = offset + done
                if (pos < winStart || pos >= winStart + win.size) fill(pos)
                val inWin = (pos - winStart).toInt()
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

    /** Loads the window that starts at [pos]. Re-resolves the link once if YouTube says it expired. */
    private fun fill(pos: Long) {
        var attempt = 0
        while (true) {
            try {
                fetchWindow(pos)
                return
            } catch (e: LinkExpired) {
                if (attempt++ >= 1) throw e
                res = refresh()
            } catch (e: IOException) {
                if (attempt++ >= 2) throw e
                Thread.sleep(300)
            }
        }
    }

    private fun fetchWindow(pos: Long) {
        val end = minOf(pos + WINDOW - 1, res.size - 1)
        val want = (end - pos + 1).toInt()
        val conn = URL(res.url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            res.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Range", "bytes=$pos-$end")

            val code = conn.responseCode
            if (code == 403 || code == 410) throw LinkExpired(code)
            if (code != 206 && !(code == 200 && pos == 0L)) throw IOException("HTTP $code")

            val buf = ByteArray(want)
            var got = 0
            conn.inputStream.use { ins ->
                while (got < want) {
                    val r = ins.read(buf, got, want - got)
                    if (r < 0) break
                    got += r
                }
            }
            if (got == 0) throw IOException("Empty response")
            win = if (got == want) buf else buf.copyOf(got)
            winStart = pos
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val WINDOW = 512L * 1024
    }
}
