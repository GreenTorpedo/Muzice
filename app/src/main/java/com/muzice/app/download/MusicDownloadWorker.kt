package com.muzice.app.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.muzice.app.R
import com.muzice.app.data.extractor.DownloaderImpl
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.DownloadEntry
import com.muzice.app.data.store.DownloadsStore
import java.io.File

class MusicDownloadWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Unknown"
        val uploader = inputData.getString(KEY_UPLOADER) ?: ""
        val thumb = inputData.getString(KEY_THUMB) ?: ""
        val videoId = inputData.getString(KEY_VIDEO_ID) ?: url.hashCode().toString()

        val store = DownloadsStore(context)
        store.update(DownloadEntry(videoId, title, uploader, thumb, "Downloading", 0))
        runCatching { setForeground(createForegroundInfo(title, 0)) }

        return try {
            val resolved = YT.resolve(url)
            if (resolved.streamUrl.isEmpty()) return Result.failure()
            saveAudio(title, resolved.streamUrl)
            store.update(DownloadEntry(videoId, title, uploader, thumb, "Done", 100))
            Result.success()
        } catch (e: Exception) {
            store.update(DownloadEntry(videoId, title, uploader, thumb, "Failed", 0))
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    private fun safeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "audio" }

    private suspend fun saveAudio(title: String, streamUrl: String): Uri {
        val client = okhttp3.OkHttpClient()
        val request = okhttp3.Request.Builder()
            .url(streamUrl)
            .header("User-Agent", DownloaderImpl.UA)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "${safeName(title)}.m4a")
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Muzice")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create media file")
            resolver.openOutputStream(uri)?.use { out ->
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("Stream HTTP ${resp.code}")
                    val body = resp.body ?: throw IllegalStateException("Empty stream")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        val buf = ByteArray(64 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            out.write(buf, 0, read)
                            copied += read
                            if (total > 0) {
                                setProgress(
                                    workDataOf(KEY_PROGRESS to ((copied * 100) / total).toInt().coerceIn(0, 99))
                                )
                            }
                        }
                    }
                }
            }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "Muzice"
            )
            dir.mkdirs()
            val file = File(dir, "${safeName(title)}.m4a")
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Stream HTTP ${resp.code}")
                resp.body?.byteStream()?.use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
            Uri.fromFile(file)
        }
    }

    private fun createForegroundInfo(title: String, progress: Int): ForegroundInfo {
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(CHANNEL_ID) == null
        ) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(
                if (progress in 1..99) "Downloading $progress%" else context.getString(R.string.notif_downloading)
            )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setProgress(100, progress.coerceAtMost(99), progress == 0)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, notification)
        }
    }

    companion object {
        const val KEY_URL = "url"
        const val KEY_TITLE = "title"
        const val KEY_UPLOADER = "uploader"
        const val KEY_THUMB = "thumb"
        const val KEY_VIDEO_ID = "videoId"
        const val KEY_PROGRESS = "progress"
        const val CHANNEL_ID = "downloads"
        const val NOTIF_ID = 4242
    }
}
