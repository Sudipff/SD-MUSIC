package com.sdmusic.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Container-based responsive layout classes calculated from [androidx.compose.foundation.layout.BoxWithConstraints]
 * so the app adapts fluidly across compact phones, landscape phones, foldables, tablets, and split-screen windows.
 */
enum class SdWidthClass {
    NARROW,   // < 360.dp (small phones / narrow split-screen)
    COMPACT,  // 360.dp..599.dp (standard handheld phones)
    MEDIUM,   // 600.dp..839.dp (landscape phones, foldables, small tablets)
    EXPANDED  // >= 840.dp (tablets, ChromeOS, desktop windows)
}

object SdBreakpoints {
    val COMPACT_MIN: Dp = 360.dp
    val MEDIUM_MIN: Dp = 600.dp
    val EXPANDED_MIN: Dp = 840.dp
    val REFERENCE_PHONE_WIDTH: Dp = 412.dp
}

val LocalUseNavigationRail = compositionLocalOf { false }

@Immutable
data class SdResponsiveSpec(
    val widthClass: SdWidthClass,
    val maxWidth: Dp,
    val maxHeight: Dp,
    val isLandscape: Boolean,
    val isShortScreen: Boolean,
    val scaleFactor: Float,
    val horizontalMargin: Dp,
    val screenPadding: Dp,
    val headerHorizontalMargin: Dp,
    val sectionSpacing: Dp,
    val itemSpacing: Dp,
    val cardPadding: Dp,
    val contentMaxWidth: Dp,
    val detailMaxWidth: Dp,
    val formMaxWidth: Dp,
    val overlayMaxWidth: Dp,
    val trackColumns: Int,
    val shelfCardSize: Dp,
    val artistCircleSize: Dp,
    val artistColumnWidth: Dp,
    val heroArtSize: Dp
) {
    val isNarrow: Boolean get() = widthClass == SdWidthClass.NARROW
    val isCompactOrNarrow: Boolean get() = widthClass == SdWidthClass.NARROW || widthClass == SdWidthClass.COMPACT
    val isMediumOrExpanded: Boolean get() = widthClass == SdWidthClass.MEDIUM || widthClass == SdWidthClass.EXPANDED
    val isExpanded: Boolean get() = widthClass == SdWidthClass.EXPANDED
    val isLandscapeCompactPhone: Boolean get() = isLandscape && maxWidth >= 520.dp && maxHeight < 520.dp
    val useNavigationRail: Boolean get() = (isLandscape && maxWidth >= 520.dp) || isMediumOrExpanded

    fun proportionalDp(base: Dp, min: Dp, max: Dp): Dp = (base * scaleFactor).coerceIn(min, max)
}

fun calculateResponsiveSpec(maxWidth: Dp, maxHeight: Dp): SdResponsiveSpec {
    val widthClass = when {
        maxWidth < SdBreakpoints.COMPACT_MIN -> SdWidthClass.NARROW
        maxWidth < SdBreakpoints.MEDIUM_MIN -> SdWidthClass.COMPACT
        maxWidth < SdBreakpoints.EXPANDED_MIN -> SdWidthClass.MEDIUM
        else -> SdWidthClass.EXPANDED
    }
    val isLandscape = maxWidth > maxHeight
    val isShortScreen = maxHeight < 680.dp

    // Smooth proportional scaling ratio clamped to prevent distortion on tiny or ultra-wide screens.
    val rawScale = if (SdBreakpoints.REFERENCE_PHONE_WIDTH.value > 0f) {
        maxWidth.value / SdBreakpoints.REFERENCE_PHONE_WIDTH.value
    } else {
        1f
    }
    val scaleFactor = rawScale.coerceIn(0.88f, 1.18f)

    val horizontalMargin = (8.dp * scaleFactor).coerceIn(6.dp, 20.dp)
    val screenPadding = (14.dp * scaleFactor).coerceIn(10.dp, 24.dp)
    val headerHorizontalMargin = when (widthClass) {
        SdWidthClass.NARROW -> 6.dp
        SdWidthClass.COMPACT -> 10.dp
        SdWidthClass.MEDIUM -> 16.dp
        SdWidthClass.EXPANDED -> 22.dp
    }
    val baseSectionSpacing = (14.dp * scaleFactor).coerceIn(12.dp, 20.dp)
    val sectionSpacing = if (isLandscape && isShortScreen) 12.dp else baseSectionSpacing
    val itemSpacing = (10.dp * scaleFactor).coerceIn(8.dp, 16.dp)
    val cardPadding = (12.dp * scaleFactor).coerceIn(10.dp, 18.dp)

    // Defined maximum content widths per breakpoint to prevent horizontal over-stretching.
    val contentMaxWidth = when (widthClass) {
        SdWidthClass.NARROW, SdWidthClass.COMPACT -> maxWidth
        SdWidthClass.MEDIUM -> 780.dp.coerceAtMost(maxWidth)
        SdWidthClass.EXPANDED -> 1080.dp.coerceAtMost(maxWidth)
    }
    val detailMaxWidth = when (widthClass) {
        SdWidthClass.NARROW, SdWidthClass.COMPACT -> maxWidth
        SdWidthClass.MEDIUM -> 720.dp.coerceAtMost(maxWidth)
        SdWidthClass.EXPANDED -> 880.dp.coerceAtMost(maxWidth)
    }
    val formMaxWidth = when (widthClass) {
        SdWidthClass.NARROW, SdWidthClass.COMPACT -> maxWidth
        SdWidthClass.MEDIUM -> 560.dp.coerceAtMost(maxWidth)
        SdWidthClass.EXPANDED -> 640.dp.coerceAtMost(maxWidth)
    }
    val overlayMaxWidth = when (widthClass) {
        SdWidthClass.NARROW, SdWidthClass.COMPACT -> maxWidth
        SdWidthClass.MEDIUM -> 600.dp.coerceAtMost(maxWidth)
        SdWidthClass.EXPANDED -> 640.dp.coerceAtMost(maxWidth)
    }

    val trackColumns = when {
        widthClass == SdWidthClass.NARROW || widthClass == SdWidthClass.COMPACT -> {
            if (isLandscape && maxWidth >= 520.dp) 2 else 1
        }
        widthClass == SdWidthClass.MEDIUM -> 2
        else -> 3
    }

    val shelfCardSize = if (isLandscape && isShortScreen) {
        (maxHeight * 0.34f).coerceIn(112.dp, 136.dp)
    } else {
        (142.dp * scaleFactor).coerceIn(116.dp, 176.dp)
    }
    val artistCircleSize = if (isLandscape && isShortScreen) {
        74.dp
    } else {
        (80.dp * scaleFactor).coerceIn(68.dp, 104.dp)
    }
    val artistColumnWidth = artistCircleSize + 12.dp
    val heroArtSize = if (isLandscape && isShortScreen) {
        84.dp
    } else {
        (96.dp * scaleFactor).coerceIn(76.dp, 136.dp)
    }

    return SdResponsiveSpec(
        widthClass = widthClass,
        maxWidth = maxWidth,
        maxHeight = maxHeight,
        isLandscape = isLandscape,
        isShortScreen = isShortScreen,
        scaleFactor = scaleFactor,
        horizontalMargin = horizontalMargin,
        screenPadding = screenPadding,
        headerHorizontalMargin = headerHorizontalMargin,
        sectionSpacing = sectionSpacing,
        itemSpacing = itemSpacing,
        cardPadding = cardPadding,
        contentMaxWidth = contentMaxWidth,
        detailMaxWidth = detailMaxWidth,
        formMaxWidth = formMaxWidth,
        overlayMaxWidth = overlayMaxWidth,
        trackColumns = trackColumns,
        shelfCardSize = shelfCardSize,
        artistCircleSize = artistCircleSize,
        artistColumnWidth = artistColumnWidth,
        heroArtSize = heroArtSize
    )
}
