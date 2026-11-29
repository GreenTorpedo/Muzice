package com.muzice.app.data.extractor

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.util.concurrent.TimeUnit

class DownloaderImpl private constructor() : Downloader() {

    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url())
        request.headers().forEach { (name, values) ->
            if (values.isNotEmpty()) builder.header(name, values.first())
            values.drop(1).forEach { v -> builder.addHeader(name, v) }
        }
        if (!request.headers().containsKey("User-Agent")) builder.header("User-Agent", UA)
        if (!request.headers().containsKey("Accept-Language")) builder.header("Accept-Language", "en-US,en;q=0.9")
        // Skips the EU cookie-consent interstitial that otherwise replaces search results.
        if (!request.headers().containsKey("Cookie")) builder.header("Cookie", "SOCS=CAI")
        val body = request.dataToSend()
        when (request.httpMethod().uppercase()) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            else -> builder.method(request.httpMethod(), (body ?: ByteArray(0)).toRequestBody())
        }
        http.newCall(builder.build()).execute().use { r ->
            val text = runCatching { r.body?.string() }.getOrNull().orEmpty()
            return Response(r.code, r.message, r.headers.toMultimap(), text, r.request.url.toString())
        }
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0 Safari/537.36"

        /** One client for the extractor, streaming and downloads, sharing a warm HTTP/2 connection pool. */
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(10, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        @Volatile
        private var instance: DownloaderImpl? = null
        fun get(): DownloaderImpl =
            instance ?: synchronized(this) { instance ?: DownloaderImpl().also { instance = it } }
    }
}
