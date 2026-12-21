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

val LocalUseNavigationRail = compositionLocalOf { false }

@Immutable
data class SdResponsiveSpec(
    val widthClass: SdWidthClass,
    val maxWidth: Dp,
    val maxHeight: Dp,
    val isLandscape: Boolean,
    val isShortScreen: Boolean,
    val horizontalMargin: Dp,
    val screenPadding: Dp,
    val headerHorizontalMargin: Dp,
    val sectionSpacing: Dp,
    val itemSpacing: Dp,
    val cardPadding: Dp,
    val contentMaxWidth: Dp,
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
}

fun calculateResponsiveSpec(maxWidth: Dp, maxHeight: Dp): SdResponsiveSpec {
    val widthClass = when {
        maxWidth < 360.dp -> SdWidthClass.NARROW
        maxWidth < 600.dp -> SdWidthClass.COMPACT
        maxWidth < 840.dp -> SdWidthClass.MEDIUM
        else -> SdWidthClass.EXPANDED
    }
    val isLandscape = maxWidth > maxHeight
    val isShortScreen = maxHeight < 680.dp

    val horizontalMargin = when (widthClass) {
        SdWidthClass.NARROW -> 6.dp
        SdWidthClass.COMPACT -> 8.dp
        SdWidthClass.MEDIUM -> 14.dp
        SdWidthClass.EXPANDED -> 20.dp
    }
    val screenPadding = when (widthClass) {
        SdWidthClass.NARROW -> 10.dp
        SdWidthClass.COMPACT -> 14.dp
        SdWidthClass.MEDIUM -> 18.dp
        SdWidthClass.EXPANDED -> 24.dp
    }
    val headerHorizontalMargin = when (widthClass) {
        SdWidthClass.NARROW -> 6.dp
        SdWidthClass.COMPACT -> 8.dp
        SdWidthClass.MEDIUM -> 14.dp
        SdWidthClass.EXPANDED -> 20.dp
    }
    val baseSectionSpacing = when (widthClass) {
        SdWidthClass.NARROW -> 12.dp
        SdWidthClass.COMPACT -> 14.dp
        SdWidthClass.MEDIUM -> 16.dp
        SdWidthClass.EXPANDED -> 20.dp
    }
    val sectionSpacing = if (isLandscape && isShortScreen) 12.dp else baseSectionSpacing
    val itemSpacing = when (widthClass) {
        SdWidthClass.NARROW -> 8.dp
        SdWidthClass.COMPACT -> 10.dp
        SdWidthClass.MEDIUM -> 12.dp
        SdWidthClass.EXPANDED -> 16.dp
    }
    val cardPadding = when (widthClass) {
        SdWidthClass.NARROW -> 10.dp
        SdWidthClass.COMPACT -> 12.dp
        SdWidthClass.MEDIUM -> 14.dp
        SdWidthClass.EXPANDED -> 18.dp
    }
    val contentMaxWidth = when (widthClass) {
        SdWidthClass.NARROW, SdWidthClass.COMPACT -> maxWidth
        SdWidthClass.MEDIUM -> 960.dp
        SdWidthClass.EXPANDED -> 1320.dp
    }
    val trackColumns = when {
        widthClass == SdWidthClass.NARROW || widthClass == SdWidthClass.COMPACT -> {
            if (isLandscape && maxWidth >= 520.dp) 2 else 1
        }
        widthClass == SdWidthClass.MEDIUM -> 2
        else -> 3
    }
    val shelfCardSize = if (isLandscape && isShortScreen) {
        (maxHeight * 0.34f).coerceIn(112.dp, 134.dp)
    } else {
        when (widthClass) {
            SdWidthClass.NARROW -> (maxWidth * 0.36f).coerceIn(108.dp, 126.dp)
            SdWidthClass.COMPACT -> (maxWidth * 0.36f).coerceIn(126.dp, 152.dp)
            SdWidthClass.MEDIUM -> 156.dp
            SdWidthClass.EXPANDED -> 172.dp
        }
    }
    val artistCircleSize = if (isLandscape && isShortScreen) {
        74.dp
    } else {
        when (widthClass) {
            SdWidthClass.NARROW -> 68.dp
            SdWidthClass.COMPACT -> 80.dp
            SdWidthClass.MEDIUM -> 92.dp
            SdWidthClass.EXPANDED -> 104.dp
        }
    }
    val artistColumnWidth = artistCircleSize + 12.dp
    val heroArtSize = if (isLandscape && isShortScreen) {
        84.dp
    } else {
        when (widthClass) {
            SdWidthClass.NARROW -> 76.dp
            SdWidthClass.COMPACT -> 94.dp
            SdWidthClass.MEDIUM -> 116.dp
            SdWidthClass.EXPANDED -> 136.dp
        }
    }

    return SdResponsiveSpec(
        widthClass = widthClass,
        maxWidth = maxWidth,
        maxHeight = maxHeight,
        isLandscape = isLandscape,
        isShortScreen = isShortScreen,
        horizontalMargin = horizontalMargin,
        screenPadding = screenPadding,
        headerHorizontalMargin = headerHorizontalMargin,
        sectionSpacing = sectionSpacing,
        itemSpacing = itemSpacing,
        cardPadding = cardPadding,
        contentMaxWidth = contentMaxWidth,
        trackColumns = trackColumns,
        shelfCardSize = shelfCardSize,
        artistCircleSize = artistCircleSize,
        artistColumnWidth = artistColumnWidth,
        heroArtSize = heroArtSize
    )
}
