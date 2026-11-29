package com.muzice.app.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.muzice.app.data.model.Track

/**
 * Queue items carry a `muzice://yt?u=<youtube url>` URI that the player resolves to a
 * real stream only when it is about to play — so a 200-track playlist can be queued
 * instantly, and an expired stream URL is simply resolved again.
 */
object MediaItems {
    const val SCHEME = "muzice"

    fun streamUri(youtubeUrl: String): Uri =
        Uri.Builder().scheme(SCHEME).authority("yt").appendQueryParameter("u", youtubeUrl).build()

    fun youtubeUrlOf(uri: Uri?): String? =
        uri?.takeIf { it.scheme == SCHEME }?.getQueryParameter("u")

    fun of(track: Track, localUri: String? = null): MediaItem {
        val uri = localUri?.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: streamUri(track.url)
        val extras = Bundle().apply {
            putString("url", track.url)
            putString("videoId", track.videoId)
            putString("uploader", track.uploader)
            putString("thumb", track.thumbUrl)
            putLong("duration", track.durationSec)
        }
        return MediaItem.Builder()
            .setMediaId(track.videoId)
            .setUri(uri)
            // The URI is also kept in request metadata: unlike the local configuration,
            // it survives the controller-to-session hand-off.
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setArtworkUri(track.thumbUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
                    .setDurationMs(if (track.durationSec > 0) track.durationSec * 1000 else null)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    fun trackOf(item: MediaItem?): Track? {
        item ?: return null
        val e = item.mediaMetadata.extras
        return Track(
            videoId = e?.getString("videoId") ?: item.mediaId,
            url = e?.getString("url").orEmpty(),
            title = item.mediaMetadata.title?.toString().orEmpty(),
            uploader = e?.getString("uploader") ?: item.mediaMetadata.artist?.toString().orEmpty(),
            durationSec = e?.getLong("duration") ?: 0L,
            thumbUrl = e?.getString("thumb").orEmpty()
        )
    }
}
