package com.muzice.app.data.extractor

import okhttp3.Request
import java.io.IOException
import java.io.OutputStream

/**
 * googlevideo throttles a single open-ended request (`Range: bytes=0-`) to roughly
 * real-time speed (~30 KB/s), against MB/s for bounded ranges. Every read therefore
 * goes out as bounded range requests of at most [CHUNK] bytes.
 */
object Upstream {
    const val CHUNK = 4L * 1024 * 1024

    class HttpError(val code: Int) : IOException("Stream HTTP $code")

    /** Copies the whole resource into [out]; [onProgress] gets (bytesSoFar, totalOrNull). */
    fun copy(url: String, out: OutputStream, onProgress: (Long, Long?) -> Unit = { _, _ -> }): Long {
        var pos = 0L
        var total: Long? = null
        while (true) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DownloaderImpl.UA)
                .header("Range", "bytes=$pos-${pos + CHUNK - 1}")
                .build()
            val n = DownloaderImpl.http.newCall(req).execute().use { r ->
                if (r.code != 206 && r.code != 200) throw HttpError(r.code)
                if (total == null) {
                    total = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        ?: if (r.code == 200) r.body?.contentLength()?.takeIf { it >= 0 } else null
                }
                val input = r.body?.byteStream() ?: throw IOException("Empty stream")
                val buf = ByteArray(64 * 1024)
                var copied = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    out.write(buf, 0, read)
                    copied += read
                    onProgress(pos + copied, total)
                }
                if (r.code == 200) return copied   // range ignored: that was everything
                copied
            }
            pos += n
            val t = total ?: break
            if (n == 0L || pos >= t) break
        }
        return pos
    }
}
