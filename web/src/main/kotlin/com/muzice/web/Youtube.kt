package com.muzice.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeStreamLinkHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

@Serializable
data class Track(
    val videoId: String,
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Long,
    val thumbUrl: String
)

@Serializable
data class PlaylistSummary(
    val name: String,
    val url: String,
    val uploader: String,
    val trackCount: Long,
    val thumbUrl: String
)

@Serializable
data class PlaylistResult(
    val title: String,
    val uploader: String,
    val tracks: List<Track>
)

@Serializable
data class SearchResults(
    val tracks: List<Track>,
    val playlists: List<PlaylistSummary>
)

object YT {

    private val service: StreamingService get() = ServiceList.YouTube

    @Volatile
    private var initialized = false

    fun ensure() {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    NewPipe.init(DownloaderImpl.get())
                    initialized = true
                }
            }
        }
    }

    private fun List<InfoItem>.toTracks(): List<Track> =
        filterIsInstance<StreamInfoItem>()
            .distinctBy { it.url }
            .map { it.toTrack() }

    private fun videoIdOf(item: StreamInfoItem): String =
        runCatching {
            YoutubeStreamLinkHandlerFactory.getInstance().fromUrl(item.url).id
        }.getOrDefault(item.url)

    private fun StreamInfoItem.toTrack() = Track(
        videoId = videoIdOf(this),
        url = url,
        title = name ?: "",
        uploader = uploaderName ?: "",
        durationSec = duration,
        thumbUrl = bestThumb(thumbnails)
    )

    private val sizedArt = Regex("=w\\d+-h\\d+[^/]*$")

    /** YouTube Music hands out 120px art by default; ask its image server for 544px. */
    fun bestThumb(images: List<org.schabi.newpipe.extractor.Image>): String {
        val url = images.maxByOrNull { it.height }?.url ?: images.lastOrNull()?.url ?: return ""
        return if (url.contains("googleusercontent.com") && sizedArt.containsMatchIn(url)) {
            url.replace(sizedArt, "=w544-h544-l90-rj")
        } else url
    }

    enum class SearchFilter(val id: String) {
        SONGS(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
        VIDEOS(YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS),
        PLAYLISTS(YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS)
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        ensure()
        runCatching { service.suggestionExtractor.suggestionList(query) }.getOrDefault(emptyList())
    }

    suspend fun search(query: String, filter: SearchFilter): SearchResults = withContext(Dispatchers.IO) {
        ensure()
        val handler = service.searchQHFactory.fromQuery(query, listOf(filter.id), "")
        val items = SearchInfo.getInfo(service, handler).relatedItems
        when (filter) {
            SearchFilter.PLAYLISTS -> SearchResults(
                tracks = emptyList(),
                playlists = items.filterIsInstance<PlaylistInfoItem>()
                    .distinctBy { it.url }
                    .map {
                        PlaylistSummary(
                            name = it.name ?: "",
                            url = it.url,
                            uploader = it.uploaderName ?: "",
                            trackCount = it.streamCount,
                            thumbUrl = bestThumb(it.thumbnails)
                        )
                    }
            )
            else -> SearchResults(tracks = items.toTracks(), playlists = emptyList())
        }
    }

    private val recommendedQueries = listOf(
        "top hits this week",
        "popular songs right now",
        "new music this week"
    )

    @Volatile
    private var recommendedCache: Pair<Long, List<Track>>? = null

    suspend fun recommended(): List<Track> = withContext(Dispatchers.IO) {
        recommendedCache?.let { (at, list) ->
            if (list.isNotEmpty() && System.currentTimeMillis() - at < 30 * 60_000) return@withContext list
        }
        ensure()
        val out = LinkedHashMap<String, Track>()
        for (q in recommendedQueries) {
            if (out.size >= 36) break
            runCatching { search(q, SearchFilter.SONGS).tracks }
                .getOrDefault(emptyList())
                .filter { it.durationSec in 60..600 }
                .forEach { out.putIfAbsent(it.videoId, it) }
        }
        out.values.take(36).also { if (it.isNotEmpty()) recommendedCache = System.currentTimeMillis() to it }
    }

    suspend fun playlist(url: String, maxTracks: Int = 200): PlaylistResult = withContext(Dispatchers.IO) {
        ensure()
        val info = PlaylistInfo.getInfo(service, url)
        val tracks = info.relatedItems.toTracks().toMutableList()
        var page = info.nextPage
        var guard = 0
        while (page != null && tracks.size < maxTracks && guard < 20) {
            guard++
            val next = PlaylistInfo.getMoreItems(service, url, page)
            if (next.items.isEmpty()) break
            tracks.addAll(
                next.items.filterIsInstance<StreamInfoItem>()
                    .distinctBy { it.url }
                    .map { it.toTrack() }
            )
            page = next.nextPage ?: break
        }
        val unique = tracks.distinctBy { it.videoId }
        PlaylistResult(info.name ?: "Playlist", info.uploaderName ?: "", unique.take(maxTracks))
    }

    data class Resolved(
        val streamUrl: String,
        val mimeType: String?,
        val opusUrl: String?,
        val track: Track
    )

    suspend fun resolve(url: String): Resolved = withContext(Dispatchers.IO) {
        ensure()
        val info = StreamInfo.getInfo(service, url)
        val audio = pickAudio(info.audioStreams)
            ?: throw IllegalStateException("No audio stream available")
        val opus = info.audioStreams
            .filter { it.isUrl && (it.format?.mimeType ?: "").contains("webm") }
            .maxByOrNull { it.averageBitrate }
        Resolved(
            streamUrl = audio.content,
            mimeType = audio.format?.mimeType,
            opusUrl = opus?.content,
            track = Track(
                videoId = info.id,
                url = info.url,
                title = info.name ?: "",
                uploader = info.uploaderName ?: "",
                durationSec = info.duration,
                thumbUrl = bestThumb(info.thumbnails)
            )
        )
    }

    private fun pickAudio(streams: List<AudioStream>): AudioStream? {
        val direct = streams.filter { it.isUrl }
        return direct
            .filter { (it.format?.mimeType ?: "").contains("mp4") }
            .maxByOrNull { it.averageBitrate }
            ?: direct.maxByOrNull { it.averageBitrate }
            ?: streams.firstOrNull()
    }
}
