package com.muzice.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.muzice.app.data.model.Track
import com.muzice.app.ui.components.GlassCard
import com.muzice.app.ui.components.TrackRow
import com.muzice.app.vm.AppViewModel

@Composable
fun LibraryScreen(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    val history by vm.history.history.collectAsState()
    val downloadsMap by vm.downloads.entries.collectAsState()
    val nowPlaying by vm.nowPlaying.collectAsState()
    val playlist by vm.playlist.collectAsState()
    val playlistLoading by vm.playlistLoading.collectAsState()
    var link by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxWidth()) {
        GlassCard(Modifier.fillMaxWidth().padding(16.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "Import playlist",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    placeholder = { Text("Paste a YouTube playlist link") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    Button(onClick = { if (link.isNotBlank()) vm.importPlaylist(link) }) {
                        Icon(Icons.Filled.LibraryMusic, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Load")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { playlist?.let { vm.downloadPlaylist(it.tracks) } },
                        enabled = playlist != null
                    ) { Text("Download all") }
                }
                if (playlistLoading) {
                    Spacer(Modifier.height(12.dp))
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                playlist?.let { pl ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${pl.title} · ${pl.tracks.size} tracks · ${pl.uploader}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        TabRow(selectedTabIndex = tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Downloads") })
            Tab(tab == 1, { tab = 1 }, text = { Text("History") })
        }
        if (tab == 0) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(downloadsMap.values.toList(), key = { it.videoId }) { e ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TrackRow(
                            track = Track(e.videoId, "", e.title, e.uploader, 0, e.thumbUrl),
                            playing = nowPlaying?.videoId == e.videoId,
                            onPlay = {}
                        )
                        Text(
                            e.state,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (e.state == "Done") MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    IconButton(onClick = { vm.history.clear() }) {
                        Icon(
                            Icons.Outlined.Delete,
                            "Clear history",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(history, key = { it.videoId }) { t ->
                    TrackRow(t, nowPlaying?.videoId == t.videoId, { vm.play(t) }, { vm.download(t) })
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}
