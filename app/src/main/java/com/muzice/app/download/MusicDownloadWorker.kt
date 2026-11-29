package com.muzice.app.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.muzice.app.MainActivity
import com.muzice.app.data.extractor.DownloaderImpl
import com.muzice.app.data.extractor.Upstream
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.DownloadEntry
import com.muzice.app.data.model.DownloadFormat
import com.muzice.app.data.model.DownloadState
import com.muzice.app.data.model.Track
import com.muzice.app.data.store.Stores
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

class MusicDownloadWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val notifId = (inputData.getString(KEY_VIDEO_ID) ?: id.toString()).hashCode()

    override suspend fun doWork(): Result {
        Stores.init(context)
        val store = Stores.downloads
        val track = Track(
            videoId = inputData.getString(KEY_VIDEO_ID) ?: return Result.failure(),
            url = inputData.getString(KEY_URL) ?: return Result.failure(),
            title = inputData.getString(KEY_TITLE) ?: "Unknown",
            uploader = inputData.getString(KEY_UPLOADER).orEmpty(),
            durationSec = inputData.getLong(KEY_DURATION, 0),
            thumbUrl = inputData.getString(KEY_THUMB).orEmpty()
        )
        val format = runCatching { DownloadFormat.valueOf(inputData.getString(KEY_FORMAT).orEmpty()) }
            .getOrDefault(DownloadFormat.M4A)
        fun entry(state: DownloadState, progress: Int = 0, uri: String = "", size: Long = 0, error: String = "") =
            DownloadEntry(track.videoId, track.title, track.uploader, track.thumbUrl, state, progress, format, uri, size, error, track.url, track.durationSec)

        store.update(entry(DownloadState.QUEUED))
        runCatching { setForeground(foregroundInfo(track.title, -1)) }

        val work = File(context.cacheDir, "dl-${track.videoId}-${System.nanoTime()}").apply { mkdirs() }
        return try {
            slots.withPermit {
                store.update(entry(DownloadState.DOWNLOADING))
                val saved = download(track, format, work)
                store.update(entry(DownloadState.DONE, 100, saved.first.toString(), saved.second))
                notifyDone(track.title)
            }
            Result.success()
        } catch (e: CancellationException) {
            store.update(entry(DownloadState.FAILED, error = "Cancelled"))
            throw e
        } catch (e: Exception) {
            val message = friendly(e)
            if (runAttemptCount < 2 && e !is IllegalStateException) {
                store.update(entry(DownloadState.QUEUED, error = "Retrying — $message"))
                Result.retry()
            } else {
                store.update(entry(DownloadState.FAILED, error = message))
                Result.failure()
            }
        } finally {
            work.deleteRecursively()
        }
    }

    private suspend fun download(track: Track, format: DownloadFormat, work: File): Pair<Uri, Long> {
        var resolved = YT.resolve(track.url)
        val src = File(work, "source")
        var lastTick = 0L
        val onProgress: (Long, Long?) -> Unit = { done, total ->
            val now = System.currentTimeMillis()
            if (total != null && total > 0 && now - lastTick > 400) {
                lastTick = now
                val pct = ((done * 100) / total).toInt().coerceIn(0, 99)
                Stores.downloads.progress(track.videoId, pct)
                runCatching { notificationManager().notify(notifId, notification(track.title, pct)) }
            }
        }
        fun streamFor(r: YT.Resolved) =
            (if (format == DownloadFormat.OPUS) r.opusUrl ?: r.m4aUrl else r.m4aUrl ?: r.opusUrl) ?: error("No audio stream")
        try {
            src.outputStream().buffered(256 * 1024).use { Upstream.copy(streamFor(resolved), it, onProgress) }
        } catch (e: Upstream.HttpError) {
            // A cached stream URL expired: resolve again and start over once.
            resolved = YT.resolve(track.url, fresh = true)
            src.outputStream().buffered(256 * 1024).use { Upstream.copy(streamFor(resolved), it, onProgress) }
        }
        if (src.length() == 0L) error("The stream was empty")

        val title = track.title.ifBlank { resolved.track.title }
        val artist = track.artist.ifBlank { resolved.track.artist }
        val isMp4 = streamFor(resolved) == resolved.m4aUrl
        val name = safeName(title)
        val uri = if (isMp4) {
            val clean = File(work, "clean.m4a")
            val ok = runCatching { Mp4Tagger.remux(src, clean) }.isSuccess && clean.length() > 0
            val result = if (ok) clean else src
            runCatching { Mp4Tagger.tag(result, title, artist, coverJpeg(track.videoId)) }
            saveToMusic(result, "$name.${DownloadFormat.M4A.extension}", DownloadFormat.M4A.mime, title, artist) to result.length()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // YouTube's Opus comes in WebM, which MediaStore refuses in the Music collection
            // ("Unsupported MIME type audio/webm"). Repackage it as Ogg — no re-encoding.
            val ogg = File(work, "clean.opus")
            webmToOgg(src, ogg)
            saveToMusic(ogg, "$name.${DownloadFormat.OPUS.extension}", DownloadFormat.OPUS.mime, title, artist) to ogg.length()
        } else {
            // Before Android 10 files are written directly, so the WebM can be kept as is.
            saveToMusic(src, "$name.webm", "audio/webm", title, artist) to src.length()
        }
        return uri
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun webmToOgg(src: File, out: File) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(src.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_OPUS
            } ?: error("The stream has no Opus audio")
            extractor.selectTrack(track)
            val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG)
            try {
                val outTrack = muxer.addTrack(extractor.getTrackFormat(track))
                muxer.start()
                val buffer = ByteBuffer.allocate(256 * 1024)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    info.set(0, size, extractor.sampleTime, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(outTrack, buffer, info)
                    extractor.advance()
                }
                muxer.stop()
            } finally {
                muxer.release()
            }
        } finally {
            extractor.release()
        }
        if (out.length() == 0L) error("Couldn't repackage the Opus stream")
    }

    /** Square cover from the video thumbnail (YouTube Music art is letterboxed into 16:9). */
    private fun coverJpeg(videoId: String): ByteArray? {
        for (size in listOf("maxresdefault", "hqdefault")) {
            val bytes = runCatching {
                val req = okhttp3.Request.Builder().url("https://i.ytimg.com/vi/$videoId/$size.jpg").build()
                DownloaderImpl.http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
            }.getOrNull() ?: continue
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val side = minOf(bmp.width, bmp.height)
            val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            val scaled = if (side > 600) Bitmap.createScaledBitmap(square, 600, 600, true) else square
            return ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                out.toByteArray()
            }
        }
        return null
    }

    private fun saveToMusic(file: File, displayName: String, mime: String, title: String, artist: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Muzice")
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Couldn't create the file in Music/Muzice")
            try {
                resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: error("Couldn't write to Music/Muzice")
                resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Muzice").apply { mkdirs() }
        var target = File(dir, displayName)
        var n = 1
        while (target.exists()) target = File(dir, displayName.replaceFirst(Regex("(\\.\\w+)$"), " (${n++})$1"))
        file.copyTo(target)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
        return Uri.fromFile(target)
    }

    private fun friendly(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            e is Upstream.HttpError -> "YouTube refused the stream (HTTP ${e.code})"
            e is java.net.UnknownHostException -> "No internet connection"
            msg.contains("sign in", true) || msg.contains("age", true) -> "Age-restricted or sign-in required"
            msg.isBlank() -> e.javaClass.simpleName
            else -> msg.take(140)
        }
    }

    private fun safeName(name: String) =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trimEnd('.').take(120).ifBlank { "audio" }

    private fun notificationManager() =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager().getNotificationChannel(CHANNEL_ID) == null) {
            notificationManager().createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun openAppIntent() = PendingIntent.getActivity(
        context, 1, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, "library"),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun notification(title: String, progress: Int) = run {
        ensureChannel()
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(if (progress >= 0) "Downloading · $progress%" else "Waiting to download…")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .setProgress(100, progress.coerceAtLeast(0), progress < 0)
            .build()
    }

    private fun foregroundInfo(title: String, progress: Int): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification(title, progress), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification(title, progress))
        }

    private fun notifyDone(title: String) {
        ensureChannel()
        runCatching {
            notificationManager().notify(
                notifId + 1,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setContentTitle(title)
                    .setContentText("Saved to Music/Muzice")
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setAutoCancel(true)
                    .setSilent(true)
                    .setContentIntent(openAppIntent())
                    .build()
            )
        }
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_TITLE = "title"
        const val KEY_UPLOADER = "uploader"
        const val KEY_THUMB = "thumb"
        const val KEY_VIDEO_ID = "videoId"
        const val KEY_DURATION = "duration"
        const val KEY_FORMAT = "format"
        const val CHANNEL_ID = "downloads"

        /** At most three transfers at once; a 200-track playlist queues behind them. */
        private val slots = Semaphore(3)

        fun enqueue(context: Context, track: Track, format: DownloadFormat) {
            Stores.init(context)
            val existing = Stores.downloads.get(track.videoId)?.state
            if (existing == DownloadState.QUEUED || existing == DownloadState.DOWNLOADING) return
            Stores.downloads.update(
                DownloadEntry(track.videoId, track.title, track.uploader, track.thumbUrl, DownloadState.QUEUED, 0,
                    format, url = track.url, durationSec = track.durationSec)
            )
            val request = OneTimeWorkRequestBuilder<MusicDownloadWorker>()
                .setInputData(
                    workDataOf(
                        KEY_URL to track.url, KEY_TITLE to track.title, KEY_UPLOADER to track.uploader,
                        KEY_THUMB to track.thumbUrl, KEY_VIDEO_ID to track.videoId,
                        KEY_DURATION to track.durationSec, KEY_FORMAT to format.name
                    )
                )
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                .addTag(TAG)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("dl_${track.videoId}", ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context, videoId: String) {
            WorkManager.getInstance(context).cancelUniqueWork("dl_$videoId")
        }

        const val TAG = "muzice-download"
    }
}
