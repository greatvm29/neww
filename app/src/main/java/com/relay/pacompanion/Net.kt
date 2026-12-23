package com.relay.pacompanion

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Range reads against a resolved YouTube stream URL. */
object Net {
    /** The temporary link is no longer valid (YouTube answers 403/410). Resolve again. */
    class LinkExpired(code: Int) : IOException("HTTP $code")

    /** Bytes [start..end] (both inclusive) of the stream. */
    fun range(res: YtEngine.Resolved, start: Long, end: Long): ByteArray {
        val want = (end - start + 1).toInt()
        val conn = URL(res.url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            res.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Range", "bytes=$start-$end")

            val code = conn.responseCode
            if (code == 403 || code == 410) throw LinkExpired(code)
            if (code != 206 && !(code == 200 && start == 0L)) throw IOException("HTTP $code")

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
            return if (got == want) buf else buf.copyOf(got)
        } finally {
            conn.disconnect()
        }
    }
}
