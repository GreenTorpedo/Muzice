package com.muzice.app.data.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.muzice.app.data.model.Account
import com.muzice.app.data.model.DownloadEntry
import com.muzice.app.data.model.DownloadFormat
import com.muzice.app.data.model.DownloadState
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.data.model.Track
import com.muzice.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Process-wide stores. Download workers and the UI must share one instance each —
 * separate copies meant download progress never reached the screen.
 */
object Stores {
    lateinit var settings: SettingsStore
        private set
    lateinit var history: HistoryStore
        private set
    lateinit var downloads: DownloadsStore
        private set
    lateinit var saved: SavedPlaylistsStore
        private set

    @Synchronized
    fun init(context: Context) {
        if (::settings.isInitialized) return
        val app = context.applicationContext
        settings = SettingsStore(app)
        history = HistoryStore(app)
        downloads = DownloadsStore(app)
        saved = SavedPlaylistsStore(app)
    }
}

private val Context.settingsStore by preferencesDataStore("muzice_settings")

class SettingsStore(private val context: Context) {
    private val keyTheme = stringPreferencesKey("theme_mode")
    private val keyAccount = stringPreferencesKey("account")
    private val keyFormat = stringPreferencesKey("download_format")

    val themeMode: Flow<ThemeMode> = context.settingsStore.data.map { p ->
        runCatching { ThemeMode.valueOf(p[keyTheme] ?: "") }.getOrDefault(ThemeMode.SYSTEM)
    }

    val downloadFormat: Flow<DownloadFormat> = context.settingsStore.data.map { p ->
        runCatching { DownloadFormat.valueOf(p[keyFormat] ?: "") }.getOrDefault(DownloadFormat.M4A)
    }

    val account: Flow<Account?> = context.settingsStore.data.map { p ->
        p[keyAccount]?.let { s ->
            runCatching {
                val o = JSONObject(s)
                Account(o.getString("id"), o.getString("name"), o.getString("email"), o.optString("picture"))
            }.getOrNull()
        }
    }

    suspend fun setTheme(mode: ThemeMode) {
        context.settingsStore.edit { it[keyTheme] = mode.name }
    }

    suspend fun setDownloadFormat(format: DownloadFormat) {
        context.settingsStore.edit { it[keyFormat] = format.name }
    }

    suspend fun setAccount(account: Account?) {
        context.settingsStore.edit {
            if (account == null) it.remove(keyAccount)
            else it[keyAccount] = JSONObject()
                .put("id", account.id)
                .put("name", account.name)
                .put("email", account.email)
                .put("picture", account.pictureUrl)
                .toString()
        }
    }
}

private fun Track.toJson(): JSONObject = JSONObject()
    .put("videoId", videoId)
    .put("url", url)
    .put("title", title)
    .put("uploader", uploader)
    .put("duration", durationSec)
    .put("thumb", thumbUrl)

private fun JSONObject.toTrack() = Track(
    videoId = optString("videoId"),
    url = optString("url"),
    title = optString("title"),
    uploader = optString("uploader"),
    durationSec = optLong("duration"),
    thumbUrl = optString("thumb")
)

/** Small JSON-file backed list; writes go through a temp file so a crash can't truncate it. */
private class JsonFile(context: Context, name: String) {
    private val file = File(context.filesDir, name)
    fun read(): JSONArray? = runCatching { if (file.exists()) JSONArray(file.readText()) else null }.getOrNull()
    fun write(arr: JSONArray) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file)
        }
    }
}

class HistoryStore(context: Context) {
    private val json = JsonFile(context, "history.json")
    private val _items = MutableStateFlow(
        json.read()?.let { arr -> List(arr.length()) { arr.getJSONObject(it).toTrack() } }.orEmpty()
    )
    val items: StateFlow<List<Track>> = _items

    @Synchronized
    fun record(track: Track) {
        if (track.videoId.isBlank()) return
        val updated = (listOf(track) + _items.value.filterNot { it.videoId == track.videoId }).take(200)
        _items.value = updated
        json.write(JSONArray().apply { updated.forEach { put(it.toJson()) } })
    }

    @Synchronized
    fun clear() {
        _items.value = emptyList()
        json.write(JSONArray())
    }
}

class SavedPlaylistsStore(context: Context) {
    private val json = JsonFile(context, "saved_playlists.json")
    private val _items = MutableStateFlow(
        json.read()?.let { arr ->
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                PlaylistSummary(o.optString("name"), o.optString("url"), o.optString("uploader"), o.optLong("count"), o.optString("thumb"))
            }
        }.orEmpty()
    )
    val items: StateFlow<List<PlaylistSummary>> = _items

    fun isSaved(url: String) = _items.value.any { it.url == url }

    @Synchronized
    fun toggle(p: PlaylistSummary): Boolean {
        val saved = !isSaved(p.url)
        _items.value = if (saved) listOf(p) + _items.value else _items.value.filterNot { it.url == p.url }
        json.write(JSONArray().apply {
            _items.value.forEach {
                put(JSONObject().put("name", it.name).put("url", it.url).put("uploader", it.uploader)
                    .put("count", it.trackCount).put("thumb", it.thumbUrl))
            }
        })
        return saved
    }
}

class DownloadsStore(context: Context) {
    private val json = JsonFile(context, "downloads.json")
    private val _entries = MutableStateFlow<Map<String, DownloadEntry>>(load())
    /** Newest first. */
    val entries: StateFlow<Map<String, DownloadEntry>> = _entries

    private fun load(): Map<String, DownloadEntry> {
        val arr = json.read() ?: return emptyMap()
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val state = runCatching { DownloadState.valueOf(o.optString("state")) }.getOrElse {
                if (o.optString("state") == "Done") DownloadState.DONE else DownloadState.FAILED
            }
            DownloadEntry(
                videoId = o.getString("videoId"),
                title = o.optString("title"),
                uploader = o.optString("uploader"),
                thumbUrl = o.optString("thumb"),
                // Anything mid-flight when the app died shows as failed rather than stuck;
                // WorkManager resumes such work and the worker updates the state again.
                state = if (state == DownloadState.DONE) DownloadState.DONE else DownloadState.FAILED,
                progress = o.optInt("progress"),
                format = runCatching { DownloadFormat.valueOf(o.optString("format")) }.getOrDefault(DownloadFormat.M4A),
                fileUri = o.optString("fileUri"),
                sizeBytes = o.optLong("size"),
                error = o.optString("error"),
                url = o.optString("url"),
                durationSec = o.optLong("duration"),
                updatedAt = o.optLong("updatedAt")
            )
        }.sortedByDescending { it.updatedAt }.associateBy { it.videoId }
    }

    fun get(videoId: String): DownloadEntry? = _entries.value[videoId]

    fun localUriFor(videoId: String): String? =
        _entries.value[videoId]?.takeIf { it.state == DownloadState.DONE && it.fileUri.isNotBlank() }?.fileUri

    @Synchronized
    fun update(entry: DownloadEntry) {
        val e = entry.copy(updatedAt = System.currentTimeMillis())
        _entries.value = linkedMapOf(e.videoId to e) + (_entries.value - e.videoId)
        if (e.state != DownloadState.DOWNLOADING) persist()
    }

    /** Frequent progress ticks update memory only; the file is written on state changes. */
    @Synchronized
    fun progress(videoId: String, percent: Int) {
        val cur = _entries.value[videoId] ?: return
        if (cur.progress == percent && cur.state == DownloadState.DOWNLOADING) return
        _entries.value = _entries.value + (videoId to cur.copy(state = DownloadState.DOWNLOADING, progress = percent))
    }

    @Synchronized
    fun remove(videoId: String) {
        _entries.value = _entries.value - videoId
        persist()
    }

    private fun persist() {
        json.write(JSONArray().apply {
            _entries.value.values.forEach {
                put(
                    JSONObject()
                        .put("videoId", it.videoId).put("title", it.title).put("uploader", it.uploader)
                        .put("thumb", it.thumbUrl).put("state", it.state.name).put("progress", it.progress)
                        .put("format", it.format.name).put("fileUri", it.fileUri).put("size", it.sizeBytes)
                        .put("error", it.error).put("url", it.url).put("duration", it.durationSec)
                        .put("updatedAt", it.updatedAt)
                )
            }
        })
    }
}
