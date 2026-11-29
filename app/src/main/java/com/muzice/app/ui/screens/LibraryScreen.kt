package com.muzice.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzice.app.data.model.DownloadEntry
import com.muzice.app.data.model.DownloadState
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.player.PlayerConnection
import com.muzice.app.ui.components.Artwork
import com.muzice.app.ui.components.EmptyState
import com.muzice.app.ui.components.PillTabs
import com.muzice.app.ui.components.PlaylistRow
import com.muzice.app.ui.components.TrackRow
import com.muzice.app.ui.components.formatBytes
import com.muzice.app.ui.components.glass
import com.muzice.app.vm.AppViewModel

private enum class LibraryTab(val label: String) { DOWNLOADS("Downloads"), HISTORY("History"), PLAYLISTS("Playlists") }

@Composable
fun LibraryScreen(vm: AppViewModel, openPlaylist: (PlaylistSummary) -> Unit, initialTab: String? = null) {
    var tab by rememberSaveable {
        mutableStateOf(if (initialTab == "history") LibraryTab.HISTORY else LibraryTab.DOWNLOADS)
    }
    var link by rememberSaveable { mutableStateOf("") }
    val downloadsMap by vm.downloads.collectAsState()
    val history by vm.history.collectAsState()
    val saved by vm.saved.collectAsState()
    val current by PlayerConnection.current.collectAsState()
    val isPlaying by PlayerConnection.isPlaying.collectAsState()
    val focus = LocalFocusManager.current
    val downloads = downloadsMap.values.toList()
    val finished = downloads.filter { it.state == DownloadState.DONE }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 14.dp)) {
                Text("Library", style = MaterialTheme.typography.headlineLarge)
                val bytes = finished.sumOf { it.sizeBytes }
                Text(
                    if (finished.isEmpty()) "Your downloads, history and playlists"
                    else "${finished.size} ${if (finished.size == 1) "song" else "songs"} on this phone · ${formatBytes(bytes)}",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) {
                TextField(
                    value = link,
                    onValueChange = { link = it },
                    placeholder = {
                        Text(
                            "Paste a playlist or song link",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Link, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingIcon = {
                        if (link.isNotBlank()) {
                            TextButton(onClick = { vm.submit(link); link = ""; focus.clearFocus() }) { Text("Open") }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { vm.submit(link); link = ""; focus.clearFocus() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth().glass(CircleShape)
                )
            }
        }
        item {
            PillTabs(
                items = LibraryTab.entries,
                selected = tab,
                label = { t -> if (t == LibraryTab.DOWNLOADS && downloads.isNotEmpty()) "${t.label} · ${downloads.size}" else t.label },
                onSelect = { tab = it },
                modifier = Modifier.padding(top = 12.dp, bottom = 12.dp)
            )
        }

        when (tab) {
            LibraryTab.DOWNLOADS -> {
                if (downloads.isEmpty()) {
                    item { EmptyState(Icons.Outlined.Download, "No downloads yet", "Downloaded songs are saved to Music/Muzice and play offline.") }
                } else {
                    if (finished.isNotEmpty()) {
                        item {
                            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.play(finished.map { it.toTrack() }, 0) }) {
                                    Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play all")
                                }
                                OutlinedButton(onClick = { vm.shufflePlay(finished.map { it.toTrack() }) }) {
                                    Icon(Icons.Filled.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle")
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    items(downloads, key = { "d:" + it.videoId }) { e ->
                        DownloadRow(
                            e,
                            isCurrent = current?.videoId == e.videoId,
                            onPlay = {
                                val tracks = finished.map { it.toTrack() }
                                vm.play(tracks, tracks.indexOfFirst { it.videoId == e.videoId }.coerceAtLeast(0))
                            },
                            onRetry = { vm.retryDownload(e.videoId) },
                            onRemove = { vm.removeDownload(e.videoId) }
                        )
                    }
                }
            }
            LibraryTab.HISTORY -> {
                if (history.isEmpty()) {
                    item { EmptyState(Icons.Filled.History, "Nothing played yet", "Songs you play show up here.") }
                } else {
                    item {
                        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.play(history, 0) }) {
                                Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play all")
                            }
                            TextButton(onClick = vm::clearHistory) {
                                Icon(Icons.Outlined.DeleteOutline, null); Spacer(Modifier.width(6.dp)); Text("Clear")
                            }
                        }
                    }
                    itemsIndexed(history, key = { _, t -> "h:" + t.videoId }) { i, t ->
                        TrackRow(
                            track = t, isCurrent = current?.videoId == t.videoId, isPlaying = isPlaying,
                            download = downloadsMap[t.videoId],
                            onClick = { vm.play(history, i) },
                            onDownload = { vm.requestDownload(listOf(t)) },
                            onPlayNext = { vm.playNext(t) },
                            onAddToQueue = { vm.addToQueue(t) },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
            LibraryTab.PLAYLISTS -> {
                if (saved.isEmpty()) {
                    item { EmptyState(Icons.Filled.FavoriteBorder, "No saved playlists", "Open a playlist and tap the heart to keep it here.") }
                }
                items(saved, key = { "p:" + it.url }) { p ->
                    Box(Modifier.padding(horizontal = 8.dp)) { PlaylistRow(p) { openPlaylist(p) } }
                }
            }
        }
    }
}

@Composable
private fun DownloadRow(e: DownloadEntry, isCurrent: Boolean, onPlay: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val done = e.state == DownloadState.DONE
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = done || e.state == DownloadState.FAILED) { if (done) onPlay() else onRetry() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(e.thumbUrl, 52.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            val sub = when (e.state) {
                DownloadState.QUEUED -> e.error.ifBlank { "Waiting…" }
                DownloadState.DOWNLOADING -> if (e.progress > 0) "Downloading · ${e.progress}%" else "Starting…"
                DownloadState.DONE -> listOf(e.format.label, formatBytes(e.sizeBytes).takeIf { e.sizeBytes > 0 }, e.uploader.removeSuffix(" - Topic"))
                    .filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
                DownloadState.FAILED -> "Failed · ${e.error.ifBlank { "tap to retry" }}"
            }
            Text(
                sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (e.state == DownloadState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (e.state == DownloadState.DOWNLOADING || e.state == DownloadState.QUEUED) {
                Spacer(Modifier.height(6.dp))
                if (e.state == DownloadState.DOWNLOADING && e.progress > 0) {
                    LinearProgressIndicator(progress = { e.progress / 100f }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape), drawStopIndicator = {})
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape))
                }
            }
        }
        if (e.state == DownloadState.FAILED) {
            IconButton(onClick = onRetry) { Icon(Icons.Filled.Refresh, "Retry") }
        }
        IconButton(onClick = onRemove) {
            Icon(
                if (done) Icons.Outlined.DeleteOutline else Icons.Filled.Close,
                if (done) "Remove from list" else "Cancel",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
