package com.muzice.app.vm

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.Account
import com.muzice.app.data.model.DownloadFormat
import com.muzice.app.data.model.PlaylistResult
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.data.model.Track
import com.muzice.app.data.store.Stores
import com.muzice.app.download.MusicDownloadWorker
import com.muzice.app.player.PlayerConnection
import com.muzice.app.ui.theme.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Idle : Load<Nothing>
    data object Loading : Load<Nothing>
    data class Ready<T>(val data: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/** A request to show the download sheet for one or more tracks. */
data class DownloadRequest(val tracks: List<Track>, val title: String? = null)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()

    val themeMode: StateFlow<ThemeMode> =
        Stores.settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)
    val downloadFormat: StateFlow<DownloadFormat> =
        Stores.settings.downloadFormat.stateIn(viewModelScope, SharingStarted.Eagerly, DownloadFormat.M4A)
    val account: StateFlow<Account?> = Stores.settings.account.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val history = Stores.history.items
    val downloads = Stores.downloads.entries
    val saved = Stores.saved.items

    // Channels rather than SharedFlows: events sent before the UI starts collecting
    // (a link shared into a cold-started app) must be delivered, not dropped.
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()
    private val _navigation = Channel<String>(Channel.BUFFERED)
    /** Routes the UI should open, e.g. from a link shared into the app. */
    val navigation: Flow<String> = _navigation.receiveAsFlow()

    val downloadRequest = MutableStateFlow<DownloadRequest?>(null)

    // ---- home / search ----
    val recommended = MutableStateFlow<Load<List<Track>>>(Load.Idle)
    val query = MutableStateFlow("")
    val suggestions = MutableStateFlow<List<String>>(emptyList())
    val submitted = MutableStateFlow("")
    val filter = MutableStateFlow(YT.SearchFilter.SONGS)
    val results = MutableStateFlow<Load<YT.SearchResults>>(Load.Idle)
    private var suggestJob: Job? = null
    private var searchJob: Job? = null

    init {
        PlayerConnection.connect(ctx)
        // Warm up NewPipe's JS engine and the "Jump back in" track so the first tap is fast.
        prefetchTracks(Stores.history.items.value.take(1))
        loadRecommended()
        viewModelScope.launch {
            PlayerConnection.current.filterNotNull().map { it.videoId to it }.distinctUntilChanged { a, b -> a.first == b.first }
                .collect { (_, t) -> Stores.history.record(t) }
        }
    }

    private fun prefetchTracks(tracks: List<Track>) {
        val urls = tracks
            .filter { it.url.isNotBlank() && Stores.downloads.localUriFor(it.videoId) == null }
            .map { it.url }
        if (urls.isNotEmpty()) YT.prefetch(urls)
    }

    fun loadRecommended(force: Boolean = false) {
        if (!force && recommended.value is Load.Ready) return
        viewModelScope.launch {
            recommended.value = Load.Loading
            recommended.value = runCatching { YT.recommended(force) }
                .fold(
                    { list -> prefetchTracks(list.take(3)); Load.Ready(list) },
                    { Load.Failed(friendly(it)) }
                )
        }
    }

    fun onQueryChange(q: String) {
        query.value = q
        suggestJob?.cancel()
        if (q.trim().length < 2 || q.startsWith("http")) {
            suggestions.value = emptyList()
            return
        }
        suggestJob = viewModelScope.launch {
            delay(200)
            suggestions.value = runCatching { YT.suggestions(q.trim()) }.getOrDefault(emptyList()).take(6)
        }
    }

    fun submit(q: String = query.value) {
        val text = q.trim()
        if (text.isEmpty()) return
        YT.extractLink(text)?.let { openLink(it); return }
        query.value = text
        suggestions.value = emptyList()
        suggestJob?.cancel()
        submitted.value = text
        search()
    }

    fun setFilter(f: YT.SearchFilter) {
        filter.value = f
        if (submitted.value.isNotEmpty()) search()
    }

    fun clearSearch() {
        query.value = ""
        submitted.value = ""
        suggestions.value = emptyList()
        results.value = Load.Idle
        searchJob?.cancel()
    }

    private fun search() {
        searchJob?.cancel()
        val q = submitted.value
        val f = filter.value
        searchJob = viewModelScope.launch {
            results.value = Load.Loading
            results.value = runCatching { YT.search(q, f) }.fold(
                { res -> prefetchTracks(res.tracks.take(2)); Load.Ready(res) },
                { Load.Failed(friendly(it)) }
            )
        }
    }

    // ---- playlists ----
    private val playlistCache = mutableMapOf<String, PlaylistResult>()

    suspend fun loadPlaylist(url: String): Result<PlaylistResult> {
        playlistCache[url]?.let {
            prefetchTracks(it.tracks.take(2))
            return Result.success(it)
        }
        return runCatching { YT.playlist(url) }.onSuccess {
            playlistCache[url] = it
            prefetchTracks(it.tracks.take(2))
        }
    }

    fun toggleSaved(p: PlaylistSummary) {
        val nowSaved = Stores.saved.toggle(p)
        say(if (nowSaved) "Saved to your library" else "Removed from your library")
    }

    // ---- links (share sheet, pasted URLs) ----
    fun openLink(link: String) {
        if (link.contains("list=")) {
            _navigation.trySend(playlistRoute(link, "", ""))
            return
        }
        viewModelScope.launch {
            say("Opening link…")
            runCatching { YT.resolve(link) }
                .onSuccess { play(listOf(it.track), 0) }
                .onFailure { say("Couldn't open that link: ${friendly(it)}") }
        }
    }

    // ---- playback ----
    fun play(list: List<Track>, index: Int) = PlayerConnection.playList(list, index)
    fun shufflePlay(list: List<Track>) = PlayerConnection.shufflePlay(list)
    fun addToQueue(t: Track) {
        PlayerConnection.addToQueue(t)
        say("Added to queue")
    }
    fun playNext(t: Track) {
        PlayerConnection.playNext(t)
        say("Playing next")
    }

    // ---- downloads ----
    fun requestDownload(tracks: List<Track>, title: String? = null) {
        if (tracks.isNotEmpty()) downloadRequest.value = DownloadRequest(tracks, title)
    }

    fun download(tracks: List<Track>, format: DownloadFormat) {
        downloadRequest.value = null
        viewModelScope.launch { Stores.settings.setDownloadFormat(format) }
        tracks.forEach { MusicDownloadWorker.enqueue(ctx, it, format) }
        say(if (tracks.size == 1) "Downloading “${tracks[0].title}”" else "Downloading ${tracks.size} tracks")
    }

    fun retryDownload(videoId: String) {
        val e = Stores.downloads.get(videoId) ?: return
        MusicDownloadWorker.enqueue(ctx, e.toTrack(), e.format)
    }

    fun removeDownload(videoId: String) {
        MusicDownloadWorker.cancel(ctx, videoId)
        Stores.downloads.remove(videoId)
    }

    // ---- settings ----
    fun setTheme(mode: ThemeMode) = viewModelScope.launch { Stores.settings.setTheme(mode) }
    fun setDownloadFormat(f: DownloadFormat) = viewModelScope.launch { Stores.settings.setDownloadFormat(f) }
    fun setAccount(a: Account?) = viewModelScope.launch { Stores.settings.setAccount(a) }
    fun clearHistory() = Stores.history.clear()

    fun say(message: String) {
        _messages.trySend(message)
    }

    fun openRoute(route: String) {
        _navigation.trySend(route)
    }

    companion object {
        fun playlistRoute(url: String, title: String, thumb: String): String =
            "playlist?url=${android.net.Uri.encode(url)}&title=${android.net.Uri.encode(title)}&thumb=${android.net.Uri.encode(thumb)}"

        fun friendly(e: Throwable): String {
            val msg = e.message.orEmpty()
            return when {
                e is java.net.UnknownHostException || e.cause is java.net.UnknownHostException -> "No internet connection"
                e is java.net.SocketTimeoutException -> "The connection timed out"
                msg.isBlank() -> e.javaClass.simpleName
                else -> msg.take(160)
            }
        }
    }
}
