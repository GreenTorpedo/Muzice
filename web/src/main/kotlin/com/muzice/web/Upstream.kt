package com.muzice.web

import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.OutputStream

/**
 * googlevideo throttles a single open-ended request (`Range: bytes=0-`) to roughly
 * real-time speed — measured ~30 KB/s, against ~2 MB/s for a bounded range. Long
 * tracks and playlist ZIPs used to crawl for many minutes because of it. Every
 * upstream read therefore goes out as bounded range requests of at most [CHUNK].
 */
object Upstream {
    const val CHUNK = 4L * 1024 * 1024

    /** The upstream refused the request; 403/404 usually means an expired stream URL. */
    class HttpError(val code: Int) : IOException("Upstream HTTP $code")

    fun open(url: String, start: Long, endInclusive: Long? = null): Response {
        val cap = start + CHUNK - 1
        val end = if (endInclusive == null) cap else minOf(endInclusive, cap)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DownloaderImpl.UA)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Range", "bytes=$start-$end")
            .build()
        val resp = DownloaderImpl.http.newCall(req).execute()
        if (resp.code != 206 && resp.code != 200) {
            resp.close()
            throw HttpError(resp.code)
        }
        return resp
    }

    /** Total resource size, from `Content-Range: bytes a-b/total` or a plain 200. */
    fun totalOf(resp: Response): Long? =
        resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            ?: if (resp.code == 200) resp.body?.contentLength()?.takeIf { it >= 0 } else null

    /**
     * Copies bytes [start, endInclusive] (or to the end) into [out], one bounded range
     * at a time. [first] lets a caller that already opened the first range reuse it.
     */
    fun copy(
        url: String,
        out: OutputStream,
        start: Long = 0,
        endInclusive: Long? = null,
        first: Response? = null
    ): Long {
        var pos = start
        var written = 0L
        var total: Long? = null
        var resp = first ?: open(url, pos, endInclusive)
        while (true) {
            val n = resp.use { r ->
                if (total == null) total = totalOf(r)
                val body = r.body ?: throw IOException("Empty upstream body")
                val copied = body.byteStream().copyTo(out, 64 * 1024)
                // A 200 means the server ignored the range and sent everything.
                if (r.code == 200) return written + copied
                copied
            }
            pos += n
            written += n
            val last = endInclusive ?: total?.minus(1) ?: break
            if (n == 0L || pos > last) break
            resp = open(url, pos, endInclusive)
        }
        return written
    }

    fun download(url: String, target: java.io.File): Long =
        target.outputStream().buffered(256 * 1024).use { copy(url, it) }
}
