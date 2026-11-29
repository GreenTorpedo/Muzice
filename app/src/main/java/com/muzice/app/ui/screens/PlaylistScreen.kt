package com.muzice.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.muzice.app.data.model.PlaylistResult
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.player.PlayerConnection
import com.muzice.app.ui.components.Artwork
import com.muzice.app.ui.components.EmptyState
import com.muzice.app.ui.components.ErrorCard
import com.muzice.app.ui.components.LoadingRows
import com.muzice.app.ui.components.PlayButton
import com.muzice.app.ui.components.TrackRow
import com.muzice.app.ui.components.formatLong
import com.muzice.app.ui.components.glass
import com.muzice.app.ui.theme.rememberArtworkAccent
import com.muzice.app.vm.AppViewModel
import com.muzice.app.vm.Load

@Composable
fun PlaylistScreen(vm: AppViewModel, url: String, hintTitle: String, hintThumb: String, onBack: () -> Unit) {
    var state by remember(url) { mutableStateOf<Load<PlaylistResult>>(Load.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    val downloads by vm.downloads.collectAsState()
    val saved by vm.saved.collectAsState()
    val current by PlayerConnection.current.collectAsState()
    val isPlaying by PlayerConnection.isPlaying.collectAsState()

    LaunchedEffect(url, attempt) {
        state = Load.Loading
        state = vm.loadPlaylist(url).fold({ Load.Ready(it) }, { Load.Failed(AppViewModel.friendly(it)) })
    }

    val ready = state as? Load.Ready
    val cover = hintThumb.ifBlank { ready?.data?.tracks?.firstOrNull()?.thumbUrl.orEmpty() }
    val accent by rememberArtworkAccent(cover.ifBlank { null })

    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.35f), Color.Transparent),
                        center = Offset(size.width * 0.5f, 0f),
                        radius = size.width * 0.95f
                    )
                )
            }
    ) {
        when (val s = state) {
            is Load.Loading, Load.Idle -> Column(Modifier.padding(top = 72.dp)) { LoadingRows(8) }
            is Load.Failed -> Column(Modifier.padding(top = 64.dp)) { ErrorCard("Couldn't open this playlist: ${s.message}") { attempt++ } }
            is Load.Ready -> {
                val pl = s.data
                val tracks = pl.tracks
                val title = pl.title.ifBlank { hintTitle }
                val summary = PlaylistSummary(title, url, pl.uploader, tracks.size.toLong(), cover)
                val isSaved = saved.any { it.url == url }
                val total = tracks.sumOf { it.durationSec.coerceAtLeast(0) }

                LazyColumn(contentPadding = PaddingValues(top = 56.dp, bottom = 24.dp)) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Artwork(
                                cover, 220.dp, corner = 24.dp,
                                modifier = Modifier.shadow(30.dp, RoundedCornerShape(24.dp), ambientColor = accent, spotColor = accent)
                            )
                            Spacer(Modifier.height(20.dp))
                            Text("PLAYLIST", style = MaterialTheme.typography.labelSmall, color = accent)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
                                maxLines = 2, overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOf(pl.uploader, "${tracks.size} tracks", if (total > 0) formatLong(total) else "")
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(20.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                RoundGlassButton(onClick = { vm.toggleSaved(summary) }) {
                                    Icon(
                                        if (isSaved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                        if (isSaved) "Remove from library" else "Save to library",
                                        tint = if (isSaved) accent else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                RoundGlassButton(onClick = { vm.requestDownload(tracks, title) }, enabled = tracks.isNotEmpty()) {
                                    Icon(Icons.Outlined.Download, "Download all")
                                }
                                RoundGlassButton(onClick = { vm.shufflePlay(tracks) }, enabled = tracks.isNotEmpty()) {
                                    Icon(Icons.Filled.Shuffle, "Shuffle")
                                }
                                PlayButton(onClick = { vm.play(tracks, 0) }, size = 64.dp, color = accent, enabled = tracks.isNotEmpty())
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }
                    if (tracks.isEmpty()) item { EmptyState(Icons.Outlined.MusicNote, "This playlist is empty") }
                    itemsIndexed(tracks, key = { i, t -> "$i:${t.videoId}" }) { i, t ->
                        TrackRow(
                            track = t,
                            isCurrent = current?.videoId == t.videoId,
                            isPlaying = isPlaying,
                            download = downloads[t.videoId],
                            onClick = { vm.play(tracks, i) },
                            onDownload = { vm.requestDownload(listOf(t)) },
                            onPlayNext = { vm.playNext(t) },
                            onAddToQueue = { vm.addToQueue(t) },
                            index = i,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
        // Floating back button, on top of the scrolling content.
        Box(
            Modifier
                .padding(start = 12.dp, top = 8.dp)
                .size(44.dp)
                .glass(CircleShape, strong = true)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    }
}

@Composable
private fun RoundGlassButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(50.dp)
            .glass(CircleShape)
            .background(Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}
