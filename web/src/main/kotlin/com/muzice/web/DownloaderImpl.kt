package com.muzice.web

import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.util.concurrent.TimeUnit

class DownloaderImpl private constructor() : Downloader() {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url())
        request.headers().forEach { (name, values) ->
            values.drop(1).forEach { v -> builder.addHeader(name, v) }
            if (values.isNotEmpty()) builder.header(name, values.first())
        }
        if (!request.headers().containsKey("User-Agent")) {
            builder.header("User-Agent", UA)
        }
        if (!request.headers().containsKey("Accept-Language")) {
            builder.header("Accept-Language", "en-US,en;q=0.9")
        }
        if (!request.headers().containsKey("Cookie")) {
            builder.header("Cookie", "SOCS=CAI")
        }
        when (request.httpMethod().lowercase()) {
            "get" -> builder.get()
            "head" -> builder.head()
            "post" -> builder.post(okhttp3.RequestBody.create(null, request.dataToSend() ?: ByteArray(0)))
            "put" -> builder.put(okhttp3.RequestBody.create(null, request.dataToSend() ?: ByteArray(0)))
            "delete" -> builder.delete()
            else -> builder.method(request.httpMethod(), request.dataToSend()?.let { okhttp3.RequestBody.create(null, it) })
        }
        client.newCall(builder.build()).execute().use { r ->
            val body = try { r.body?.string() ?: "" } catch (_: Exception) { "" }
            return Response(
                r.code,
                r.message,
                r.headers.toMultimap(),
                body,
                r.request.url.toString()
            )
        }
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        @Volatile
        private var instance: DownloaderImpl? = null
        fun get(): DownloaderImpl =
            instance ?: synchronized(this) { instance ?: DownloaderImpl().also { instance = it } }
    }
}
