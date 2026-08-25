package com.muzice.app.vm

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.PlaylistResult
import com.muzice.app.data.model.Track
import com.muzice.app.data.store.DownloadsStore
import com.muzice.app.data.store.HistoryStore
import com.muzice.app.data.store.SettingsStore
import com.muzice.app.download.MusicDownloadWorker
import com.muzice.app.player.PlayerConnection
import com.muzice.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class AppViewModel(
    private val appContext: Context,
    val settings: SettingsStore,
    val history: HistoryStore,
    val downloads: DownloadsStore
) : ViewModel() {

    val themeMode: StateFlow<ThemeMode> =
        settings.themeMode.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeMode.SYSTEM)

    val account = settings.account.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val nowPlaying = MutableStateFlow<Track?>(null)
    val isPlaying = MutableStateFlow(false)
    val playlist = MutableStateFlow<PlaylistResult?>(null)
    val playlistLoading = MutableStateFlow(false)
    val trending = MutableStateFlow<List<Track>>(emptyList())
    val trendingLoading = MutableStateFlow(true)
    val error = MutableStateFlow<String?>(null)

    fun clearError() {
        error.value = null
    }

    init {
        PlayerConnection.initContext(appContext)
        viewModelScope.launch {
            runCatching { PlayerConnection.connect(appContext) }
            observeController()
        }
        refreshTrending()
    }

    private suspend fun observeController() {
        while (true) {
            val c = PlayerConnection.controllerOrNull()
            if (c != null) {
                c.addListener(object : androidx.media3.common.Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        this@AppViewModel.isPlaying.value = isPlaying
                    }
                })
                return
            }
            kotlinx.coroutines.delay(250)
        }
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { settings.setTheme(mode) }
    }

    fun setAccount(account: com.muzice.app.data.model.Account?) {
        viewModelScope.launch { settings.setAccount(account) }
    }

    fun refreshTrending() {
        viewModelScope.launch {
            trendingLoading.value = true
            runCatching {
                YT.trendingMusic().filter { it.durationSec in 0..900 }
            }.onSuccess { trending.value = it }
            trendingLoading.value = false
        }
    }

    fun play(track: Track) {
        nowPlaying.value = track
        history.record(track)
        viewModelScope.launch {
            runCatching { PlayerConnection.play(track) }
                .onFailure {
                    error.value = "Playback failed: ${it.message ?: "unknown error"}"
                }
        }
    }

    fun togglePlay() = PlayerConnection.toggle()

    fun importPlaylist(link: String) {
        viewModelScope.launch {
            playlistLoading.value = true
            runCatching { YT.playlist(link.trim()) }
                .onSuccess { playlist.value = it }
                .onFailure {
                    error.value = "Couldn't load playlist: ${it.message ?: "unknown error"}"
                }
            playlistLoading.value = false
        }
    }

    fun download(track: Track) {
        val request = OneTimeWorkRequestBuilder<MusicDownloadWorker>()
            .setInputData(
                workDataOf(
                    MusicDownloadWorker.KEY_URL to track.url,
                    MusicDownloadWorker.KEY_TITLE to track.title,
                    MusicDownloadWorker.KEY_UPLOADER to track.uploader,
                    MusicDownloadWorker.KEY_THUMB to track.thumbUrl,
                    MusicDownloadWorker.KEY_VIDEO_ID to track.videoId
                )
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext)
            .enqueueUniqueWork("dl_${track.videoId}", ExistingWorkPolicy.KEEP, request)
    }

    fun downloadPlaylist(tracks: List<Track>) {
        tracks.forEachIndexed { i, t ->
            val request = OneTimeWorkRequestBuilder<MusicDownloadWorker>()
                .setInputData(
                    workDataOf(
                        MusicDownloadWorker.KEY_URL to t.url,
                        MusicDownloadWorker.KEY_TITLE to t.title,
                        MusicDownloadWorker.KEY_UPLOADER to t.uploader,
                        MusicDownloadWorker.KEY_THUMB to t.thumbUrl,
                        MusicDownloadWorker.KEY_VIDEO_ID to t.videoId
                    )
                )
                .setInitialDelay((i * 2L), TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(appContext).enqueue(request)
        }
    }

    companion object {
        fun factory(context: Context): androidx.lifecycle.ViewModelProvider.Factory =
            object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AppViewModel(
                        context.applicationContext,
                        SettingsStore(context.applicationContext),
                        HistoryStore(context.applicationContext),
                        DownloadsStore(context.applicationContext)
                    ) as T
                }
            }
    }
}
