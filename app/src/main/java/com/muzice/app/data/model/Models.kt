package com.muzice.app.data.model

data class Track(
    val videoId: String,
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val thumbUrl: String
)

data class Account(
    val id: String,
    val name: String,
    val email: String,
    val pictureUrl: String
)

data class DownloadEntry(
    val videoId: String,
    val title: String,
    val uploader: String,
    val thumbUrl: String,
    val state: String,
    val progress: Int
)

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
