package com.muzice.web

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Optional download engine. yt-dlp is patched for YouTube changes far more often than
 * the bundled extractor, so when a binary is present it is tried first for downloads
 * (with the built-in engine as fallback) and used as the fallback for playback.
 */
object YtDlp {

    val path: String? by lazy { AppHome.locate("MUZICE_YTDLP", "yt-dlp", "yt-dlp") }

    private val utf8Env = mapOf("PYTHONIOENCODING" to "utf-8", "PYTHONUTF8" to "1")

    fun version(): String? = path?.let { bin ->
        val (code, out) = runProcess(listOf(bin, "--version"), 1, utf8Env)
        out.lineSequence().firstOrNull()?.trim()?.takeIf { code == 0 && it.isNotBlank() }
    }

    fun resolve(url: String): YT.Resolved? {
        val bin = path ?: return null
        val (code, out) = runProcess(
            listOf(
                bin, "--no-warnings", "--no-playlist", "--skip-download", "--dump-single-json",
                "-f", "bestaudio[ext=m4a]/bestaudio/best", url
            ),
            timeoutMinutes = 2, env = utf8Env
        )
        if (code != 0) return null
        val json = out.lineSequence().firstOrNull { it.trimStart().startsWith("{") } ?: return null
        val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        fun str(key: String) = obj[key]?.jsonPrimitive?.contentOrNull
        val id = str("id").orEmpty().ifBlank { return null }
        val direct = str("url")?.takeIf { it.startsWith("http") } ?: return null
        return YT.Resolved(
            streamUrl = direct,
            mimeType = if (str("ext") == "webm") "audio/webm" else "audio/mp4",
            opusUrl = null,
            track = Track(
                videoId = id,
                url = "https://www.youtube.com/watch?v=$id",
                title = str("track") ?: str("title").orEmpty(),
                uploader = str("artist") ?: str("uploader") ?: str("channel").orEmpty(),
                durationSec = str("duration")?.toDoubleOrNull()?.toLong() ?: 0L,
                thumbUrl = str("thumbnail").orEmpty()
            )
        )
    }

    fun download(url: String, format: String, q: String): Produced {
        val bin = path ?: error("yt-dlp is not available")
        val ff = ffmpegPath
        val dir = Pipeline.workDir()
        try {
            val args = mutableListOf(
                bin, "--no-warnings", "--no-progress", "--no-playlist", "--no-mtime",
                "--print", "before_dl:%(title)s",
                "--no-simulate",
                "-o", File(dir, "audio.%(ext)s").absolutePath
            )
            if (ff != null) {
                val selector = when (format) {
                    "m4a" -> "bestaudio[ext=m4a]/bestaudio/best"
                    "opus" -> "bestaudio[acodec=opus]/bestaudio/best"
                    else -> "bestaudio/best"
                }
                args += listOf("-f", selector, "-x", "--audio-format", format, "--ffmpeg-location", ff)
                if (q.isNotBlank()) args += listOf("--audio-quality", "${q}K")
                args += listOf("--embed-metadata", "--parse-metadata", "%(artist,uploader)s:%(meta_artist)s")
                if (format == "mp3" || format == "m4a") {
                    args += listOf("--embed-thumbnail", "--convert-thumbnails", "jpg")
                }
            } else {
                args += listOf("-f", if (format == "opus") "bestaudio[ext=webm]/bestaudio" else "bestaudio[ext=m4a]/bestaudio")
            }
            args += url

            val (code, out) = runProcess(args, timeoutMinutes = 20, env = utf8Env)
            if (code != 0) error("yt-dlp exit $code: ${out.lines().lastOrNull { it.isNotBlank() }.orEmpty().take(200)}")
            val file = dir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("audio.") && it.extension !in setOf("jpg", "webp", "png", "part") }
                ?.maxByOrNull { it.length() }
                ?.takeIf { it.length() > 0 }
                ?: error("yt-dlp produced no audio")
            val title = out.lineSequence().map { it.trim() }
                .firstOrNull { it.isNotBlank() && !it.startsWith("[") && !it.startsWith("ERROR") }
                ?: "audio"
            return Produced(file, "${sanitizeBase(title)}.${file.extension}", Pipeline.mimeFor(file.extension))
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }
}
