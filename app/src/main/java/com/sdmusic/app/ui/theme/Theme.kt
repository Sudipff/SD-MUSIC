package com.sdmusic.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.ui.motion.SdMotion

val SdIndigo = Color(0xFF4F46E5)
val SdIndigoLight = Color(0xFF818CF8)
val SdViolet = Color(0xFF7C3AED)
val SdFuchsia = Color(0xFFD946EF)
val SdRose = Color(0xFFE11D48)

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
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF8FAFC),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = SdRose,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = SdIndigoLight,
    onPrimary = Color(0xFF0F172A),
    primaryContainer = Color(0xFF312E81),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFA78BFA),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF3B0764),
    onSecondaryContainer = Color(0xFFF3E8FF),
    tertiary = Color(0xFFE879F9),
    background = Color(0xFF060A14),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF0F172A),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155),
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

@Composable
fun SdMusicTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val targetScheme = if (useDark) DarkColors else LightColors

    MaterialTheme(
        colorScheme = animatedColorScheme(targetScheme),
        typography = Typography(),
        content = content
    )
}
