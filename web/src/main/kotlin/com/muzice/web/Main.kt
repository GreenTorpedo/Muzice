package com.muzice.web

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngineEnvironment
import io.ktor.server.engine.ApplicationEngineFactory
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

const val APP_VERSION = "1.1.0"

@Serializable
data class ConfigDto(
    val clientId: String,
    val appName: String = "Muzice",
    val version: String = APP_VERSION,
    val ffmpeg: Boolean = false,
    val ytdlp: Boolean = false,
    val desktop: Boolean = false
)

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
    val q: String = "",
    val tracks: List<Track> = emptyList()
)

object StreamCache {
    private const val MAX = 120
    private const val TTL_MS = 4L * 60 * 60 * 1000   // googlevideo URLs live ~6h
    private val map = LinkedHashMap<String, Pair<Long, YT.Resolved>>(16, 0.75f, true)

    @Synchronized
    fun get(key: String): YT.Resolved? {
        val (at, value) = map[key] ?: return null
        if (System.currentTimeMillis() - at > TTL_MS) {
            map.remove(key)
            return null
        }
        return value
    }

    @Synchronized
    fun remove(key: String) {
        map.remove(key)
    }

    @Synchronized
    fun put(key: String, value: YT.Resolved) {
        map[key] = System.currentTimeMillis() to value
        while (map.size > MAX) {
            val it = map.entries.iterator()
            it.next()
            it.remove()
        }
    }
}

/** The built-in extractor resolves in ~2s; yt-dlp is slower to start, so it is the fallback. */
suspend fun resolveAny(url: String): YT.Resolved = withContext(Dispatchers.IO) {
    try {
        YT.resolve(url)
    } catch (e: Exception) {
        YtDlp.resolve(url) ?: throw e
    }
}

suspend fun resolveCached(url: String): YT.Resolved =
    StreamCache.get(url) ?: resolveAny(url).also { StreamCache.put(url, it) }

fun readClientId(): String {
    System.getenv("MUZICE_GOOGLE_CLIENT_ID")?.let { if (it.isNotBlank()) return it }
    for (root in AppHome.roots) {
        for (name in listOf("muzice.properties", "local.properties")) {
            val f = File(root, name)
            if (!f.isFile) continue
            val line = f.readLines().firstOrNull { it.startsWith("muziceGoogleClientId=") }
            line?.substringAfter('=')?.trim()?.let { if (it.isNotBlank()) return it }
        }
    }
    return ""
}

private val log = org.slf4j.LoggerFactory.getLogger("muzice")

/**
 * Ktor's Netty engine aborts a response after 10s of stalled socket writes. Playlist
 * ZIPs convert tracks while the response is open, so that default is far too short.
 */
object MuziceNetty : ApplicationEngineFactory<NettyApplicationEngine, NettyApplicationEngine.Configuration> {
    override fun create(
        environment: ApplicationEngineEnvironment,
        configure: NettyApplicationEngine.Configuration.() -> Unit
    ): NettyApplicationEngine = NettyApplicationEngine(environment) {
        configure()
        responseWriteTimeoutSeconds = 1800
    }
}

/** RFC 6266: an ASCII fallback plus the real UTF-8 name, so non-Latin titles survive. */
fun attachmentHeader(name: String): String {
    val ascii = name.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }.joinToString("")
    val encoded = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    return "attachment; filename=\"$ascii\"; filename*=UTF-8''$encoded"
}

private fun parseRange(header: String?): Pair<Long, Long?>? {
    val m = Regex("bytes=(\\d+)-(\\d*)").matchEntire(header?.trim() ?: return null) ?: return null
    return m.groupValues[1].toLong() to m.groupValues[2].toLongOrNull()
}

/** A client that seeks or closes mid-response is normal, not an error worth a stack trace. */
private inline fun ignoringDisconnect(block: () -> Unit) {
    try {
        block()
    } catch (e: IOException) {
        log.debug("client went away: ${e.message}")
    }
}

/**
 * Proxies the audio stream for the <audio> element. A bounded client range is
 * answered with one bounded upstream range; an open-ended one (`bytes=0-`, what
 * browsers send) is answered with the first chunk as a 206, and the browser asks
 * for the rest as it plays. Returns false, without responding, if upstream refuses.
 */
private suspend fun ApplicationCall.proxyAudio(resolved: YT.Resolved): Boolean {
    val range = parseRange(request.headers[HttpHeaders.Range])
    val start = range?.first ?: 0L
    val first = try {
        withContext(Dispatchers.IO) { Upstream.open(resolved.streamUrl, start, range?.second) }
    } catch (e: Upstream.HttpError) {
        log.warn("upstream ${e.code} for ${resolved.track.videoId}")
        return false
    }
    val ct = runCatching { ContentType.parse(resolved.mimeType ?: first.header("Content-Type") ?: "audio/mp4") }
        .getOrDefault(ContentType.parse("audio/mp4"))
    response.header(HttpHeaders.AcceptRanges, "bytes")
    response.header(HttpHeaders.CacheControl, "no-store")
    if (range != null && first.code == 206) {
        first.header(HttpHeaders.ContentRange)?.let { response.header(HttpHeaders.ContentRange, it) }
        val len = first.body?.contentLength()?.takeIf { it >= 0 }
        respondOutputStream(ct, HttpStatusCode.PartialContent, len) {
            ignoringDisconnect { first.use { it.body!!.byteStream().copyTo(this) } }
        }
    } else {
        val total = Upstream.totalOf(first)
        val len = if (first.code == 200) total else total?.minus(start)
        respondOutputStream(ct, HttpStatusCode.OK, len) {
            ignoringDisconnect { Upstream.copy(resolved.streamUrl, this, start, null, first) }
        }
    }
    return true
}

/**
 * googlevideo URLs expire and get rate-limited. A cached one that fails is dropped
 * and the track re-resolved once, instead of staying broken for the cache lifetime.
 */
private suspend fun ApplicationCall.serveStream(key: String): Boolean {
    val cached = StreamCache.get(key)
    val first = cached ?: resolveAny(key).also { StreamCache.put(key, it) }
    if (proxyAudio(first)) return true
    StreamCache.remove(key)
    if (cached == null) return false
    val fresh = resolveAny(key).also { StreamCache.put(key, it) }
    return proxyAudio(fresh)
}

private fun friendly(e: Throwable): String {
    val msg = e.message.orEmpty()
    return when {
        e is Upstream.HttpError -> "YouTube refused the stream (HTTP ${e.code}). Try again in a minute."
        msg.contains("sign in", true) || msg.contains("age", true) && msg.contains("restrict", true) ->
            "This video is age-restricted or needs sign-in, so it can't be fetched."
        msg.contains("unavailable", true) || msg.contains("private", true) -> "This video is unavailable."
        msg.isBlank() -> e.javaClass.simpleName
        else -> msg.take(200)
    }
}

fun Application.module() {
    Pipeline.cleanTemp()
    install(AutoHeadResponse)
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
    }

    // The desktop window keeps a persistent browser profile; without revalidation it
    // would keep running an old app.js after the app is updated.
    intercept(ApplicationCallPipeline.Plugins) {
        if (!call.request.path().startsWith("/api/")) {
            call.response.header(HttpHeaders.CacheControl, "no-cache")
        }
    }

    routing {
        staticResources("/", "static")

        get("/api/config") {
            call.respond(
                ConfigDto(
                    clientId = readClientId(),
                    ffmpeg = ffmpegPath != null,
                    ytdlp = YtDlp.path != null,
                    desktop = desktopMode
                )
            )
        }

        if (desktopMode) {
            post("/api/desktop/ping") {
                DesktopShell.ping(call.request.queryParameters["id"].orEmpty())
                call.respond(HttpStatusCode.NoContent)
            }
            post("/api/desktop/closed") {
                DesktopShell.windowClosed(call.request.queryParameters["id"].orEmpty())
                call.respond(HttpStatusCode.NoContent)
            }
        }

        get("/api/suggestions") {
            val q = call.request.queryParameters["q"].orEmpty()
            call.respond(SuggestionsDto(items = if (q.isBlank()) emptyList() else YT.suggestions(q)))
        }

        get("/api/search") {
            val q = call.request.queryParameters["q"].orEmpty().trim()
            val filter = when (call.request.queryParameters["filter"]) {
                "videos" -> YT.SearchFilter.VIDEOS
                "playlists" -> YT.SearchFilter.PLAYLISTS
                else -> YT.SearchFilter.SONGS
            }
            if (q.isEmpty()) {
                call.respond(HttpStatusCode.BadRequest, "Empty query")
                return@get
            }
            try {
                call.respond(YT.search(q, filter))
            } catch (e: Exception) {
                log.error("search failed q=$q", e)
                call.respond(HttpStatusCode.BadGateway, friendly(e))
            }
        }

        get("/api/trending") {
            call.respond(TracksDto(tracks = YT.recommended()))
        }

        get("/api/playlist") {
            val url = call.request.queryParameters["url"].orEmpty().trim()
            if (!url.contains("list=")) {
                call.respond(HttpStatusCode.BadRequest, "That doesn't look like a playlist link (it needs a list=… part).")
                return@get
            }
            try {
                call.respond(YT.playlist(url))
            } catch (e: Exception) {
                log.error("playlist failed url=$url", e)
                call.respond(HttpStatusCode.BadGateway, friendly(e))
            }
        }

        get("/api/resolve") {
            val url = call.request.queryParameters["url"].orEmpty()
            try {
                val r = resolveCached(url)
                val proxyUrl = "/api/stream?key=" + java.net.URLEncoder.encode(url, "UTF-8")
                call.respond(ResolveDto(proxyUrl = proxyUrl, mimeType = r.mimeType, track = r.track))
            } catch (e: Exception) {
                log.warn("resolve failed url=$url: ${e.message}")
                call.respond(HttpStatusCode.BadGateway, friendly(e))
            }
        }

        get("/api/stream") {
            val key = call.request.queryParameters["key"].orEmpty()
            try {
                if (!call.serveStream(key)) {
                    call.respond(HttpStatusCode.BadGateway, "YouTube refused this stream — try again shortly.")
                }
            } catch (e: IOException) {
                // Usually the player seeking or skipping mid-response; respond if we still can.
                log.debug("stream closed key=$key: ${e.message}")
                runCatching { call.respond(HttpStatusCode.BadGateway, friendly(e)) }
            } catch (e: Exception) {
                log.warn("stream failed key=$key: ${e.message}")
                runCatching { call.respond(HttpStatusCode.BadGateway, friendly(e)) }
            }
        }

        get("/api/download") {
            val url = call.request.queryParameters["url"].orEmpty()
            if (url.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, "Missing url")
                return@get
            }
            val format = Pipeline.normalizeFormat(call.request.queryParameters["format"])
            val q = Pipeline.normalizeQuality(call.request.queryParameters["q"], format)
            val produced = try {
                Pipeline.produce(url, format, q)
            } catch (e: Exception) {
                log.error("download failed url=$url format=$format", e)
                call.respond(HttpStatusCode.BadGateway, friendly(e))
                return@get
            }
            try {
                call.response.header(HttpHeaders.ContentDisposition, attachmentHeader(produced.name))
                call.respondOutputStream(ContentType.parse(produced.mime), HttpStatusCode.OK, produced.file.length()) {
                    ignoringDisconnect { produced.file.inputStream().use { it.copyTo(this) } }
                }
            } finally {
                produced.dispose()
            }
        }

        post("/api/playlist/zip") {
            call.respondZip(call.receive<ZipRequest>())
        }

        // Two-step variant so the browser can save the ZIP natively (straight to disk)
        // instead of holding hundreds of MB in memory: register, then GET by id.
        post("/api/playlist/zip-job") {
            val id = ZipJobs.add(call.receive<ZipRequest>())
            call.respond(mapOf("id" to id))
        }

        get("/api/playlist/zip") {
            val req = ZipJobs.get(call.request.queryParameters["id"].orEmpty())
            if (req == null) {
                call.respond(HttpStatusCode.NotFound, "This download link has expired — start it again.")
                return@get
            }
            call.respondZip(req)
        }
    }
}

object ZipJobs {
    private const val TTL_MS = 60 * 60_000L
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, ZipRequest>>()

    fun add(req: ZipRequest): String {
        val now = System.currentTimeMillis()
        jobs.entries.removeIf { now - it.value.first > TTL_MS }
        return java.util.UUID.randomUUID().toString().also { jobs[it] = now to req }
    }

    fun get(id: String): ZipRequest? = jobs[id]?.second
}

private suspend fun ApplicationCall.respondZip(req: ZipRequest) {
    val format = Pipeline.normalizeFormat(req.format)
    val q = Pipeline.normalizeQuality(req.q, format)
    if (ffmpegPath == null && format != "m4a" && format != "opus") {
        respond(HttpStatusCode.BadRequest, "${format.uppercase()} needs FFmpeg")
        return
    }
    val tracks = req.tracks.distinctBy { it.url }.take(200)
    if (tracks.isEmpty()) {
        respond(HttpStatusCode.BadRequest, "Playlist has no tracks")
        return
    }
    val base = sanitizeBase(req.title)
    response.header(HttpHeaders.ContentDisposition, attachmentHeader("$base.zip"))
    response.header("X-Muzice-Tracks", tracks.size.toString())
    respondOutputStream(ContentType.Application.Zip, HttpStatusCode.OK) {
        val zos = ZipOutputStream(this)
        zos.setLevel(Deflater.NO_COMPRESSION)   // audio is already compressed
        val produced = ConcurrentLinkedQueue<Produced>()
        val failures = mutableListOf<String>()
        try {
            coroutineScope {
                // Convert a few tracks ahead while earlier ones are written,
                // keeping the archive in playlist order.
                val sem = Semaphore(3)
                val jobs = tracks.map { t ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            runCatching { Pipeline.produce(t.url, format, q).also { produced += it } }
                        }
                    }
                }
                jobs.forEachIndexed { i, job ->
                    val num = String.format("%03d", i + 1)
                    job.await()
                        .onSuccess { p ->
                            zos.putNextEntry(ZipEntry("$num - ${p.name}"))
                            p.file.inputStream().use { it.copyTo(zos) }
                            zos.closeEntry()
                            p.dispose()
                        }
                        .onFailure { e ->
                            log.warn("zip track failed ${tracks[i].url}: ${e.message}")
                            failures += "$num - ${tracks[i].title} — ${friendly(e)}"
                        }
                }
            }
            if (failures.isNotEmpty()) {
                zos.putNextEntry(ZipEntry("_download-report.txt"))
                zos.write(
                    ("Muzice could not download ${failures.size} of ${tracks.size} tracks.\r\n\r\n" +
                        failures.joinToString("\r\n")).toByteArray()
                )
                zos.closeEntry()
            }
            zos.finish()
            zos.flush()
        } catch (e: IOException) {
            log.info("zip download aborted by the client")
        } finally {
            produced.forEach { it.dispose() }
        }
    }
}

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(MuziceNetty, port = port, host = "0.0.0.0") {
        module()
    }.start(wait = true)
}
