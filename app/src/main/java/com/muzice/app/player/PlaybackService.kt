package com.muzice.app.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.muzice.app.MainActivity
import com.muzice.app.data.extractor.DownloaderImpl
import com.muzice.app.data.extractor.YT
import kotlinx.coroutines.runBlocking
import java.io.IOException

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val retried = HashSet<String>()

    override fun onCreate() {
        super.onCreate()
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, ChunkedDataSource.Factory(DownloaderImpl.http))) { spec ->
            val url = MediaItems.youtubeUrlOf(spec.uri) ?: return@Factory spec
            val stream = try {
                runBlocking { YT.resolve(url).playbackUrl }
            } catch (e: Exception) {
                throw IOException("Couldn't resolve this track: ${e.message}", e)
            }
            spec.withUri(Uri.parse(stream))
        }

        // Fast-start audio buffering: start playing after 0.5s buffered (~8 KB) instead of 2.5s.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
            )
            .setBackBuffer(/* backBufferDurationMs = */ 15_000, /* retainBackBufferFromKeyframe = */ true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        fun prefetchNext() {
            val nextIdx = player.nextMediaItemIndex
            if (nextIdx != C.INDEX_UNSET && nextIdx in 0 until player.mediaItemCount) {
                val uri = player.getMediaItemAt(nextIdx).localConfiguration?.uri
                MediaItems.youtubeUrlOf(uri)?.let { YT.prefetch(listOf(it)) }
            }
        }

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                retried.clear()
                prefetchNext()
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                prefetchNext()
            }

            /** Stream URLs expire after a few hours: resolve a fresh one and resume, once.
             *  If that fails too, move on to the next track instead of stopping. */
            override fun onPlayerError(error: PlaybackException) {
                val item = player.currentMediaItem ?: return
                val url = MediaItems.youtubeUrlOf(item.localConfiguration?.uri)
                if (url != null && retried.add(item.mediaId)) {
                    YT.invalidate(url)
                    player.prepare()
                    player.play()
                } else if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                    player.play()
                }
            }
        })

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map { item ->
                        val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                        if (uri == null) item else item.buildUpon().setUri(uri).build()
                    }.toMutableList()
                )
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
