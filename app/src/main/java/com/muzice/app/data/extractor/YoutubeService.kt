package com.muzice.app.data.extractor

import com.muzice.app.data.model.PlaylistResult
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeStreamLinkHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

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
        thumbUrl = thumbnails.lastOrNull()?.url ?: ""
    )

    suspend fun musicSearch(query: String): List<Track> =
        search(query, SearchFilter.SONGS).tracks

    enum class SearchFilter(val id: String) {
        SONGS(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
        VIDEOS(YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS),
        PLAYLISTS(YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS)
    }

    data class SearchResults(val tracks: List<Track>, val playlists: List<PlaylistSummary>)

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
                            thumbUrl = it.thumbnails.lastOrNull()?.url ?: ""
                        )
                    }
            )
            else -> SearchResults(tracks = items.toTracks(), playlists = emptyList())
        }
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        ensure()
        runCatching { service.suggestionExtractor.suggestionList(query) }.getOrDefault(emptyList())
    }

    suspend fun trendingMusic(): List<Track> = withContext(Dispatchers.IO) {
        ensure()
        val kiosks = service.kioskList.availableKiosks
        val kioskId = if ("Trending" in kiosks) "Trending" else kiosks.firstOrNull()
            ?: return@withContext emptyList()
        val kioskUrl = service.kioskList.getListLinkHandlerFactoryByType(kioskId)
            .fromId(kioskId)
            .url
        KioskInfo.getInfo(service, kioskUrl).relatedItems.toTracks()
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
            tracks.addAll(next.items.filterIsInstance<StreamInfoItem>()
                .distinctBy { it.url }
                .map { it.toTrack() })
            page = next.nextPage ?: break
        }
        val unique = tracks.distinctBy { it.videoId }
        PlaylistResult(info.name ?: "Playlist", info.uploaderName ?: "", unique.take(maxTracks))
    }

    data class Resolved(val streamUrl: String, val mimeType: String?, val track: Track)

    suspend fun resolve(url: String): Resolved = withContext(Dispatchers.IO) {
        ensure()
        val info = StreamInfo.getInfo(service, url)
        val audio = pickAudio(info.audioStreams)
            ?: throw IllegalStateException("No audio stream available")
        Resolved(
            streamUrl = audio.content,
            mimeType = audio.format?.mimeType,
            track = Track(
                videoId = info.id,
                url = info.url,
                title = info.name ?: "",
                uploader = info.uploaderName ?: "",
                durationSec = info.duration,
                thumbUrl = info.thumbnails.lastOrNull()?.url ?: ""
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
