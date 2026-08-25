package com.muzice.web

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.resources
import io.ktor.server.http.content.static
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.LinkedHashMap
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Serializable
data class ConfigDto(val clientId: String, val appName: String = "Muzice", val ffmpeg: Boolean = false)

@Serializable
data class SuggestionsDto(val items: List<String>)

@Serializable
data class TracksDto(val tracks: List<Track>)

@Serializable
data class ResolveDto(val proxyUrl: String, val mimeType: String?, val track: Track)

@Serializable
data class ZipRequest(
    val title: String = "Muzice Playlist",
    val format: String = "m4a",
    val q: String = "320",
    val tracks: List<Track> = emptyList()
)

object StreamCache {
    private const val MAX = 80
    private val map = LinkedHashMap<String, YT.Resolved>(16, 0.75f, true)

    @Synchronized
    fun get(key: String): YT.Resolved? = map[key]

    @Synchronized
    fun put(key: String, value: YT.Resolved) {
        map[key] = value
        while (map.size > MAX) {
            val it = map.entries.iterator()
            it.next()
            it.remove()
        }
    }
}

fun readClientId(): String {
    System.getenv("MUZICE_GOOGLE_CLIENT_ID")?.let { if (it.isNotBlank()) return it }
    for (f in listOf(File("muzice.properties"), File("local.properties"))) {
        if (f.exists()) {
            val line = f.readLines().firstOrNull { it.startsWith("muziceGoogleClientId=") }
            line?.substringAfter('=')?.trim()?.let { if (it.isNotBlank()) return it }
        }
    }
    return ""
}

val ffmpegPath: String? by lazy {
    System.getenv("MUZICE_FFMPEG")?.let { if (File(it).exists()) return@lazy it }
    for (p in listOf("tools/ffmpeg/ffmpeg.exe", "tools/ffmpeg/ffmpeg", "ffmpeg/ffmpeg.exe")) {
        val f = File(p)
        if (f.exists()) return@lazy f.absolutePath
    }
    val pathEnv = System.getenv("PATH") ?: return@lazy null
    for (dir in pathEnv.split(File.pathSeparator)) {
        for (name in listOf("ffmpeg.exe", "ffmpeg")) {
            val f = File(dir, name)
            if (f.exists()) return@lazy f.absolutePath
        }
    }
    null
}

fun sanitizeBase(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "audio" }

private fun downloadTo(out: java.io.OutputStream, url: String) {
    val req = okhttp3.Request.Builder()
        .url(url)
        .header("User-Agent", DownloaderImpl.UA)
        .header("Range", "bytes=0-")
        .build()
    DownloaderImpl.http.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful && resp.code != 206) error("Upstream error ${resp.code}")
        resp.body?.byteStream()?.copyTo(out) ?: error("Empty stream")
    }
}

private fun transcodeToTemp(resolved: YT.Resolved, ffmpeg: String, format: String, q: String): File {
    val tmp = File.createTempFile("muzice_", ".audio")
    val req = okhttp3.Request.Builder()
        .url(resolved.streamUrl)
        .header("User-Agent", DownloaderImpl.UA)
        .build()
    DownloaderImpl.http.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) error("Upstream error ${resp.code}")
        resp.body?.byteStream()?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            ?: error("Empty stream")
    }
    val (codec, fmt) = if (format == "wav") "pcm_s16le" to "wav" else "libmp3lame" to "mp3"
    val proc = ProcessBuilder(
        ffmpeg, "-y", "-loglevel", "error",
        "-i", tmp.absolutePath, "-vn",
        "-c:a", codec, "-b:a", "${q}k", "-f", fmt, tmp.absolutePath + ".out"
    ).start()
    Thread { runCatching { proc.errorStream.readBytes() } }.apply { isDaemon = true; start() }
    proc.waitFor()
    if (proc.exitValue() != 0) {
        tmp.delete()
        error("Transcode failed ($format)")
    }
    tmp.delete()
    return File(tmp.absolutePath + ".out")
}

private suspend fun writeTrackTo(out: java.io.OutputStream, url: String, format: String, q: String) {
    val resolved = StreamCache.get(url) ?: YT.resolve(url).also { StreamCache.put(url, it) }
    when (format) {
        "opus" -> {
            val opusUrl = resolved.opusUrl ?: error("Opus stream unavailable")
            downloadTo(out, opusUrl)
        }
        "mp3", "wav" -> {
            val ff = ffmpegPath ?: error("FFmpeg not available")
            val out_file = transcodeToTemp(resolved, ff, format, q)
            out_file.inputStream().use { it.copyTo(out) }
            out_file.delete()
        }
        else -> downloadTo(out, resolved.streamUrl)
    }
}

private suspend fun ApplicationCall.proxyUrl(
    streamUrl: String,
    mime: String,
    attachment: String?,
    upstream: okhttp3.Response
) {
    val ct = runCatching { ContentType.parse(mime) }.getOrDefault(ContentType.parse("audio/mp4"))
    upstream.header(HttpHeaders.ContentRange)?.let { response.header(HttpHeaders.ContentRange, it) }
    response.header(HttpHeaders.AcceptRanges, "bytes")
    upstream.header(HttpHeaders.ContentLength)?.let { response.header(HttpHeaders.ContentLength, it) }
    attachment?.let { response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"$it\"") }
    respondOutputStream(
        ct,
        if (upstream.code == 206) HttpStatusCode.PartialContent else HttpStatusCode.OK
    ) {
        upstream.body?.byteStream()?.copyTo(this)
    }
}

private suspend fun ApplicationCall.proxyAudio(
    resolved: YT.Resolved,
    attachmentName: String?
) {
    val clientRange = request.headers["Range"]
    val rb = okhttp3.Request.Builder()
        .url(resolved.streamUrl)
        .header("User-Agent", DownloaderImpl.UA)
        .header("Accept-Language", "en-US,en;q=0.9")
    rb.header("Range", clientRange ?: "bytes=0-")

    DownloaderImpl.http.newCall(rb.build()).execute().use { resp ->
        if (!resp.isSuccessful && resp.code != 206) {
            respond(HttpStatusCode.BadGateway, "Upstream error ${resp.code}")
            return
        }
        val ct = runCatching {
            ContentType.parse(resolved.mimeType ?: resp.header("Content-Type") ?: "audio/mp4")
        }.getOrDefault(ContentType.parse("audio/mp4"))
        if (clientRange != null) {
            resp.header(HttpHeaders.ContentRange)?.let { response.header(HttpHeaders.ContentRange, it) }
        }
        response.header(HttpHeaders.AcceptRanges, "bytes")
        resp.header(HttpHeaders.ContentLength)?.let { response.header(HttpHeaders.ContentLength, it) }
        attachmentName?.let { response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"$it\"") }
        respondOutputStream(
            ct,
            if (resp.code == 206 && clientRange != null) HttpStatusCode.PartialContent else HttpStatusCode.OK
        ) {
            resp.body?.byteStream()?.copyTo(this)
        }
    }
}

private suspend fun ApplicationCall.proxyTranscode(
    resolved: YT.Resolved,
    ffmpeg: String,
    format: String,
    q: String,
    attachment: String
) {
    val (codec, fmt, ct) = if (format == "wav") {
        Triple("pcm_s16le", "wav", ContentType.parse("audio/wav"))
    } else {
        Triple("libmp3lame", "mp3", ContentType.parse("audio/mpeg"))
    }
    val proc = ProcessBuilder(
        ffmpeg, "-y", "-loglevel", "error",
        "-user_agent", DownloaderImpl.UA,
        "-i", resolved.streamUrl,
        "-vn", "-c:a", codec, "-b:a", "${q}k", "-f", fmt, "pipe:1"
    ).start()
    Thread { runCatching { proc.errorStream.readBytes() } }.apply { isDaemon = true; start() }
    response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"$attachment\"")
    respondOutputStream(ct, HttpStatusCode.OK) {
        proc.inputStream.copyTo(this)
    }
    proc.waitFor()
}

fun Application.module() {
    install(AutoHeadResponse)
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
    }

    routing {
        get("/") {
            val html = this::class.java.classLoader.getResource("static/index.html")?.readText()
            if (html != null) call.respondText(html, io.ktor.http.ContentType.Text.Html)
            else call.respond(HttpStatusCode.NotFound, "index.html missing")
        }
        static {
            resources("static")
        }

        get("/api/config") {
            call.respond(ConfigDto(clientId = readClientId(), ffmpeg = ffmpegPath != null))
        }

        get("/api/suggestions") {
            val q = call.request.queryParameters["q"].orEmpty()
            call.respond(SuggestionsDto(items = YT.suggestions(q)))
        }

        get("/api/search") {
            val q = call.request.queryParameters["q"].orEmpty()
            val filter = when (call.request.queryParameters["filter"]) {
                "videos" -> YT.SearchFilter.VIDEOS
                "playlists" -> YT.SearchFilter.PLAYLISTS
                else -> YT.SearchFilter.SONGS
            }
            call.respond(YT.search(q, filter))
        }

        get("/api/trending") {
            call.respond(TracksDto(tracks = YT.recommended()))
        }

        get("/api/playlist") {
            val url = call.request.queryParameters["url"].orEmpty()
            call.respond(YT.playlist(url))
        }

        get("/api/resolve") {
            val url = call.request.queryParameters["url"].orEmpty()
            val cached = StreamCache.get(url) ?: YT.resolve(url).also { StreamCache.put(url, it) }
            val proxyUrl = "/api/stream?key=" + java.net.URLEncoder.encode(url, "UTF-8")
            call.respond(ResolveDto(proxyUrl = proxyUrl, mimeType = cached.mimeType, track = cached.track))
        }

        get("/api/stream") {
            val key = call.request.queryParameters["key"].orEmpty()
            val resolved = StreamCache.get(key) ?: YT.resolve(key).also { StreamCache.put(key, it) }
            call.proxyAudio(resolved, attachmentName = null)
        }

        post("/api/playlist/zip") {
            val req = call.receive<ZipRequest>()
            val format = req.format.lowercase().let { if (it in listOf("m4a", "mp3", "opus", "wav")) it else "m4a" }
            val q = req.q.filter { it.isDigit() }.ifBlank { "320" }.take(3)
            if (ffmpegPath == null && (format == "mp3" || format == "wav")) {
                call.respond(HttpStatusCode.BadRequest, "MP3/WAV require FFmpeg")
                return@post
            }
            if (req.tracks.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, "Playlist has no tracks")
                return@post
            }
            try {
                val base = sanitizeBase(req.title)
                val tracks = req.tracks.distinctBy { it.url }.take(100)

                kotlinx.coroutines.coroutineScope {
                    val sem = Semaphore(8)
                    tracks.map { t ->
                        async {
                            sem.withPermit {
                                runCatching {
                                    StreamCache.get(t.url) ?: YT.resolve(t.url).also { StreamCache.put(t.url, it) }
                                }
                            }
                        }
                    }.awaitAll()
                }

                call.response.header(
                    HttpHeaders.ContentDisposition,
                    "attachment; filename=\"$base.zip\""
                )
                call.respondOutputStream(ContentType.parse("application/zip"), HttpStatusCode.OK) {
                    val zos = ZipOutputStream(this)
                    zos.setLevel(Deflater.BEST_SPEED)
                    try {
                        tracks.forEachIndexed { i, t ->
                            val num = String.format("%03d", i + 1)
                            val entryName = "$num - ${sanitizeBase(t.title)}.$format"
                            try {
                                zos.putNextEntry(ZipEntry(entryName))
                                writeTrackTo(zos, t.url, format, q)
                                zos.closeEntry()
                            } catch (e: Exception) {
                                runCatching { zos.closeEntry() }
                            }
                        }
                    } finally {
                        runCatching {
                            zos.finish()
                            zos.flush()
                        }
                    }
                }
            } catch (e: Exception) {
                call.respond(HttpStatusCode.InternalServerError, "Playlist ZIP failed: ${e.message}")
            }
        }

        get("/api/download") {
            val url = call.request.queryParameters["url"].orEmpty()
            val format = (call.request.queryParameters["format"] ?: "m4a").lowercase()
            val q = (call.request.queryParameters["q"] ?: "192").filter { it.isDigit() }
                .ifBlank { "192" }.take(3)
            val resolved = StreamCache.get(url) ?: YT.resolve(url).also { StreamCache.put(url, it) }
            val base = sanitizeBase(resolved.track.title)

            when (format) {
                "opus" -> {
                    val opusUrl = resolved.opusUrl
                    if (opusUrl == null) {
                        call.respond(HttpStatusCode.BadRequest, "Opus stream unavailable for this track")
                    } else {
                        val clientRange = call.request.headers["Range"]
                        val rb = okhttp3.Request.Builder()
                            .url(opusUrl)
                            .header("User-Agent", DownloaderImpl.UA)
                        rb.header("Range", clientRange ?: "bytes=0-")
                        DownloaderImpl.http.newCall(rb.build()).execute().use { resp ->
                            if (!resp.isSuccessful && resp.code != 206) {
                                call.respond(HttpStatusCode.BadGateway, "Upstream error ${resp.code}")
                                return@use
                            }
                            val ct = runCatching { ContentType.parse("audio/webm") }
                                .getOrDefault(ContentType.parse("audio/webm"))
                            if (clientRange != null) {
                                resp.header(HttpHeaders.ContentRange)?.let {
                                    call.response.header(HttpHeaders.ContentRange, it)
                                }
                            }
                            call.response.header(HttpHeaders.AcceptRanges, "bytes")
                            resp.header(HttpHeaders.ContentLength)?.let {
                                call.response.header(HttpHeaders.ContentLength, it)
                            }
                            call.response.header(
                                HttpHeaders.ContentDisposition,
                                "attachment; filename=\"$base.webm\""
                            )
                            call.respondOutputStream(
                                ct,
                                if (resp.code == 206 && clientRange != null) HttpStatusCode.PartialContent
                                else HttpStatusCode.OK
                            ) {
                                resp.body?.byteStream()?.copyTo(this)
                            }
                        }
                    }
                }
                "mp3", "wav" -> {
                    val ff = ffmpegPath
                    if (ff == null) {
                        call.respond(
                            HttpStatusCode.BadRequest,
                            "MP3/WAV requires FFmpeg. Place ffmpeg.exe in tools/ffmpeg/ or set MUZICE_FFMPEG."
                        )
                    } else {
                        call.proxyTranscode(resolved, ff, format, q, "$base.$format")
                    }
                }
                else -> call.proxyAudio(resolved, "$base.m4a")
            }
        }
    }
}

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        module()
    }.start(wait = true)
}
