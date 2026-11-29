package com.muzice.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class ThemeMode { SYSTEM, LIGHT, DARK }

private val DarkColors = darkColorScheme(
    primary = NeonGreen,
    onPrimary = NearBlack,
    primaryContainer = Color(0xFF26331A),
    onPrimaryContainer = NeonGreenBright,
    inversePrimary = PrimaryLight,
    secondary = NeonGreenBright,
    onSecondary = NearBlack,
    secondaryContainer = Color(0xFF1C1C20),
    onSecondaryContainer = OnDark,
    tertiary = NeonGreenBright,
    onTertiary = NearBlack,
    tertiaryContainer = Color(0xFF1C1C20),
    onTertiaryContainer = OnDark,
    background = BgDark,
    onBackground = OnDark,
    surface = SurfaceDark,
    onSurface = OnDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnDarkDim,
    surfaceTint = NeonGreen,
    surfaceDim = BgDark,
    surfaceBright = Color(0xFF2A2A2F),
    surfaceContainerLowest = BgDark,
    surfaceContainerLow = Color(0xFF0E0E10),
    surfaceContainer = Color(0xFF141416),
    surfaceContainerHigh = SurfaceVariantDark,
    surfaceContainerHighest = Color(0xFF242428),
    inverseSurface = OnDark,
    inverseOnSurface = Color(0xFF18181A),
    // Material draws chip, text-field, segmented and outlined-button borders with `outline`;
    // a translucent hairline made those invisible. Hairline dividers use `outlineVariant`.
    outline = Color(0xFF3C3C42),
    outlineVariant = GlassStrokeDark,
    error = Color(0xFFFF8A7A),
    onError = Color(0xFF3A0B05),
    errorContainer = Color(0xFF4A1610),
    onErrorContainer = Color(0xFFFFDAD4),
    scrim = Color.Black
)

private val LightColors = lightColorScheme(
    primary = PrimaryLight,
    onPrimary = SurfaceLight,
    primaryContainer = Color(0xFFDFF3C8),
    onPrimaryContainer = Color(0xFF182607),
    inversePrimary = NeonGreen,
    secondary = NeonGreenDeep,
    onSecondary = SurfaceLight,
    secondaryContainer = Color(0xFFE4E8DE),
    onSecondaryContainer = Color(0xFF1B1E17),
    tertiary = NeonGreenDeep,
    onTertiary = SurfaceLight,
    tertiaryContainer = Color(0xFFE4E8DE),
    onTertiaryContainer = Color(0xFF1B1E17),
    background = BgLight,
    onBackground = OnLight,
    surface = SurfaceLight,
    onSurface = OnLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnLightDim,
    surfaceTint = PrimaryLight,
    surfaceDim = Color(0xFFE0E3DC),
    surfaceBright = SurfaceLight,
    surfaceContainerLowest = SurfaceLight,
    surfaceContainerLow = Color(0xFFFAFBF8),
    surfaceContainer = Color(0xFFF1F3EE),
    surfaceContainerHigh = SurfaceVariantLight,
    surfaceContainerHighest = Color(0xFFE0E3DB),
    inverseSurface = Color(0xFF1A1B18),
    inverseOnSurface = Color(0xFFF2F3EF),
    outline = Color(0xFFB3B8AE),
    outlineVariant = GlassStrokeLight,
    error = Color(0xFFC4372A),
    onError = SurfaceLight,
    errorContainer = Color(0xFFFFDAD4),
    onErrorContainer = Color(0xFF410002),
    scrim = Color.Black
)

private val base = Typography()
private val MuziceType = base.copy(
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontWeight = FontWeight.Medium),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
)

@Composable
fun MuziceTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val colors = if (dark) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, typography = MuziceType) {
        // Screens sit on a transparent Scaffold, which can't derive a content color, so
        // uncolored Text/Icon fell back to black — invisible on the dark background.
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}
