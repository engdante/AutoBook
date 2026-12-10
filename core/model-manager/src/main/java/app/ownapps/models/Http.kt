package app.ownapps.models

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Plain HttpURLConnection (no extra library): redirects by hand, because Hugging Face sends
 *  relative and cross-host redirects to its CDN, and Range for resuming. */
class Http(private val userAgent: String = "OwnApps/1.0") {

    fun open(url: String, rangeFrom: Long = 0): HttpURLConnection {
        var current = URL(url)
        repeat(10) {
            val c = current.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 20_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", userAgent)
            if (rangeFrom > 0) c.setRequestProperty("Range", "bytes=$rangeFrom-")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("Redirect without location")
                current = URL(current, loc)
                c.disconnect()
            } else {
                return c
            }
        }
        throw IOException("Too many redirects")
    }

    fun contentLength(url: String): Long {
        val c = open(url)
        return try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode} for $url")
            c.contentLengthLong
        } finally {
            c.disconnect()
        }
    }

    /**
     * Appends to [part], resuming from its current length when the server allows a range.
     * [onRestart] is called if the server ignored the range and the file starts again from 0.
     * [onBytes] gets every chunk as it is written (for hashing) and the total length so far.
     */
    suspend fun downloadTo(
        url: String,
        part: File,
        onRestart: () -> Unit = {},
        onBytes: (buf: ByteArray, n: Int, written: Long) -> Unit = { _, _, _ -> },
    ): Long {
        val existing = if (part.exists()) part.length() else 0L
        val c = open(url, existing)
        try {
            val append = when (c.responseCode) {
                206 -> true
                200 -> false
                416 -> return existing // nothing left to send: already complete
                else -> throw IOException("HTTP ${c.responseCode}")
            }
            if (!append && existing > 0) onRestart()
            var written = if (append) existing else 0L
            c.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        onBytes(buf, n, written)
                    }
                }
            }
            return written
        } finally {
            c.disconnect()
        }
    }
}
