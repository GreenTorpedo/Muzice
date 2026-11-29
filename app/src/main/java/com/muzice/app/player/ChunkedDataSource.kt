package com.muzice.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.muzice.app.data.extractor.DownloaderImpl
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream

/**
 * Streams audio over OkHttp (reusing pooled HTTP/2 + TLS sockets) in bounded HTTP range
 * requests so googlevideo doesn't throttle playback to real-time speed.
 *
 * Uses a smaller initial chunk (512 KB) for fast first-byte & header/seek-table probes,
 * then 2 MB chunks for steady streaming.
 */
@UnstableApi
class ChunkedDataSource(
    private val client: OkHttpClient = DownloaderImpl.http,
    private val initialChunkSize: Long = 512L * 1024,
    private val chunkSize: Long = 2L * 1024 * 1024
) : BaseDataSource(true) {

    class Factory(private val client: OkHttpClient = DownloaderImpl.http) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(client)
    }

    private var spec: DataSpec? = null
    private var activeCall: Call? = null
    private var response: Response? = null
    private var stream: InputStream? = null
    private var responseUri: Uri? = null
    private var headers: Map<String, List<String>> = emptyMap()

    private var position = 0L
    private var end = C.LENGTH_UNSET.toLong()
    private var total = C.LENGTH_UNSET.toLong()
    private var chunkRemaining = 0L
    private var firstChunk = true
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) position + dataSpec.length else C.LENGTH_UNSET.toLong()
        total = C.LENGTH_UNSET.toLong()
        firstChunk = true
        transferInitializing(dataSpec)
        openChunk()
        if (end == C.LENGTH_UNSET.toLong() && total != C.LENGTH_UNSET.toLong()) end = total
        opened = true
        transferStarted(dataSpec)
        return if (end == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else (end - position).coerceAtLeast(0L)
    }

    private fun openChunk() {
        closeChunk()
        val base = spec ?: error("not open")
        val targetChunk = if (firstChunk) initialChunkSize else chunkSize
        firstChunk = false
        val len = if (end != C.LENGTH_UNSET.toLong()) minOf(targetChunk, (end - position).coerceAtLeast(1L)) else targetChunk

        val req = Request.Builder()
            .url(base.uri.toString())
            .header("User-Agent", DownloaderImpl.UA)
            .header("Range", "bytes=$position-${position + len - 1}")
            .build()

        val call = client.newCall(req)
        activeCall = call
        val res = call.execute()
        if (res.code == 416) {
            res.close()
            activeCall = null
            chunkRemaining = 0L
            end = position
            return
        }
        if (res.code != 206 && res.code != 200) {
            val code = res.code
            res.close()
            activeCall = null
            throw IOException("HTTP $code")
        }

        response = res
        responseUri = Uri.parse(res.request.url.toString())
        headers = res.headers.toMultimap()
        val body = res.body ?: throw IOException("Empty response body")
        stream = body.byteStream()

        if (total == C.LENGTH_UNSET.toLong()) {
            val contentRange = res.header("Content-Range")
            val parsedTotal = contentRange?.substringAfterLast('/')?.toLongOrNull()
                ?: if (res.code == 200) body.contentLength().takeIf { it >= 0L } else null
            if (parsedTotal != null) total = parsedTotal
        }
        val bodyLen = body.contentLength()
        chunkRemaining = if (bodyLen >= 0L) bodyLen else len
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        var freshChunk = false
        while (true) {
            if (end != C.LENGTH_UNSET.toLong() && position >= end) return C.RESULT_END_OF_INPUT
            if (chunkRemaining <= 0L) {
                if (total == C.LENGTH_UNSET.toLong() || (end != C.LENGTH_UNSET.toLong() && position >= end)) {
                    return C.RESULT_END_OF_INPUT
                }
                openChunk()
                freshChunk = true
                if (chunkRemaining <= 0L) return C.RESULT_END_OF_INPUT
            }
            val input = stream ?: return C.RESULT_END_OF_INPUT
            val toRead = minOf(length.toLong(), chunkRemaining).toInt()
            val n = input.read(buffer, offset, toRead)
            if (n < 0) {
                if (total == C.LENGTH_UNSET.toLong() || freshChunk) return C.RESULT_END_OF_INPUT
                chunkRemaining = 0L
                continue
            }
            position += n
            chunkRemaining -= n
            bytesTransferred(n)
            return n
        }
    }

    private fun closeChunk() {
        runCatching { stream?.close() }
        runCatching { response?.close() }
        activeCall?.cancel()
        stream = null
        response = null
        activeCall = null
    }

    override fun getUri(): Uri? = responseUri ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun close() {
        try {
            closeChunk()
        } finally {
            spec?.let { if (opened) transferEnded() }
            opened = false
            spec = null
            responseUri = null
            headers = emptyMap()
            end = C.LENGTH_UNSET.toLong()
            total = C.LENGTH_UNSET.toLong()
            chunkRemaining = 0L
        }
    }
}
