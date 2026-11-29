package com.muzice.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import com.muzice.app.data.model.DownloadEntry
import com.muzice.app.data.model.DownloadFormat
import com.muzice.app.data.model.DownloadState
import com.muzice.app.data.model.PlaylistSummary
import com.muzice.app.data.model.Track
import com.muzice.app.ui.theme.mix
import com.muzice.app.ui.theme.readableOn
import java.util.Locale

// ---------------------------------------------------------------- surfaces

private val isDarkTheme: Boolean
    @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/**
 * Frosted-glass card: a translucent fill with a hairline that is brighter at the
 * top-left, like light catching an edge. Matches the desktop app's surfaces.
 */
@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(20.dp), strong: Boolean = false): Modifier {
    val dark = isDarkTheme
    val fill = when {
        dark && strong -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
        dark -> Color.White.copy(alpha = 0.05f)
        strong -> Color.White.copy(alpha = 0.94f)
        else -> Color.White.copy(alpha = 0.72f)
    }
    val edge = if (dark) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.04f)))
    } else {
        Brush.linearGradient(listOf(Color.White, Color(0x17101410)))
    }
    return this.clip(shape).background(fill).border(1.dp, edge, shape)
}

/**
 * Soft light behind the content, tinted by [accent] (the playing song's artwork).
 * Gradients rather than blur, which only works on Android 12+.
 */
@Composable
fun Backdrop(modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.primary) {
    val bg = MaterialTheme.colorScheme.background
    val brand = MaterialTheme.colorScheme.primary
    val dark = isDarkTheme
    val strength = if (dark) 1f else 0.8f
    Box(
        modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.26f * strength), accent.copy(alpha = 0.06f * strength), Color.Transparent),
                        center = Offset(size.width * 0.1f, -size.height * 0.04f),
                        radius = size.maxDimension * 0.62f
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(brand.copy(alpha = 0.12f * strength), Color.Transparent),
                        center = Offset(size.width * 1.05f, size.height * 0.62f),
                        radius = size.maxDimension * 0.5f
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.10f * strength), Color.Transparent),
                        center = Offset(-size.width * 0.1f, size.height * 1.02f),
                        radius = size.maxDimension * 0.45f
                    )
                )
            }
    )
}

// ---------------------------------------------------------------- artwork

private val sized = Regex("=(?:w\\d+-h\\d+|s\\d+)[^/]*$")
private val ytId = Regex("/vi(?:_webp)?/([^/]+)/")

/** Requests artwork at a size that matches where it's shown. */
fun artUrl(url: String, px: Int): String = when {
    url.contains("googleusercontent.com") && sized.containsMatchIn(url) -> url.replace(sized, "=w$px-h$px-l90-rj")
    url.contains("i.ytimg.com/vi") -> {
        val id = ytId.find(url)?.groupValues?.get(1)
        val name = when {
            px <= 160 -> "mqdefault"   // 320×180, 16:9
            px >= 600 -> "sddefault"   // 640×480, 4:3 letterboxed
            else -> "hqdefault"        // 480×360, 4:3 letterboxed
        }
        if (id != null) "https://i.ytimg.com/vi/$id/$name.jpg" else url
    }
    else -> url
}

/**
 * YouTube's 4:3 thumbnails letterbox a 16:9 frame with black bars, and YouTube Music
 * pillarboxes square art inside that frame. Zooming by 4/3 crops exactly to the
 * centre square, so covers fill their tile instead of showing bars.
 */
fun artZoom(model: String): Float =
    if (model.contains("i.ytimg.com/vi") && (model.contains("hqdefault") || model.contains("sddefault"))) 1.34f else 1f

@Composable
fun Artwork(url: String, size: Dp, modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    val px = (size.value * 2.5f).toInt().coerceIn(120, 720)
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (url.isBlank()) {
            Icon(Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            CoverImage(url, px, Modifier.fillMaxSize())
        }
    }
}

/** Square cover that fills [modifier], cropping YouTube's letterbox bars. */
@Composable
fun CoverImage(url: String, px: Int, modifier: Modifier = Modifier) {
    val model = artUrl(url, px)
    // sddefault is missing for some older uploads; hqdefault always exists and has the same framing.
    val fallback = if (model.contains("sddefault")) rememberAsyncImagePainter(model.replace("sddefault", "hqdefault")) else null
    val zoom = artZoom(model)
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        error = fallback,
        modifier = modifier.graphicsLayer { scaleX = zoom; scaleY = zoom }
    )
}

// ---------------------------------------------------------------- formatting

fun formatDuration(sec: Long): String {
    if (sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

fun formatLong(sec: Long): String {
    val m = (sec + 30) / 60
    return if (m < 60) "$m min" else "${m / 60} hr ${m % 60} min"
}

fun formatBytes(n: Long): String = when {
    n >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", n / (1L shl 30).toDouble())
    n >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", n / (1L shl 20).toDouble())
    n >= 1L shl 10 -> "${n / 1024} KB"
    else -> "$n B"
}

// ---------------------------------------------------------------- small pieces

/** Three bouncing bars marking the track that is playing. */
@Composable
fun NowPlayingBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val t = rememberInfiniteTransition(label = "eq")
    val bars = listOf(0, 180, 360).map { delay ->
        t.animateFloat(
            initialValue = 0.3f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(420, delayMillis = delay), RepeatMode.Reverse),
            label = "bar$delay"
        )
    }
    Row(modifier.size(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEach { anim ->
            Box(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight(if (playing) anim.value else 0.35f)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
            )
        }
    }
}

@Composable
fun DownloadBadge(entry: DownloadEntry?) {
    when (entry?.state) {
        DownloadState.DONE -> Icon(
            Icons.Filled.CheckCircle, "Downloaded",
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp)
        )
        DownloadState.DOWNLOADING, DownloadState.QUEUED -> Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (entry.state == DownloadState.DOWNLOADING && entry.progress > 0) {
                CircularProgressIndicator(
                    progress = { entry.progress / 100f }, strokeWidth = 2.dp, modifier = Modifier.size(15.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            } else {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            }
        }
        DownloadState.FAILED -> Icon(
            Icons.Filled.ErrorOutline, "Download failed",
            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp)
        )
        null -> Unit
    }
}

/** Round play button with a soft glow, in the brand (or a given) colour. */
@Composable
fun PlayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    icon: ImageVector = Icons.Filled.PlayArrow,
    contentDescription: String = "Play",
    enabled: Boolean = true
) {
    Box(
        modifier
            .size(size)
            .shadow(if (enabled) 14.dp else 0.dp, CircleShape, ambientColor = color, spotColor = color)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(color.mix(Color.White, 0.18f), color)))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, tint = color.readableOn(), modifier = Modifier.size(size * 0.5f))
    }
}

/** Pill-shaped tabs; the selected one is filled with the brand colour. */
@Composable
fun <T> PillTabs(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp)
) {
    LazyRow(modifier, contentPadding = contentPadding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items) { item ->
            val isSelected = item == selected
            val bg by animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent, label = "pill"
            )
            Box(
                Modifier
                    .then(if (isSelected) Modifier.clip(CircleShape) else Modifier.glass(CircleShape))
                    .background(bg)
                    .clickable { onSelect(item) }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
            ) {
                Text(
                    label(item),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

// ---------------------------------------------------------------- rows & cards

@Composable
fun TrackRow(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    download: DownloadEntry?,
    onClick: () -> Unit,
    onDownload: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
    wideArt: Boolean = false
) {
    var menu by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isCurrent) Brush.horizontalGradient(listOf(primary.copy(alpha = 0.16f), primary.copy(alpha = 0.02f)))
                else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (index != null) {
            Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                if (isCurrent) NowPlayingBars(isPlaying)
                else Text(
                    "${index + 1}", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        Box {
            if (wideArt) {
                AsyncImage(
                    model = artUrl(track.thumbUrl, 160), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .height(54.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            } else {
                Artwork(track.thumbUrl, 54.dp)
            }
            if (isCurrent && index == null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) { NowPlayingBars(isPlaying, color = Color.White) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (download != null) {
                    DownloadBadge(download)
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    listOf(track.artist, formatDuration(track.durationSec)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(
                expanded = menu, onDismissRequest = { menu = false },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                DropdownMenuItem(
                    text = { Text("Play next") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, null) },
                    onClick = { menu = false; onPlayNext() }
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                    onClick = { menu = false; onAddToQueue() }
                )
                DropdownMenuItem(
                    text = { Text(if (download?.state == DownloadState.DONE) "Download again" else "Download") },
                    leadingIcon = { Icon(Icons.Outlined.Download, null) },
                    onClick = { menu = false; onDownload() }
                )
            }
        }
    }
}

/** Large square card for carousels; shows a play badge on the song that's playing. */
@Composable
fun TrackCard(track: Track, isCurrent: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 148.dp) {
    Column(
        modifier
            .width(size + 12.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(6.dp)
    ) {
        Box {
            Artwork(
                track.thumbUrl, size, corner = 16.dp,
                modifier = Modifier.shadow(10.dp, RoundedCornerShape(16.dp))
            )
            if (isCurrent) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) { NowPlayingBars(true, color = MaterialTheme.colorScheme.onPrimary) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            track.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            track.artist, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Compact glass tile for the "Quick picks" grid. */
@Composable
fun QuickPickTile(track: Track, isCurrent: Boolean, isPlaying: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .width(268.dp)
            .glass(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Artwork(track.thumbUrl, 50.dp, corner = 11.dp)
            if (isCurrent) {
                Box(
                    Modifier.matchParentSize().clip(RoundedCornerShape(11.dp)).background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) { NowPlayingBars(isPlaying, color = Color.White) }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                track.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                track.artist, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Playlist card with a stacked-records hint behind the cover. */
@Composable
fun PlaylistCard(p: PlaylistSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .width(160.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(6.dp)
    ) {
        Box(Modifier.padding(top = 8.dp)) {
            Box(
                Modifier
                    .offset(y = (-8).dp)
                    .padding(horizontal = 14.dp)
                    .fillMaxWidth()
                    .height(20.dp)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
            )
            Artwork(p.thumbUrl, 148.dp, corner = 16.dp, modifier = Modifier.shadow(10.dp, RoundedCornerShape(16.dp)))
        }
        Spacer(Modifier.height(10.dp))
        Text(p.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(p.uploader, if (p.trackCount > 0) "${p.trackCount} tracks" else "").filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PlaylistRow(p: PlaylistSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Artwork(p.thumbUrl, 58.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf("Playlist", p.uploader, if (p.trackCount > 0) "${p.trackCount} tracks" else "")
                    .filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 26.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        action?.invoke()
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String? = null, action: (@Composable () -> Unit)? = null) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(primary.copy(alpha = 0.28f), primary.copy(alpha = 0.06f)))),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = primary, modifier = Modifier.size(34.dp)) }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (text != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        action?.let { Spacer(Modifier.height(14.dp)); it() }
    }
}

@Composable
fun ErrorCard(message: String, onRetry: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.10f))
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(12.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

/** Placeholder rows shown while a list loads, instead of a lone spinner. */
@Composable
fun LoadingRows(count: Int = 6) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val a by t.animateFloat(0.04f, 0.10f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    val tone = MaterialTheme.colorScheme.onSurface.copy(alpha = a)
    Column(Modifier.padding(horizontal = 16.dp)) {
        repeat(count) {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)).background(tone))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth(0.7f).height(13.dp).clip(RoundedCornerShape(6.dp)).background(tone))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(0.4f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(tone))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- download sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(
    tracks: List<Track>,
    title: String?,
    initialFormat: DownloadFormat,
    onDismiss: () -> Unit,
    onConfirm: (DownloadFormat) -> Unit
) {
    var format by remember { mutableStateOf(initialFormat) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Artwork(tracks.first().thumbUrl, 60.dp, corner = 14.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (tracks.size > 1) "Download playlist" else "Download", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (tracks.size > 1) "${title ?: "Playlist"} · ${tracks.size} tracks" else "${tracks[0].title} · ${tracks[0].artist}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("FORMAT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DownloadFormat.entries.forEach { f ->
                    FormatTile(
                        f,
                        selected = f == format,
                        onClick = { format = f },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Saved to Music/Muzice — visible to your music player.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { onConfirm(format) },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Outlined.Download, null)
                Spacer(Modifier.width(8.dp))
                Text(if (tracks.size > 1) "Download ${tracks.size} tracks" else "Download", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun FormatTile(f: DownloadFormat, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(if (selected) 2.dp else 1.dp, if (selected) primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Icon(
            if (f == DownloadFormat.M4A) Icons.Filled.GraphicEq else Icons.Filled.Radio, null,
            tint = if (selected) primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Text(f.label, style = MaterialTheme.typography.titleMedium, color = if (selected) primary else MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(2.dp))
        Text(
            if (f == DownloadFormat.M4A) "Plays everywhere · title, artist & cover" else "Best quality · YouTube's original stream",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
