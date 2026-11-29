package com.muzice.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muzice.app.R
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.data.model.Track
import com.muzice.app.player.PlayerConnection
import com.muzice.app.ui.components.Artwork
import com.muzice.app.ui.components.CoverImage
import com.muzice.app.ui.components.EmptyState
import com.muzice.app.ui.components.ErrorCard
import com.muzice.app.ui.components.LoadingRows
import com.muzice.app.ui.components.PillTabs
import com.muzice.app.ui.components.PlayButton
import com.muzice.app.ui.components.PlaylistCard
import com.muzice.app.ui.components.PlaylistRow
import com.muzice.app.ui.components.QuickPickTile
import com.muzice.app.ui.components.SectionTitle
import com.muzice.app.ui.components.TrackCard
import com.muzice.app.ui.components.TrackRow
import com.muzice.app.ui.components.glass
import com.muzice.app.ui.theme.rememberArtworkAccent
import com.muzice.app.vm.AppViewModel
import com.muzice.app.vm.Load
import java.util.Calendar

@Composable
fun HomeScreen(vm: AppViewModel, openPlaylist: (PlaylistSummary) -> Unit) {
    val query by vm.query.collectAsState()
    val suggestions by vm.suggestions.collectAsState()
    val submitted by vm.submitted.collectAsState()
    val filter by vm.filter.collectAsState()
    val results by vm.results.collectAsState()
    val recommended by vm.recommended.collectAsState()
    val history by vm.history.collectAsState()
    val saved by vm.saved.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val current by PlayerConnection.current.collectAsState()
    val isPlaying by PlayerConnection.isPlaying.collectAsState()
    val focus = LocalFocusManager.current
    var searchFocused by remember { mutableStateOf(false) }

    BackHandler(enabled = submitted.isNotEmpty() || searchFocused) {
        if (searchFocused) focus.clearFocus() else vm.clearSearch()
    }

    @Composable
    fun Row(t: Track, i: Int, list: List<Track>, numbered: Boolean = false, wide: Boolean = false) = TrackRow(
        track = t,
        isCurrent = current?.videoId == t.videoId,
        isPlaying = isPlaying,
        download = downloads[t.videoId],
        onClick = { focus.clearFocus(); vm.play(list, i) },
        onDownload = { vm.requestDownload(listOf(t)) },
        onPlayNext = { vm.playNext(t) },
        onAddToQueue = { vm.addToQueue(t) },
        index = if (numbered) i else null,
        wideArt = wide,
        modifier = Modifier.padding(horizontal = 8.dp)
    )

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painterResource(R.drawable.muzice_icon), null,
                    modifier = Modifier
                        .size(36.dp)
                        .shadow(10.dp, RoundedCornerShape(10.dp), spotColor = MaterialTheme.colorScheme.primary)
                        .clip(RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Muzice", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary, letterSpacing = (-0.3).sp
                )
            }
        }
        // Hidden only once results show; hiding it on focus would make the field jump under the finger.
        if (submitted.isEmpty()) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 4.dp)) {
                    Text(greeting(), style = MaterialTheme.typography.headlineLarge)
                    Text(
                        "What are we listening to?", style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item { SearchField(query, vm, focus) { searchFocused = it } }

        if (searchFocused && suggestions.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).glass(RoundedCornerShape(20.dp))) {
                    suggestions.forEach { s ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.submit(s); focus.clearFocus() }
                                .padding(start = 18.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(14.dp))
                            Text(s, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { vm.onQueryChange("$s ") }) {
                                Icon(Icons.Filled.NorthWest, "Use", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        if (submitted.isNotEmpty()) {
            item {
                PillTabs(
                    items = YT.SearchFilter.entries,
                    selected = filter,
                    label = { it.label },
                    onSelect = vm::setFilter,
                    modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
                )
            }
            when (val r = results) {
                is Load.Loading, Load.Idle -> item { LoadingRows() }
                is Load.Failed -> item { ErrorCard("Search failed: ${r.message}") { vm.submit(submitted) } }
                is Load.Ready -> {
                    val data = r.data
                    if (filter == YT.SearchFilter.PLAYLISTS) {
                        if (data.playlists.isEmpty()) item { EmptyState(Icons.Outlined.SearchOff, "No playlists found", "Try different words.") }
                        items(data.playlists, key = { "p:" + it.url }) { p ->
                            Box(Modifier.padding(horizontal = 8.dp)) { PlaylistRow(p) { openPlaylist(p) } }
                        }
                    } else {
                        if (data.tracks.isEmpty()) item { EmptyState(Icons.Outlined.SearchOff, "No results", "Check the spelling or try another search.") }
                        itemsIndexed(data.tracks, key = { _, t -> "t:" + t.videoId }) { i, t ->
                            Row(t, i, data.tracks, wide = filter == YT.SearchFilter.VIDEOS)
                        }
                    }
                }
            }
        } else if (!(searchFocused && suggestions.isNotEmpty())) {
            item {
                val last = current ?: history.firstOrNull()
                if (last != null) {
                    JumpBackIn(
                        track = last,
                        isCurrent = current?.videoId == last.videoId,
                        isPlaying = isPlaying,
                        onPlay = {
                            if (current?.videoId == last.videoId) PlayerConnection.toggle()
                            else vm.play(history, history.indexOfFirst { it.videoId == last.videoId }.coerceAtLeast(0))
                        }
                    )
                } else {
                    WelcomeHero()
                }
            }
            if (history.size > 1) {
                item { SectionTitle("Recently played") }
                item {
                    val recent = history.take(15)
                    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                        itemsIndexed(recent, key = { _, t -> "h:" + t.videoId }) { i, t ->
                            TrackCard(t, current?.videoId == t.videoId, onClick = { vm.play(recent, i) })
                        }
                    }
                }
            }
            if (saved.isNotEmpty()) {
                item { SectionTitle("Your playlists") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                        items(saved, key = { "sp:" + it.url }) { p -> PlaylistCard(p, onClick = { openPlaylist(p) }) }
                    }
                }
            }
            when (val r = recommended) {
                is Load.Loading, Load.Idle -> {
                    item { SectionTitle("Recommended", subtitle = "Finding something good…") }
                    item { LoadingRows() }
                }
                is Load.Failed -> {
                    item { SectionTitle("Recommended") }
                    item { ErrorCard("Couldn't load recommendations: ${r.message}") { vm.loadRecommended(force = true) } }
                }
                is Load.Ready -> {
                    val all = r.data
                    val picks = all.take(if (all.size >= 16) 9 else all.size / 2)
                    val rest = all.drop(picks.size)
                    if (picks.isNotEmpty()) {
                        item { SectionTitle("Quick picks", subtitle = "Start here") }
                        item {
                            LazyHorizontalGrid(
                                rows = GridCells.Fixed(3),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.height(62.dp * 3 + 20.dp)
                            ) {
                                gridItemsIndexed(picks, key = { _, t -> "q:" + t.videoId }) { i, t ->
                                    QuickPickTile(t, current?.videoId == t.videoId, isPlaying, onClick = { vm.play(all, i) })
                                }
                            }
                        }
                    }
                    item {
                        SectionTitle("Recommended", subtitle = "Popular right now") {
                            IconButton(onClick = { vm.loadRecommended(force = true) }) { Icon(Icons.Filled.Refresh, "Refresh") }
                        }
                    }
                    itemsIndexed(rest, key = { _, t -> "r:" + t.videoId }) { i, t -> Row(t, picks.size + i, all) }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, vm: AppViewModel, focus: androidx.compose.ui.focus.FocusManager, onFocus: (Boolean) -> Unit) {
    TextField(
        value = query,
        onValueChange = vm::onQueryChange,
        placeholder = {
            Text(
                "Songs, artists, playlists or a link",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = { Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.primary) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { vm.clearSearch() }) { Icon(Icons.Filled.Close, "Clear") }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { vm.submit(); focus.clearFocus() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .glass(CircleShape)
            .onFocusChanged { onFocus(it.isFocused) }
    )
}

/** Big card for the song playing now (or last played), tinted by its artwork. */
@Composable
private fun JumpBackIn(track: Track, isCurrent: Boolean, isPlaying: Boolean, onPlay: () -> Unit) {
    val accent by rememberArtworkAccent(track.thumbUrl)
    val shape = RoundedCornerShape(26.dp)
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .height(176.dp)
            .shadow(18.dp, shape, ambientColor = accent, spotColor = accent)
            .glass(shape, strong = true)
            .clickable(onClick = onPlay)
    ) {
        CoverImage(track.thumbUrl, 480, Modifier.fillMaxSize().alpha(0.55f))
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    listOf(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f), accent.copy(alpha = 0.25f))
                )
            )
        )
        Row(Modifier.fillMaxSize().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(track.thumbUrl, 112.dp, corner = 18.dp, modifier = Modifier.shadow(14.dp, RoundedCornerShape(18.dp)))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (isCurrent) "NOW PLAYING" else "JUMP BACK IN",
                    style = MaterialTheme.typography.labelSmall, color = accent
                )
                Spacer(Modifier.height(6.dp))
                Text(track.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    track.artist, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                PlayButton(
                    onClick = onPlay, size = 46.dp, color = accent,
                    icon = if (isCurrent && isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isCurrent && isPlaying) "Pause" else "Play"
                )
            }
        }
    }
}

/** First-run card, like the desktop app's hero. */
@Composable
private fun WelcomeHero() {
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .glass(shape, strong = true)
            .background(Brush.linearGradient(listOf(primary.copy(alpha = 0.22f), Color.Transparent)))
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("Your music, no ads", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                "Search anything on YouTube Music. Play it here, or save it to your phone with cover art and tags.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(14.dp))
        Image(
            painterResource(R.drawable.muzice_icon), null,
            modifier = Modifier
                .size(72.dp)
                .shadow(20.dp, RoundedCornerShape(20.dp), ambientColor = primary, spotColor = primary)
                .clip(RoundedCornerShape(20.dp))
        )
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 0..4 -> "Late night listening"
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}
