package com.sdmusic.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Container-based responsive layout classes calculated from [androidx.compose.foundation.layout.BoxWithConstraints]
 * so the app adapts fluidly across compact phones, standard phones, foldables, tablets, and split-screen windows.
 */
enum class SdWidthClass {
    NARROW,   // < 360.dp (small phones / narrow split-screen)
    COMPACT,  // 360.dp..599.dp (standard handheld phones)
    MEDIUM,   // 600.dp..839.dp (landscape phones, foldables, small tablets)
    EXPANDED  // >= 840.dp (tablets, ChromeOS, desktop windows)
}

@Immutable
data class SdResponsiveSpec(
    val widthClass: SdWidthClass,
    val maxWidth: Dp,
    val maxHeight: Dp,
    val isLandscape: Boolean,
    val horizontalMargin: Dp,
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
}

fun calculateResponsiveSpec(maxWidth: Dp, maxHeight: Dp): SdResponsiveSpec {
    val widthClass = when {
        maxWidth < 360.dp -> SdWidthClass.NARROW
        maxWidth < 600.dp -> SdWidthClass.COMPACT
        maxWidth < 840.dp -> SdWidthClass.MEDIUM
        else -> SdWidthClass.EXPANDED
    }
    val isLandscape = maxWidth > maxHeight

    // Tight, modern side margins that scale gently with screen width
    val horizontalMargin = when (widthClass) {
        SdWidthClass.NARROW -> 6.dp
        SdWidthClass.COMPACT -> 8.dp
        SdWidthClass.MEDIUM -> 12.dp
        SdWidthClass.EXPANDED -> 16.dp
    }
    val headerHorizontalMargin = when (widthClass) {
        SdWidthClass.NARROW -> 6.dp
        SdWidthClass.COMPACT -> 8.dp
        SdWidthClass.MEDIUM -> 12.dp
        SdWidthClass.EXPANDED -> 16.dp
    }
    val sectionSpacing = when (widthClass) {
        SdWidthClass.NARROW -> 12.dp
        SdWidthClass.COMPACT -> 14.dp
        SdWidthClass.MEDIUM -> 16.dp
        SdWidthClass.EXPANDED -> 18.dp
    }
    val itemSpacing = when (widthClass) {
        SdWidthClass.NARROW -> 8.dp
        SdWidthClass.COMPACT -> 10.dp
        SdWidthClass.MEDIUM -> 12.dp
        SdWidthClass.EXPANDED -> 14.dp
    }
    val cardPadding = when (widthClass) {
        SdWidthClass.NARROW -> 10.dp
        SdWidthClass.COMPACT -> 12.dp
        SdWidthClass.MEDIUM -> 14.dp
        SdWidthClass.EXPANDED -> 16.dp
    }
    val contentMaxWidth = when (widthClass) {
        SdWidthClass.NARROW, SdWidthClass.COMPACT -> maxWidth
        SdWidthClass.MEDIUM -> 880.dp
        SdWidthClass.EXPANDED -> 1160.dp
    }
    val trackColumns = when (widthClass) {
        SdWidthClass.NARROW, SdWidthClass.COMPACT -> 1
        SdWidthClass.MEDIUM, SdWidthClass.EXPANDED -> 2
    }
    val shelfCardSize = when (widthClass) {
        SdWidthClass.NARROW -> (maxWidth * 0.36f).coerceIn(112.dp, 130.dp)
        SdWidthClass.COMPACT -> (maxWidth * 0.36f).coerceIn(128.dp, 152.dp)
        SdWidthClass.MEDIUM -> 156.dp
        SdWidthClass.EXPANDED -> 168.dp
    }
    val artistCircleSize = when (widthClass) {
        SdWidthClass.NARROW -> 72.dp
        SdWidthClass.COMPACT -> 82.dp
        SdWidthClass.MEDIUM -> 92.dp
        SdWidthClass.EXPANDED -> 100.dp
    }
    val artistColumnWidth = artistCircleSize + 12.dp
    val heroArtSize = when (widthClass) {
        SdWidthClass.NARROW -> 78.dp
        SdWidthClass.COMPACT -> 96.dp
        SdWidthClass.MEDIUM -> 112.dp
        SdWidthClass.EXPANDED -> 128.dp
    }

    return SdResponsiveSpec(
        widthClass = widthClass,
        maxWidth = maxWidth,
        maxHeight = maxHeight,
        isLandscape = isLandscape,
        horizontalMargin = horizontalMargin,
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
