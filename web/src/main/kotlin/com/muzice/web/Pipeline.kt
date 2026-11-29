package com.muzice.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

private val log = org.slf4j.LoggerFactory.getLogger("muzice")

/**
 * Directories the app's bundled tools may live in: the packaged app root
 * (`-Dmuzice.home`), the working directory, and the folders around the jar.
 */
object AppHome {
    val roots: List<File> by lazy {
        val jarDir = runCatching {
            File(AppHome::class.java.protectionDomain.codeSource.location.toURI()).parentFile
        }.getOrNull()
        listOfNotNull(
            System.getProperty("muzice.home")?.takeIf { it.isNotBlank() }?.let(::File),
            File("").absoluteFile,
            jarDir,
            jarDir?.parentFile,
            jarDir?.parentFile?.parentFile
        ).distinctBy { it.absolutePath }
    }

    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    /** Finds a tool by env override, then `tools/<dir>/` beside the app, then PATH. */
    fun locate(envVar: String, dir: String, name: String): String? {
        System.getenv(envVar)?.let { if (it.isNotBlank() && File(it).isFile) return it }
        val exe = if (isWindows) "$name.exe" else name
        for (root in roots) {
            for (rel in listOf("tools/$dir/$exe", "tools/$exe", exe)) {
                val f = File(root, rel)
                if (f.isFile) return f.absolutePath
            }
        }
        System.getenv("PATH")?.split(File.pathSeparator)?.forEach { d ->
            if (d.isNotBlank()) File(d, exe).takeIf { it.isFile }?.let { return it.absolutePath }
        }
        return null
    }
}

val ffmpegPath: String? by lazy { AppHome.locate("MUZICE_FFMPEG", "ffmpeg", "ffmpeg") }

fun sanitizeBase(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimEnd('.').take(120).ifBlank { "audio" }

/** "Daft Punk - Topic" is YouTube's auto-generated channel name; the artist is "Daft Punk". */
fun cleanArtist(uploader: String): String = uploader.removeSuffix(" - Topic").trim()

/** A finished audio file ready to hand to the client. */
data class Produced(val file: File, val name: String, val mime: String) {
    fun dispose() {
        file.parentFile?.takeIf { it.parentFile == Pipeline.tmpRoot }?.deleteRecursively() ?: file.delete()
    }
}

object Pipeline {
    val FORMATS = listOf("mp3", "m4a", "opus", "wav")

    val tmpRoot: File = File(System.getProperty("java.io.tmpdir"), "muzice").apply { mkdirs() }

    /** Removes work directories left behind by a previous run that was killed. */
    fun cleanTemp() {
        tmpRoot.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }

    fun workDir(): File = Files.createTempDirectory(tmpRoot.toPath(), "job").toFile()

    fun normalizeFormat(raw: String?): String = raw?.lowercase()?.takeIf { it in FORMATS } ?: "m4a"

    /** Blank means "original quality" for M4A/OPUS; MP3 always needs a rate. */
    fun normalizeQuality(raw: String?, format: String): String {
        val q = raw.orEmpty().filter { it.isDigit() }.take(3)
        return when {
            format == "wav" -> ""
            q.isBlank() -> if (format == "mp3") "192" else ""
            else -> q.toInt().coerceIn(64, 320).toString()
        }
    }

    fun extensionFor(format: String): String = when (format) {
        "mp3" -> "mp3"
        "wav" -> "wav"
        "opus" -> if (ffmpegPath != null) "opus" else "webm"
        else -> "m4a"
    }

    fun mimeFor(ext: String): String = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "opus" -> "audio/ogg"
        "webm" -> "audio/webm"
        else -> "audio/mp4"
    }

    /** Builds the requested file, preferring yt-dlp when installed and falling back
     *  to the built-in extractor (and vice versa), so one broken engine is survivable. */
    suspend fun produce(url: String, format: String, q: String): Produced = withContext(Dispatchers.IO) {
        if (format != "m4a" && format != "opus" && ffmpegPath == null) {
            error("${format.uppercase()} needs FFmpeg. Put ffmpeg.exe in tools/ffmpeg/ or set MUZICE_FFMPEG.")
        }
        if (YtDlp.path != null) {
            try {
                return@withContext YtDlp.download(url, format, q)
            } catch (e: Exception) {
                log.warn("yt-dlp failed for $url, using the built-in extractor: ${e.message}")
            }
        }
        produceBuiltIn(url, format, q)
    }

    private suspend fun produceBuiltIn(url: String, format: String, q: String): Produced {
        val dir = workDir()
        try {
            val (resolved, src) = fetchSource(url, format, dir)
            val title = resolved.track.title.ifBlank { "audio" }
            val artist = cleanArtist(resolved.track.uploader)
            val ext = extensionFor(format)
            val name = "${sanitizeBase(title)}.$ext"
            val ff = ffmpegPath
            if (ff == null) {
                // No FFmpeg: hand over the source untouched, named for its real container.
                val srcExt = src.extension
                val out = File(dir, "out.$srcExt")
                src.renameTo(out)
                return Produced(out, "${sanitizeBase(title)}.$srcExt", mimeFor(srcExt))
            }
            val out = File(dir, "out.$ext")
            val cover = if (format != "wav") fetchCover(resolved.track.videoId, dir) else null
            val copyAudio = q.isBlank() && (
                (format == "m4a" && src.extension == "m4a") || (format == "opus" && src.extension == "webm")
            )
            val ok = transcode(ff, src, cover, out, format, q, copyAudio, title, artist) ||
                (cover != null && transcode(ff, src, null, out, format, q, copyAudio, title, artist))
            if (!ok) error("FFmpeg could not convert this track to ${format.uppercase()}")
            src.delete()
            cover?.delete()
            return Produced(out, name, mimeFor(ext))
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Downloads the source stream, re-resolving once if a cached URL has expired. */
    private suspend fun fetchSource(url: String, format: String, dir: File): Pair<YT.Resolved, File> {
        suspend fun attempt(fresh: Boolean): Pair<YT.Resolved, File> {
            if (fresh) StreamCache.remove(url)
            val r = StreamCache.get(url) ?: resolveAny(url).also { StreamCache.put(url, it) }
            val useOpus = format == "opus" && r.opusUrl != null
            val webm = useOpus || r.mimeType.orEmpty().contains("webm")
            val src = File(dir, if (webm) "src.webm" else "src.m4a")
            Upstream.download(if (useOpus) r.opusUrl!! else r.streamUrl, src)
            if (src.length() == 0L) error("The stream was empty")
            return r to src
        }
        return try {
            attempt(fresh = false)
        } catch (e: Upstream.HttpError) {
            log.info("stream URL refused (${e.code}) for $url, re-resolving")
            attempt(fresh = true)
        }
    }

    /** YouTube Music art is square art letterboxed into 16:9; a centre crop recovers it. */
    private fun fetchCover(videoId: String, dir: File): File? {
        if (videoId.isBlank()) return null
        for (size in listOf("maxresdefault", "hqdefault")) {
            val f = File(dir, "cover.jpg")
            val ok = runCatching {
                val req = okhttp3.Request.Builder().url("https://i.ytimg.com/vi/$videoId/$size.jpg").build()
                DownloaderImpl.http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use false
                    f.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }
                    f.length() > 2000
                }
            }.getOrDefault(false)
            if (ok) return f
        }
        return null
    }

    private fun transcode(
        ff: String, src: File, cover: File?, out: File, format: String, q: String,
        copyAudio: Boolean, title: String, artist: String
    ): Boolean {
        val args = mutableListOf(ff, "-y", "-hide_banner", "-loglevel", "error", "-i", src.absolutePath)
        // Ogg can't carry a picture stream; Opus cover art goes in a METADATA_BLOCK_PICTURE tag instead.
        val opusCover = if (format == "opus" && cover != null) opusPictureMetadata(ff, cover) else null
        if (opusCover != null) {
            args += listOf("-f", "ffmetadata", "-i", opusCover.absolutePath, "-map_metadata", "1")
        } else if (cover != null && format != "opus") {
            args += listOf("-i", cover.absolutePath)
        }
        args += listOf("-map", "0:a:0")
        if (cover != null && format != "opus") {
            args += listOf(
                "-map", "1:v:0", "-c:v", "mjpeg", "-q:v", "3",
                "-vf", "crop='min(iw,ih)':'min(iw,ih)',scale='min(720,iw)':-2",
                "-disposition:v:0", "attached_pic"
            )
        } else {
            args += "-vn"
        }
        when {
            copyAudio -> args += listOf("-c:a", "copy")
            format == "mp3" -> args += listOf("-c:a", "libmp3lame", "-b:a", "${q.ifBlank { "192" }}k")
            format == "m4a" -> args += listOf("-c:a", "aac", "-b:a", "${q.ifBlank { "192" }}k")
            format == "opus" -> args += listOf("-c:a", "libopus", "-b:a", "${q.ifBlank { "160" }}k")
            format == "wav" -> args += listOf("-c:a", "pcm_s16le")
        }
        args += listOf("-metadata", "title=$title", "-metadata", "artist=$artist")
        when (format) {
            "mp3" -> args += listOf("-id3v2_version", "3", "-f", "mp3")
            "m4a" -> args += listOf("-movflags", "+faststart", "-f", "ipod")
            "opus" -> args += listOf("-f", "ogg")
            "wav" -> args += listOf("-f", "wav")
        }
        args += out.absolutePath
        val (code, err) = runProcess(args, timeoutMinutes = 20)
        opusCover?.delete()
        if (code != 0 || !out.isFile || out.length() == 0L) {
            log.warn("ffmpeg failed ($format, exit $code): ${err.takeLast(400)}")
            out.delete()
            return false
        }
        return true
    }

    /**
     * Crops the cover square and wraps it as a FLAC picture block (front cover), the
     * format Opus players read from METADATA_BLOCK_PICTURE. It is far too long for a
     * command line, so it goes to FFmpeg as an ffmetadata file.
     */
    private fun opusPictureMetadata(ff: String, cover: File): File? = runCatching {
        val square = File(cover.parentFile, "cover-square.jpg")
        val (code, _) = runProcess(
            listOf(
                ff, "-y", "-hide_banner", "-loglevel", "error", "-i", cover.absolutePath,
                "-vf", "crop='min(iw,ih)':'min(iw,ih)',scale='min(720,iw)':-2", "-q:v", "3", square.absolutePath
            ),
            timeoutMinutes = 1
        )
        if (code != 0 || !square.isFile) return@runCatching null
        val jpeg = square.readBytes()
        val image = javax.imageio.ImageIO.read(square)
        square.delete()
        val mime = "image/jpeg".toByteArray()
        val block = java.io.ByteArrayOutputStream().also { b ->
            java.io.DataOutputStream(b).apply {
                writeInt(3)                       // picture type: front cover
                writeInt(mime.size); write(mime)
                writeInt(0)                       // empty description
                writeInt(image?.width ?: 0); writeInt(image?.height ?: 0)
                writeInt(24); writeInt(0)         // colour depth, palette size
                writeInt(jpeg.size); write(jpeg)
            }
        }.toByteArray()
        // Of ffmetadata's special characters, base64 can only contain '=' (padding).
        val value = java.util.Base64.getEncoder().encodeToString(block).replace("=", "\\=")
        File(cover.parentFile, "cover-meta.txt").apply {
            writeText(";FFMETADATA1\nMETADATA_BLOCK_PICTURE=$value\n")
        }
    }.onFailure { log.warn("couldn't prepare Opus cover art", it) }.getOrNull()
}

/**
 * Runs a process to completion, draining stdout and stderr concurrently. A child
 * whose output pipe is never read blocks once the OS buffer fills, which is how
 * downloads used to stall until their 15-minute timeout.
 */
fun runProcess(
    args: List<String>,
    timeoutMinutes: Long,
    env: Map<String, String> = emptyMap()
): Pair<Int, String> {
    val pb = ProcessBuilder(args).redirectErrorStream(true)
    pb.environment().putAll(env)
    val proc = pb.start()
    val output = StringBuilder()
    val reader = Thread {
        runCatching {
            proc.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                synchronized(output) { if (output.length < 64_000) output.appendLine(line) }
            }
        }
    }.apply { isDaemon = true; start() }
    if (!proc.waitFor(timeoutMinutes, TimeUnit.MINUTES)) {
        proc.destroyForcibly()
        return -1 to "timed out"
    }
    reader.join(2000)
    return proc.exitValue() to synchronized(output) { output.toString() }
}
