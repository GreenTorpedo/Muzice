package com.muzice.app.data.extractor

import com.muzice.app.data.model.PlaylistResult
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.data.model.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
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
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.ConcurrentHashMap

/** YouTube access through NewPipeExtractor, on-device — no server needed. */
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

    private val sizedArt = Regex("=w\\d+-h\\d+[^/]*$")

    /** YouTube Music hands out 120px art by default; ask its image server for 544px. */
    fun bestThumb(images: List<Image>): String {
        val url = images.maxByOrNull { it.height }?.url ?: images.lastOrNull()?.url ?: return ""
        return if (url.contains("googleusercontent.com") && sizedArt.containsMatchIn(url)) {
            url.replace(sizedArt, "=w544-h544-l90-rj")
        } else url
    }

    private fun videoIdOf(url: String): String =
        runCatching { YoutubeStreamLinkHandlerFactory.getInstance().fromUrl(url).id }.getOrDefault(url)

    private fun StreamInfoItem.toTrack() = Track(
        videoId = videoIdOf(url),
        url = url,
        title = name.orEmpty(),
        uploader = uploaderName.orEmpty(),
        durationSec = duration,
        thumbUrl = bestThumb(thumbnails)
    )

    private fun List<InfoItem>.toTracks(): List<Track> =
        filterIsInstance<StreamInfoItem>().distinctBy { it.url }.map { it.toTrack() }

    enum class SearchFilter(val id: String, val label: String) {
        SONGS(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS, "Songs"),
        VIDEOS(YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS, "Videos"),
        PLAYLISTS(YoutubeSearchQueryHandlerFactory.MUSIC_PLAYLISTS, "Playlists")
    }

    data class SearchResults(val tracks: List<Track>, val playlists: List<PlaylistSummary>)

    suspend fun search(query: String, filter: SearchFilter): SearchResults = withContext(Dispatchers.IO) {
        ensure()
        val handler = service.searchQHFactory.fromQuery(query, listOf(filter.id), "")
        val items = SearchInfo.getInfo(service, handler).relatedItems
        if (filter == SearchFilter.PLAYLISTS) {
            SearchResults(
                tracks = emptyList(),
                playlists = items.filterIsInstance<PlaylistInfoItem>().distinctBy { it.url }.map {
                    PlaylistSummary(it.name.orEmpty(), it.url, it.uploaderName.orEmpty(), it.streamCount, bestThumb(it.thumbnails))
                }
            )
        } else {
            SearchResults(tracks = items.toTracks(), playlists = emptyList())
        }
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        ensure()
        runCatching { service.suggestionExtractor.suggestionList(query) }.getOrDefault(emptyList())
    }

    private val recommendedQueries = listOf("top hits this week", "popular songs right now", "new music this week")

    @Volatile
    private var recommendedCache: Pair<Long, List<Track>>? = null

    /** Search-based feed: YouTube's "Trending" kiosk is mostly non-music videos. */
    suspend fun recommended(force: Boolean = false): List<Track> = withContext(Dispatchers.IO) {
        recommendedCache?.let { (at, list) ->
            if (!force && list.isNotEmpty() && System.currentTimeMillis() - at < 30 * 60_000) return@withContext list
        }
        val out = LinkedHashMap<String, Track>()
        for (q in recommendedQueries) {
            if (out.size >= 30) break
            runCatching { search(q, SearchFilter.SONGS).tracks }.getOrDefault(emptyList())
                .filter { it.durationSec in 60..600 }
                .forEach { out.putIfAbsent(it.videoId, it) }
        }
        out.values.take(30).also { if (it.isNotEmpty()) recommendedCache = System.currentTimeMillis() to it }
    }

    suspend fun playlist(url: String, maxTracks: Int = 300): PlaylistResult = withContext(Dispatchers.IO) {
        ensure()
        val info = PlaylistInfo.getInfo(service, url)
        val tracks = info.relatedItems.toTracks().toMutableList()
        var page = info.nextPage
        var guard = 0
        while (page != null && tracks.size < maxTracks && guard < 30) {
            guard++
            val next = PlaylistInfo.getMoreItems(service, url, page)
            if (next.items.isEmpty()) break
            tracks += next.items.toTracks()
            page = next.nextPage
        }
        PlaylistResult(info.name ?: "Playlist", info.uploaderName.orEmpty(), tracks.distinctBy { it.videoId }.take(maxTracks))
    }

    data class Resolved(
        val m4aUrl: String?,
        val opusUrl: String?,
        val track: Track,
        val at: Long = System.currentTimeMillis()
    ) {
        /** Best stream for playback: Opus is usually the higher-bitrate one. */
        val playbackUrl: String get() = opusUrl ?: m4aUrl ?: error("No audio stream")
    }

    private const val CACHE_TTL_MS = 3L * 60 * 60 * 1000
    private val cache = ConcurrentHashMap<String, Resolved>()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<Resolved>>()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefetchPermits = Semaphore(2)

    fun invalidate(url: String) {
        cache.remove(url)
    }

    private fun cached(url: String): Resolved? =
        cache[url]?.takeIf { System.currentTimeMillis() - it.at < CACHE_TTL_MS }

    suspend fun resolve(url: String, fresh: Boolean = false): Resolved {
        if (!fresh) cached(url)?.let { return it }
        if (fresh) {
            cache.remove(url)
        } else {
            inFlight[url]?.let { return it.await() }
        }
        val deferred = CompletableDeferred<Resolved>()
        val existing = if (fresh) null else inFlight.putIfAbsent(url, deferred)
        if (existing != null) return existing.await()
        if (fresh) inFlight[url] = deferred

        bgScope.launch {
            try {
                val resolved = resolveBlocking(url)
                cache[url] = resolved
                deferred.complete(resolved)
            } catch (t: Throwable) {
                deferred.completeExceptionally(t)
            } finally {
                inFlight.remove(url, deferred)
            }
        }
        return deferred.await()
    }

    /** Warms stream URLs and NewPipe's JS cache in the background without blocking active taps. */
    fun prefetch(urls: Collection<String>) {
        urls.distinct().forEach { url ->
            if (url.isBlank() || cached(url) != null || inFlight.containsKey(url)) return@forEach
            bgScope.launch {
                if (cached(url) != null || inFlight.containsKey(url)) return@launch
                prefetchPermits.withPermit {
                    if (cached(url) != null || inFlight.containsKey(url)) return@withPermit
                    runCatching { resolve(url) }
                }
            }
        }
    }

    /**
     * Uses StreamExtractor directly so we only parse & JS-deobfuscate audio streams,
     * skipping ~25+ video streams, subtitles, storyboard frames, chapters and related items.
     */
    private fun resolveBlocking(url: String): Resolved {
        ensure()
        val extractor = service.getStreamExtractor(url)
        extractor.fetchPage()
        val streams = extractor.audioStreams.filter { it.isUrl }
        fun best(mime: String): AudioStream? =
            streams.filter { it.format?.mimeType.orEmpty().contains(mime) }.maxByOrNull { it.averageBitrate }
        val m4a = best("mp4")
        val opus = best("webm")
        if (m4a == null && opus == null) error("No audio stream available for this video")
        return Resolved(
            m4aUrl = m4a?.content,
            opusUrl = opus?.content,
            track = Track(
                videoId = runCatching { extractor.id }.getOrElse { videoIdOf(url) },
                url = runCatching { extractor.url }.getOrDefault(url),
                title = runCatching { extractor.name }.getOrDefault(""),
                uploader = runCatching { extractor.uploaderName }.getOrDefault(""),
                durationSec = runCatching { extractor.length }.getOrDefault(0L),
                thumbUrl = runCatching { bestThumb(extractor.thumbnails) }.getOrDefault("")
            )
        )
    }

    /** Pulls a playlist or video link out of text shared from another app. */
    fun extractLink(text: String): String? =
        Regex("https?://(?:www\\.|m\\.|music\\.)?(?:youtube\\.com|youtu\\.be)/\\S+").find(text)?.value
}
