package com.sdmusic.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.ui.motion.SdMotion

val SdIndigo = Color(0xFF4F46E5)
val SdIndigoLight = Color(0xFF818CF8)
val SdViolet = Color(0xFF7C3AED)
val SdFuchsia = Color(0xFFD946EF)
val SdRose = Color(0xFFE11D48)

val SdDisplayFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal)
)

val SdBodyFontFamily = FontFamily(
    Font(R.font.inter, FontWeight.Normal)
)

val SdMusicTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.5).sp
    ),
    displayMedium = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        letterSpacing = (-0.25).sp
    ),
    displaySmall = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.2).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.15).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.5.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.1).sp
    ),
    titleMedium = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.5.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontFamily = SdDisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = SdBodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.5.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = SdBodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.15.sp
    ),
    bodySmall = TextStyle(
        fontFamily = SdBodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelLarge = TextStyle(
        fontFamily = SdBodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = SdBodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.25.sp
    ),
    labelSmall = TextStyle(
        fontFamily = SdBodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.3.sp
    )
)

private val LightColors = lightColorScheme(
    primary = SdIndigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = SdViolet,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF2E1065),
    tertiary = SdFuchsia,
    background = Color(0xFFEAF0F8),
    onBackground = Color(0xFF090F1E),
    surface = Color(0xFFF8FAFC),
    onSurface = Color(0xFF090F1E),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF334155),
    outline = Color(0xFFCBD5E1),
    error = SdRose,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8FD3FE),
    onPrimary = Color(0xFF0A1622),
    primaryContainer = Color(0xFF1A2A38),
    onPrimaryContainer = Color(0xFFD8F0FF),
    secondary = Color(0xFFA78BFA),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF2A1D42),
    onSecondaryContainer = Color(0xFFF3E8FF),
    tertiary = Color(0xFFE879F9),
    background = Color(0xFF0C0E12),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF14171D),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1C2028),
    onSurfaceVariant = Color(0xFFA8B0BC),
    outline = Color(0xFF2B313C),
    error = Color(0xFFFB7185),
    onError = Color(0xFF0F172A)
)

@Composable
private fun animateThemeColor(target: Color, label: String): Color {
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 280, easing = SdMotion.StandardEasing),
        label = label
    )
    return color
}

@Composable
private fun animatedColorScheme(target: ColorScheme): ColorScheme = target.copy(
    primary = animateThemeColor(target.primary, "theme_primary"),
    onPrimary = animateThemeColor(target.onPrimary, "theme_on_primary"),
    primaryContainer = animateThemeColor(target.primaryContainer, "theme_primary_container"),
    onPrimaryContainer = animateThemeColor(target.onPrimaryContainer, "theme_on_primary_container"),
    secondary = animateThemeColor(target.secondary, "theme_secondary"),
    background = animateThemeColor(target.background, "theme_background"),
    onBackground = animateThemeColor(target.onBackground, "theme_on_background"),
    surface = animateThemeColor(target.surface, "theme_surface"),
    onSurface = animateThemeColor(target.onSurface, "theme_on_surface"),
    surfaceVariant = animateThemeColor(target.surfaceVariant, "theme_surface_variant"),
    onSurfaceVariant = animateThemeColor(target.onSurfaceVariant, "theme_on_surface_variant"),
    outline = animateThemeColor(target.outline, "theme_outline")
)

val LocalLiquidGlassIntensity = androidx.compose.runtime.compositionLocalOf {
    MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY
}
val LocalLiquidGlassOpacity = androidx.compose.runtime.compositionLocalOf {
    MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY
}

private const val GLOBAL_FONT_SCALE_BOOST = 1.03f

@Composable
fun SdMusicTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    liquidGlassIntensity: Float = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY,
    liquidGlassOpacity: Float = MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val targetScheme = if (useDark) DarkColors else LightColors
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity) {
        Density(
            density = baseDensity.density,
            fontScale = (baseDensity.fontScale * GLOBAL_FONT_SCALE_BOOST).coerceAtMost(1.65f)
        )
    }

    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        androidx.compose.runtime.SideEffect {
            val activity = view.context.findActivityOrNull()
            activity?.window?.let { window ->
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDark
                    isAppearanceLightNavigationBars = !useDark
                }
            }
        }
    }

    val clampedGlassIntensity = if (liquidGlassIntensity.isFinite()) {
        liquidGlassIntensity.coerceIn(0f, 1.5f)
    } else {
        MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY
    }
    val clampedGlassOpacity = if (liquidGlassOpacity.isFinite()) {
        liquidGlassOpacity.coerceIn(0f, 1.0f)
    } else {
        MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY
    }
    val animatedGlassIntensity by animateFloatAsState(
        targetValue = clampedGlassIntensity,
        animationSpec = tween(durationMillis = 160),
        label = "global_liquid_glass_intensity"
    )
    val animatedGlassOpacity by animateFloatAsState(
        targetValue = clampedGlassOpacity,
        animationSpec = tween(durationMillis = 160),
        label = "global_liquid_glass_opacity"
    )
    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalLiquidGlassIntensity provides animatedGlassIntensity,
        LocalLiquidGlassOpacity provides animatedGlassOpacity
    ) {
        MaterialTheme(
            colorScheme = animatedColorScheme(targetScheme),
            typography = SdMusicTypography,
            content = content
        )
    }
}

private tailrec fun android.content.Context.findActivityOrNull(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}
