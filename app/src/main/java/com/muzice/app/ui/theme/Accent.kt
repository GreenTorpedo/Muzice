package com.muzice.app.ui.theme

import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.muzice.app.ui.components.artUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Raw colours picked from artwork, keyed by URL, so each cover is analysed once. */
private val swatchCache = ConcurrentHashMap<String, Int>()

/**
 * The colour of a piece of artwork, tuned to read well as a glow on the current
 * theme, animated when the artwork changes. Falls back to the brand green.
 */
@Composable
fun rememberArtworkAccent(url: String?, fallback: Color = MaterialTheme.colorScheme.primary): State<Color> {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var raw by remember { mutableStateOf<Int?>(url?.let { swatchCache[it] }) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) { raw = null; return@LaunchedEffect }
        raw = swatchCache[url] ?: withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(artUrl(url, 160))
                    .size(128)
                    .allowHardware(false) // Palette needs to read the pixels
                    .build()
                val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                    ?: return@runCatching null
                val p = Palette.from(bitmap).maximumColorCount(16).generate()
                (p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch)?.rgb
            }.getOrNull()?.also { swatchCache[url] = it }
        }
    }
    val target = raw?.let { tune(it, dark) } ?: fallback
    return animateColorAsState(target, tween(700), label = "accent")
}

/** Keeps the hue but forces enough saturation and the right lightness for the theme. */
private fun tune(argb: Int, dark: Boolean): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(argb, hsl)
    // Near-grey covers (black-and-white photos) would give a muddy glow; keep them neutral but bright enough.
    hsl[1] = if (hsl[1] < 0.12f) hsl[1] else hsl[1].coerceIn(0.45f, 0.9f)
    hsl[2] = if (dark) hsl[2].coerceIn(0.52f, 0.68f) else hsl[2].coerceIn(0.32f, 0.44f)
    return Color(ColorUtils.HSLToColor(hsl))
}

/** Text/icon colour that stays readable on top of [color]. */
fun Color.readableOn(): Color = if (luminance() > 0.45f) NearBlack else Color.White

/** Mixes two colours; [t] = 0 gives this colour, 1 gives [other]. */
fun Color.mix(other: Color, t: Float): Color = Color(ColorUtils.blendARGB(toArgb(), other.toArgb(), t))
