package com.muzice.app.data.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.muzice.app.data.model.Account
import com.muzice.app.data.model.DownloadEntry
import com.muzice.app.data.model.Track
import com.muzice.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.settingsStore by preferencesDataStore("muzice_settings")

class SettingsStore(private val context: Context) {
    private val keyTheme = stringPreferencesKey("theme_mode")
    private val keyAccount = stringPreferencesKey("account")

    val themeMode: Flow<ThemeMode> = context.settingsStore.data.map { p ->
        when (p[keyTheme]) {
            "LIGHT" -> ThemeMode.LIGHT
            "DARK" -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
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

private fun trackJson(t: Track, extra: JSONObject.() -> Unit = {}): JSONObject =
    JSONObject()
        .put("videoId", t.videoId)
        .put("url", t.url)
        .put("title", t.title)
        .put("uploader", t.uploader)
        .put("duration", t.durationSec)
        .put("thumb", t.thumbUrl)
        .apply(extra)

private fun jsonToTrack(o: JSONObject) = Track(
    videoId = o.optString("videoId"),
    url = o.optString("url"),
    title = o.optString("title"),
    uploader = o.optString("uploader"),
    durationSec = o.optLong("duration"),
    thumbUrl = o.optString("thumb")
)

open class JsonListStore(private val context: Context, private val fileName: String) {
    protected val state = MutableStateFlow<List<Track>>(emptyList())
    private var loaded = false

    init {
        load()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val f = java.io.File(context.filesDir, fileName)
            if (f.exists()) {
                val arr = JSONArray(f.readText())
                state.value = List(arr.length()) { jsonToTrack(arr.getJSONObject(it)) }
            }
        }
    }

    protected fun persist(list: List<Track>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { arr.put(trackJson(it)) }
            java.io.File(context.filesDir, fileName).writeText(arr.toString())
        }
    }
}

class HistoryStore(context: Context) : JsonListStore(context, "history.json") {
    val history: MutableStateFlow<List<Track>> = state

    fun record(track: Track) {
        val updated = listOf(track) + state.value.filterNot { it.videoId == track.videoId }
        val trimmed = if (updated.size > 200) updated.take(200) else updated
        state.value = trimmed
        persist(trimmed)
    }

    fun clear() {
        state.value = emptyList()
        persist(emptyList())
    }
}

class DownloadsStore(context: Context) {
    val entries = MutableStateFlow<Map<String, DownloadEntry>>(emptyMap())
    private val file = java.io.File(context.filesDir, "downloads.json")

    init {
        runCatching {
            if (file.exists()) {
                val arr = JSONArray(file.readText())
                entries.value = List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    o.getString("videoId") to DownloadEntry(
                        o.getString("videoId"), o.getString("title"), o.getString("uploader"),
                        o.optString("thumb"), o.optString("state"), o.optInt("progress")
                    )
                }.toMap()
            }
        }
    }

    fun update(entry: DownloadEntry) {
        entries.value = entries.value + (entry.videoId to entry)
        persist()
    }

    fun remove(videoId: String) {
        entries.value = entries.value - videoId
        persist()
    }

    private fun persist() {
        runCatching {
            val arr = JSONArray()
            entries.value.values.forEach {
                arr.put(
                    JSONObject()
                        .put("videoId", it.videoId)
                        .put("title", it.title)
                        .put("uploader", it.uploader)
                        .put("thumb", it.thumbUrl)
                        .put("state", it.state)
                        .put("progress", it.progress)
                )
            }
            file.writeText(arr.toString())
        }
    }
}
