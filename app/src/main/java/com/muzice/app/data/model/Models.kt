package com.muzice.app.data.model

data class Track(
    val videoId: String,
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val thumbUrl: String
) {
    /** "Daft Punk - Topic" is YouTube's auto-generated channel; the artist is "Daft Punk". */
    val artist: String get() = uploader.removeSuffix(" - Topic").trim()
}

data class Account(
    val id: String,
    val name: String,
    val email: String,
    val pictureUrl: String
)

enum class DownloadFormat(val label: String, val extension: String, val mime: String, val description: String) {
    M4A("M4A", "m4a", "audio/mp4", "AAC · plays everywhere · tagged with title, artist and cover"),
    OPUS("OPUS", "opus", "audio/ogg", "Opus · YouTube's best-quality stream, untouched")
}

enum class DownloadState { QUEUED, DOWNLOADING, DONE, FAILED }

data class DownloadEntry(
    val videoId: String,
    val title: String,
    val uploader: String,
    val thumbUrl: String,
    val state: DownloadState,
    val progress: Int,
    val format: DownloadFormat = DownloadFormat.M4A,
    val fileUri: String = "",
    val sizeBytes: Long = 0,
    val error: String = "",
    val url: String = "",
    val durationSec: Long = 0,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toTrack() = Track(videoId, url, title, uploader, durationSec, thumbUrl)
}

data class PlaylistSummary(
    val name: String,
    val url: String,
    val uploader: String,
    val trackCount: Long,
    val thumbUrl: String
)

data class PlaylistResult(
    val title: String,
    val uploader: String,
    val tracks: List<Track>
)
