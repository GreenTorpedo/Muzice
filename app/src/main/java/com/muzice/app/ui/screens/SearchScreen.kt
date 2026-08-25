package com.muzice.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.PlaylistResult
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.data.model.Track
import com.muzice.app.ui.components.GlassCard
import com.muzice.app.ui.components.TrackRow
import com.muzice.app.vm.AppViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(vm: AppViewModel) {
    val nowPlaying by vm.nowPlaying.collectAsState()
    val recommended by vm.trending.collectAsState()
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var showSuggestions by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var filter by remember { mutableStateOf(YT.SearchFilter.SONGS) }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<PlaylistSummary>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<PlaylistResult?>(null) }
    var viewLoading by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        delay(250)
        if (query.length >= 2) {
            suggestions = runCatching { YT.suggestions(query) }.getOrDefault(emptyList())
            showSuggestions = suggestions.isNotEmpty() && query != submitted
        } else {
            suggestions = emptyList()
            showSuggestions = false
        }
    }

    LaunchedEffect(submitted, filter) {
        if (submitted.length >= 2) {
            searching = true
            val r = runCatching { YT.search(submitted, filter) }.getOrNull()
            tracks = r?.tracks ?: emptyList()
            playlists = r?.playlists ?: emptyList()
            searching = false
        } else {
            tracks = emptyList()
            playlists = emptyList()
            searching = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search songs, artists, playlists…") },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.primary) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = {
                        query = ""
                        submitted = ""
                        tracks = emptyList()
                        playlists = emptyList()
                        viewing = null
                    }) {
                        Icon(
                            Icons.Filled.Close, "Clear",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                submitted = query
                showSuggestions = false
            }),
            shape = RoundedCornerShape(22.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (showSuggestions) {
            GlassCard(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column {
                    suggestions.take(6).forEach { s ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    query = s
                                    submitted = s
                                    showSuggestions = false
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                Icons.Filled.Search,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(s, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            YT.SearchFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = {
                        filter = f
                        if (query.length >= 2) submitted = query
                    },
                    label = { Text(f.name.lowercase().replaceFirstChar { it.uppercase() }) }
                )
            }
        }

        if (viewing != null) {
            PlaylistDetail(
                result = viewing!!,
                nowPlayingId = nowPlaying?.videoId,
                onBack = { viewing = null },
                onPlay = { vm.play(it) },
                onDownload = { vm.download(it) },
                onDownloadAll = { vm.downloadPlaylist(viewing!!.tracks) },
                onPlayAll = { viewing!!.tracks.firstOrNull()?.let { vm.play(it) } }
            )
        } else if (viewLoading) {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) { CircularProgressIndicator(color = MaterialTheme.colorScheme.primary) }
        } else if (submitted.length < 2) {
            Text(
                "Recommended",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(recommended, key = { it.videoId }) { t ->
                    TrackRow(t, nowPlaying?.videoId == t.videoId, { vm.play(t) }, { vm.download(t) })
                }
                item { Spacer(Modifier.height(90.dp)) }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (searching) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().height(120.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) { CircularProgressIndicator(color = MaterialTheme.colorScheme.primary) }
                    }
                }
                if (!searching && tracks.isEmpty() && playlists.isEmpty()) {
                    item {
                        Text(
                            "No results",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                }
                if (filter == YT.SearchFilter.PLAYLISTS) {
                    items(playlists, key = { it.url }) { pl ->
                        PlaylistRow(pl) {
                            showSuggestions = false
                            viewLoading = true
                            scope.launch {
                                viewing = runCatching { YT.playlist(pl.url) }.getOrNull()
                                viewLoading = false
                            }
                        }
                    }
                } else {
                    items(tracks, key = { it.videoId }) { t ->
                        TrackRow(t, nowPlaying?.videoId == t.videoId, { vm.play(t) }, { vm.download(t) })
                    }
                }
                item { Spacer(Modifier.height(90.dp)) }
            }
        }
    }
}

@Composable
private fun PlaylistRow(playlist: PlaylistSummary, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.42f))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = playlist.thumbUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                playlist.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${playlist.uploader} · ${playlist.trackCount} tracks",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.Filled.QueuePlayNext, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PlaylistDetail(
    result: PlaylistResult,
    nowPlayingId: String?,
    onBack: () -> Unit,
    onPlay: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onDownloadAll: () -> Unit,
    onPlayAll: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    result.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${result.tracks.size} tracks · ${result.uploader}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onPlayAll) {
                Icon(Icons.Filled.QueuePlayNext, "Play all", tint = MaterialTheme.colorScheme.primary)
            }
            Button(onClick = onDownloadAll) { Text("All") }
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(result.tracks, key = { it.videoId }) { t ->
                TrackRow(t, nowPlayingId == t.videoId, { onPlay(t) }, { onDownload(t) })
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
    }
}
