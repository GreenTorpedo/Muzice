package com.muzice.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PlayerConnection {

    @Volatile
    private var controller: MediaController? = null

    @Volatile
    private lateinit var appContextInstance: Context

    fun initContext(context: Context) {
        appContextInstance = context.applicationContext
    }

    fun controllerOrNull(): MediaController? = controller

    suspend fun connect(context: Context) {
        if (controller != null) return
        withContext(Dispatchers.IO) {
            synchronized(this) {
                if (controller == null) {
                    val token = SessionToken(
                        context.applicationContext,
                        ComponentName(context.applicationContext, PlaybackService::class.java)
                    )
                    val future = MediaController.Builder(context.applicationContext, token)
                        .buildAsync()
                    controller = future.get()
                }
            }
        }
    }

    private fun mediaMetadataOf(track: Track): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.uploader)
            .setArtworkUri(track.thumbUrl.ifEmpty { null }?.let { Uri.parse(it) })
            .build()

    private fun mimeOf(raw: String?): String? = when {
        raw == null -> null
        raw.contains("mp4") || raw.contains("aac") || raw.contains("m4a") -> MimeTypes.AUDIO_MP4
        raw.contains("webm") -> MimeTypes.AUDIO_WEBM
        raw.contains("opus") -> MimeTypes.AUDIO_OPUS
        else -> null
    }

    suspend fun play(track: Track) = withContext(Dispatchers.IO) {
        connect(appContextInstance)
        val resolved = YT.resolve(track.url)
        if (resolved.streamUrl.isEmpty()) throw IllegalStateException("No stream URL")
        val c = controller ?: throw IllegalStateException("Player not ready")
        val item = MediaItem.Builder()
            .setMediaId(resolved.track.videoId)
            .setUri(resolved.streamUrl)
            .setMimeType(mimeOf(resolved.mimeType))
            .setMediaMetadata(mediaMetadataOf(resolved.track))
            .build()
        c.setMediaItem(item)
        c.prepare()
        c.play()
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    fun stop() {
        controller?.stop()
    }
}
