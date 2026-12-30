package com.sdmusic.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun rememberSdShimmerBrush(
    onDarkSurface: Boolean = false
): Brush {
    val baseColor = if (onDarkSurface) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val highlightColor = if (onDarkSurface) {
        Color.White.copy(alpha = 0.30f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f).let { tint ->
            val v = MaterialTheme.colorScheme.surfaceVariant
            Color(
                red = (v.red + (1f - v.red) * 0.22f).coerceIn(0f, 1f),
                green = (v.green + (1f - v.green) * 0.22f).coerceIn(0f, 1f),
                blue = (v.blue + (1f - v.blue) * 0.22f).coerceIn(0f, 1f),
                alpha = 0.88f
            ).let { brighter ->
                if (tint.alpha > 0f) brighter else v
            }
        }
    }
    val shimmerColors = remember(baseColor, highlightColor) {
        listOf(baseColor, highlightColor, baseColor)
    }

    val transition = rememberInfiniteTransition(label = "sd_shimmer_transition")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sd_shimmer_offset"
    )

    val startX = -420f + 1600f * progress
    val endX = startX + 420f
    return Brush.linearGradient(
        colors = shimmerColors,
        start = Offset(startX, 0f),
        end = Offset(endX, 240f)
    )
}

@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    brush: Brush = rememberSdShimmerBrush()
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
    )
}

@Composable
fun ShimmerTrackRow(
    brush: Brush,
    hPad: Dp = 16.dp,
    artSize: Dp = 52.dp,
    showTrailingAction: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = hPad, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ShimmerBox(
            modifier = Modifier.size(artSize),
            shape = RoundedCornerShape(10.dp),
            brush = brush
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .height(14.dp),
                shape = RoundedCornerShape(6.dp),
                brush = brush
            )
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth(0.44f)
                    .height(11.dp),
                shape = RoundedCornerShape(6.dp),
                brush = brush
            )
        }
        if (showTrailingAction) {
            ShimmerBox(
                modifier = Modifier.size(20.dp),
                shape = CircleShape,
                brush = brush
            )
        }
    }
}

@Composable
fun ShimmerArtistsRail(
    brush: Brush,
    hPad: Dp = 16.dp,
    count: Int = 5
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShimmerBox(
            modifier = Modifier
                .padding(horizontal = hPad)
                .width(164.dp)
                .height(22.dp),
            shape = RoundedCornerShape(8.dp),
            brush = brush
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = hPad),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            userScrollEnabled = false
        ) {
            items(count) {
                Column(
                    modifier = Modifier.width(96.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShimmerBox(
                        modifier = Modifier.size(92.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                    ShimmerBox(
                        modifier = Modifier
                            .width(72.dp)
                            .height(12.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                    ShimmerBox(
                        modifier = Modifier
                            .width(46.dp)
                            .height(10.dp),
                        shape = RoundedCornerShape(5.dp),
                        brush = brush
                    )
                }
            }
        }
    }
}

@Composable
fun ShimmerSquareShelf(
    brush: Brush,
    hPad: Dp = 16.dp,
    cardSize: Dp = 144.dp,
    count: Int = 4
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ShimmerBox(
            modifier = Modifier
                .padding(horizontal = hPad)
                .width(148.dp)
                .height(22.dp),
            shape = RoundedCornerShape(8.dp),
            brush = brush
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = hPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            items(count) {
                Column(
                    modifier = Modifier.width(cardSize),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShimmerBox(
                        modifier = Modifier.size(cardSize),
                        shape = RoundedCornerShape(14.dp),
                        brush = brush
                    )
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.82f)
                            .height(13.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.56f)
                            .height(11.dp),
                        shape = RoundedCornerShape(5.dp),
                        brush = brush
                    )
                }
            }
        }
    }
}

@Composable
fun ShimmerHomeInitialFeedSkeleton(
    hPad: Dp,
    brush: Brush,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Song Mixes Header Skeleton
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = hPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ShimmerBox(
                    modifier = Modifier
                        .width(136.dp)
                        .height(24.dp),
                    shape = RoundedCornerShape(8.dp),
                    brush = brush
                )
                ShimmerBox(
                    modifier = Modifier
                        .width(172.dp)
                        .height(12.dp),
                    shape = RoundedCornerShape(6.dp),
                    brush = brush
                )
            }
            ShimmerBox(
                modifier = Modifier
                    .width(92.dp)
                    .height(38.dp),
                shape = RoundedCornerShape(14.dp),
                brush = brush
            )
        }

        // Song Mixes Track Rows Skeleton
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(5) {
                ShimmerTrackRow(brush = brush, hPad = hPad)
            }
        }

        // Artists to explore Skeleton
        ShimmerArtistsRail(brush = brush, hPad = hPad)

        // Square Shelf Skeleton
        ShimmerSquareShelf(brush = brush, hPad = hPad)
    }
}

@Composable
fun ShimmerMetadataCardSkeleton(
    glassStyle: Boolean = false,
    modifier: Modifier = Modifier
) {
    val brush = rememberSdShimmerBrush(onDarkSurface = glassStyle)
    val containerColor = if (glassStyle) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface
    val borderColor = if (glassStyle) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("metadata_shimmer_skeleton")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ShimmerBox(
                modifier = Modifier
                    .width(110.dp)
                    .height(12.dp),
                shape = RoundedCornerShape(6.dp),
                brush = brush
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShimmerBox(
                    modifier = Modifier.size(72.dp),
                    shape = RoundedCornerShape(12.dp),
                    brush = brush
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .height(16.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.52f)
                            .height(13.dp),
                        shape = RoundedCornerShape(6.dp),
                        brush = brush
                    )
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.40f)
                            .height(11.dp),
                        shape = RoundedCornerShape(5.dp),
                        brush = brush
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ShimmerBox(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    brush = brush
                )
                ShimmerBox(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    brush = brush
                )
            }
        }
    }
}

@Composable
fun ShimmerSearchListSkeleton(
    itemCount: Int = 7,
    hPad: Dp = 16.dp,
    modifier: Modifier = Modifier
) {
    val brush = rememberSdShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("search_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        repeat(itemCount) {
            ShimmerTrackRow(
                brush = brush,
                hPad = hPad,
                artSize = 54.dp,
                showTrailingAction = true
            )
        }
    }
}

@Composable
fun ShimmerDetailScreenSkeleton(
    isCircleHero: Boolean,
    heroArtSize: Dp,
    hPad: Dp,
    headerTopPad: Dp,
    bottomPad: Dp,
    maxContentWidth: Dp,
    modifier: Modifier = Modifier
) {
    val brush = rememberSdShimmerBrush()
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = maxContentWidth)
                .fillMaxSize()
                .testTag("detail_shimmer_skeleton"),
            contentPadding = PaddingValues(
                start = hPad,
                end = hPad,
                top = headerTopPad + 8.dp,
                bottom = bottomPad
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            item(key = "detail_hero_skeleton") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    tonalElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShimmerBox(
                                modifier = Modifier.size(heroArtSize),
                                shape = if (isCircleHero) CircleShape else RoundedCornerShape(16.dp),
                                brush = brush
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ShimmerBox(
                                    modifier = Modifier
                                        .width(64.dp)
                                        .height(11.dp),
                                    shape = RoundedCornerShape(5.dp),
                                    brush = brush
                                )
                                ShimmerBox(
                                    modifier = Modifier
                                        .fillMaxWidth(0.84f)
                                        .height(20.dp),
                                    shape = RoundedCornerShape(7.dp),
                                    brush = brush
                                )
                                ShimmerBox(
                                    modifier = Modifier
                                        .fillMaxWidth(0.58f)
                                        .height(14.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    brush = brush
                                )
                                ShimmerBox(
                                    modifier = Modifier
                                        .fillMaxWidth(0.45f)
                                        .height(12.dp),
                                    shape = RoundedCornerShape(5.dp),
                                    brush = brush
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ShimmerBox(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                shape = RoundedCornerShape(14.dp),
                                brush = brush
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                shape = RoundedCornerShape(14.dp),
                                brush = brush
                            )
                        }
                    }
                }
            }
            items(6) {
                ShimmerTrackRow(
                    brush = brush,
                    hPad = 4.dp,
                    artSize = 48.dp,
                    showTrailingAction = true
                )
            }
        }
    }
}

@Composable
fun ShimmerLyricsSkeleton(
    modifier: Modifier = Modifier
) {
    val brush = rememberSdShimmerBrush(onDarkSurface = true)
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 48.dp)
            .testTag("lyrics_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        val widths = listOf(0.78f, 0.56f, 0.88f, 0.64f, 0.72f, 0.48f)
        widths.forEach { fraction ->
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(24.dp),
                shape = RoundedCornerShape(10.dp),
                brush = brush
            )
        }
    }
}
