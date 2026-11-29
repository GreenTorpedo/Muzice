package com.muzice.app.ui.screens

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.muzice.app.data.model.Track
import com.muzice.app.player.PlayerConnection
import com.muzice.app.ui.components.Artwork
import com.muzice.app.ui.components.CoverImage
import com.muzice.app.ui.components.NowPlayingBars
import com.muzice.app.ui.components.PlayButton
import com.muzice.app.ui.components.formatDuration
import com.muzice.app.ui.components.glass
import com.muzice.app.ui.theme.readableOn
import com.muzice.app.ui.theme.rememberArtworkAccent
import com.muzice.app.vm.AppViewModel
import kotlinx.coroutines.delay

/** Polls position for progress UI; Media3 doesn't push position updates. */
@Composable
private fun rememberProgress(intervalMs: Long = 250): Pair<Long, Long> {
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = PlayerConnection.positionMs()
            dur = PlayerConnection.durationMs()
            delay(intervalMs)
        }
    }
    return pos to dur
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(vm: AppViewModel, onCollapse: () -> Unit) {
    val track by PlayerConnection.current.collectAsState()
    val playing by PlayerConnection.isPlaying.collectAsState()
    val buffering by PlayerConnection.buffering.collectAsState()
    val shuffle by PlayerConnection.shuffle.collectAsState()
    val repeat by PlayerConnection.repeat.collectAsState()
    val hasNext by PlayerConnection.hasNext.collectAsState()
    val queue by PlayerConnection.queue.collectAsState()
    val currentIndex by PlayerConnection.currentIndex.collectAsState()
    val (pos, dur) = rememberProgress()
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var showQueue by remember { mutableStateOf(false) }
    val t = track
    val accent by rememberArtworkAccent(t?.thumbUrl)
    val bg = MaterialTheme.colorScheme.background
    // The cover eases back a little while paused, like a record being lifted.
    val artScale by animateFloatAsState(if (playing || buffering) 1f else 0.9f, spring(dampingRatio = 0.6f, stiffness = 300f), label = "art")

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.12f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.28f),
                        radius = size.maxDimension * 0.7f
                    )
                )
            }
    ) {
        if (t != null) {
            // Ambient backdrop from the artwork (blurred where the OS supports it).
            CoverImage(
                t.thumbUrl, 300,
                Modifier
                    .fillMaxSize()
                    .alpha(if (Build.VERSION.SDK_INT >= 31) 0.4f else 0.14f)
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(70.dp) else Modifier)
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(bg.copy(alpha = 0.15f), bg.copy(alpha = 0.55f), bg.copy(alpha = 0.95f)))
                )
            )
        }
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassIcon(onClick = onCollapse) { Icon(Icons.Filled.KeyboardArrowDown, "Close player", modifier = Modifier.size(28.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("NOW PLAYING", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Muzice", style = MaterialTheme.typography.labelLarge)
                }
                GlassIcon(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "Queue") }
            }
            if (t == null) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("Nothing is playing", style = MaterialTheme.typography.titleMedium)
                }
                return@Column
            }
            // The cover takes whatever height is left, so the controls stay on screen on short phones.
            Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .aspectRatio(1f, matchHeightConstraintsFirst = true)
                        .graphicsLayer { scaleX = artScale; scaleY = artScale }
                        .shadow(36.dp, RoundedCornerShape(28.dp), ambientColor = accent, spotColor = accent)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    CoverImage(t.thumbUrl, 720, Modifier.fillMaxSize())
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        t.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 2000)
                    )
                    Text(
                        t.artist, style = MaterialTheme.typography.titleMedium, color = accent,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                GlassIcon(onClick = { vm.requestDownload(listOf(t)) }) { Icon(Icons.Outlined.Download, "Download") }
            }
            Spacer(Modifier.height(14.dp))
            val fraction = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
            Slider(
                value = if (dragging) dragValue else fraction,
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = {
                    PlayerConnection.seekTo((dragValue * dur).toLong())
                    dragging = false
                },
                enabled = dur > 0,
                thumb = {
                    Box(
                        Modifier
                            .size(if (dragging) 20.dp else 14.dp)
                            .shadow(6.dp, CircleShape)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                },
                track = { state ->
                    val f = (state.value - state.valueRange.start) / (state.valueRange.endInclusive - state.valueRange.start)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.16f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(f.coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.7f), accent)))
                        )
                    }
                },
                colors = SliderDefaults.colors(disabledThumbColor = Color.White)
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    formatDuration(((if (dragging) dragValue * dur else pos.toFloat()) / 1000).toLong()).ifBlank { "0:00" },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    formatDuration(dur / 1000).ifBlank { formatDuration(t.durationSec) },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { PlayerConnection.setShuffle(!shuffle) }) {
                    Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (shuffle) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = PlayerConnection::previous, modifier = Modifier.size(60.dp)) {
                    Icon(Icons.Filled.SkipPrevious, "Previous", modifier = Modifier.size(40.dp))
                }
                Box(contentAlignment = Alignment.Center) {
                    PlayButton(
                        onClick = PlayerConnection::toggle, size = 78.dp, color = accent,
                        icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play"
                    )
                    if (buffering) CircularProgressIndicator(modifier = Modifier.size(90.dp), strokeWidth = 3.dp, color = accent)
                }
                IconButton(onClick = PlayerConnection::next, enabled = hasNext || repeat != Player.REPEAT_MODE_OFF, modifier = Modifier.size(60.dp)) {
                    Icon(Icons.Filled.SkipNext, "Next", modifier = Modifier.size(40.dp))
                }
                IconButton(onClick = PlayerConnection::cycleRepeat) {
                    Icon(
                        if (repeat == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat",
                        tint = if (repeat != Player.REPEAT_MODE_OFF) accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            // What comes next, one tap from the full queue.
            val pos0 = queue.indexOfFirst { it.index == currentIndex }
            val upNext = queue.getOrNull(pos0 + 1)?.track
            Row(
                Modifier
                    .fillMaxWidth()
                    .glass(RoundedCornerShape(18.dp))
                    .clickable { showQueue = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (upNext != null) {
                    Artwork(upNext.thumbUrl, 36.dp, corner = 9.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("UP NEXT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(upNext.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "End of the queue", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (showQueue) QueueSheet(onDismiss = { showQueue = false })
}

@Composable
private fun GlassIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(46.dp).glass(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(onDismiss: () -> Unit) {
    val queue by PlayerConnection.queue.collectAsState()
    val currentIndex by PlayerConnection.currentIndex.collectAsState()
    val playing by PlayerConnection.isPlaying.collectAsState()
    val pos = queue.indexOfFirst { it.index == currentIndex }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = pos)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Queue", style = MaterialTheme.typography.titleLarge)
                val upcoming = (queue.size - pos - 1).coerceAtLeast(0)
                Text(
                    if (upcoming == 1) "1 song up next" else "$upcoming songs up next",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = PlayerConnection::clearUpcoming) { Text("Clear upcoming") }
        }
        LazyColumn(state = listState, modifier = Modifier.navigationBarsPadding()) {
            items(queue, key = { "${it.index}:${it.track.videoId}" }) { entry ->
                val isCurrent = entry.index == currentIndex
                QueueRow(entry.track, isCurrent, playing, onClick = { PlayerConnection.skipTo(entry.index) }, onRemove = { PlayerConnection.remove(entry.index) })
            }
        }
    }
}

@Composable
private fun QueueRow(t: Track, isCurrent: Boolean, playing: Boolean, onClick: () -> Unit, onRemove: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) primary.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(t.thumbUrl, 46.dp, corner = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                color = if (isCurrent) primary else MaterialTheme.colorScheme.onSurface
            )
            Text(t.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (isCurrent) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { NowPlayingBars(playing) }
        else IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Floating glass bar above the tabs, tinted by the artwork of what's playing. */
@Composable
fun MiniPlayer(onExpand: () -> Unit) {
    val track by PlayerConnection.current.collectAsState()
    val playing by PlayerConnection.isPlaying.collectAsState()
    val buffering by PlayerConnection.buffering.collectAsState()
    val hasNext by PlayerConnection.hasNext.collectAsState()
    val t = track ?: return
    val (pos, dur) = rememberProgress(500)
    val accent by rememberArtworkAccent(t.thumbUrl)
    val shape = RoundedCornerShape(22.dp)

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .shadow(16.dp, shape, ambientColor = accent, spotColor = accent)
            .glass(shape, strong = true)
            .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0.06f))))
            .clickable(onClick = onExpand)
    ) {
        Row(Modifier.padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Artwork(t.thumbUrl, 46.dp, corner = 12.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(accent).clickable(onClick = PlayerConnection::toggle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play",
                        tint = accent.readableOn(), modifier = Modifier.size(26.dp)
                    )
                }
                if (buffering) CircularProgressIndicator(modifier = Modifier.size(48.dp), strokeWidth = 2.dp, color = accent)
            }
            IconButton(onClick = PlayerConnection::next, enabled = hasNext) { Icon(Icons.Filled.SkipNext, "Next") }
        }
        // Progress hairline along the bottom edge.
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 18.dp, vertical = 4.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(accent)
            )
        }
    }
}
