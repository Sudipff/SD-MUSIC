package com.sdmusic.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sdmusic.app.ui.viewmodel.MusicScreen

@Immutable
enum class SkeletonRouteKey {
    HOME,
    MIX,
    ANALYTICS,
    LIBRARY,
    SEARCH,
    NOW_PLAYING,
    ALBUM,
    ARTIST,
    PLAYLIST,
    SETTINGS,
    LISTEN_TOGETHER,
    NOTIFICATIONS
}

@Immutable
data class RouteSkeletonSpec(
    val route: SkeletonRouteKey,
    val hPad: Dp = 16.dp,
    val headerTopPad: Dp = 0.dp,
    val bottomPad: Dp = 24.dp,
    val maxContentWidth: Dp = 1080.dp,
    val heroSize: Dp = 116.dp,
    val columnCount: Int = 2,
    val isLandscape: Boolean = false,
    val isLandscapeCompact: Boolean = false,
    val searchFilter: String = "",
    val itemCount: Int = 6,
    val onDarkSurface: Boolean = false,
    val showHeaderPlaceholder: Boolean = false
)

/** Maps every [MusicScreen] route to its dedicated [SkeletonRouteKey]. */
fun MusicScreen.toSkeletonRouteKey(): SkeletonRouteKey = when (this) {
    is MusicScreen.Home, is MusicScreen.Gaana -> SkeletonRouteKey.HOME
    is MusicScreen.Mix -> SkeletonRouteKey.MIX
    is MusicScreen.Analytics -> SkeletonRouteKey.ANALYTICS
    is MusicScreen.Library -> SkeletonRouteKey.LIBRARY
    is MusicScreen.Search, is MusicScreen.SearchResults -> SkeletonRouteKey.SEARCH
    is MusicScreen.NowPlaying -> SkeletonRouteKey.NOW_PLAYING
    is MusicScreen.Album -> SkeletonRouteKey.ALBUM
    is MusicScreen.Artist -> SkeletonRouteKey.ARTIST
    is MusicScreen.Playlist -> SkeletonRouteKey.PLAYLIST
    is MusicScreen.Settings -> SkeletonRouteKey.SETTINGS
    is MusicScreen.ListenTogether -> SkeletonRouteKey.LISTEN_TOGETHER
    is MusicScreen.Notifications -> SkeletonRouteKey.NOTIFICATIONS
}

private typealias RouteSkeletonRenderer = @Composable (RouteSkeletonSpec, Modifier) -> Unit

private val ROUTE_SKELETON_RENDERERS: Map<SkeletonRouteKey, RouteSkeletonRenderer> = mapOf(
    SkeletonRouteKey.HOME to { spec, modifier -> HomeRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.MIX to { spec, modifier -> MixRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.ANALYTICS to { spec, modifier -> AnalyticsRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.LIBRARY to { spec, modifier -> LibraryRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.SEARCH to { spec, modifier -> SearchRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.NOW_PLAYING to { spec, modifier -> NowPlayingRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.ALBUM to { spec, modifier -> AlbumRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.ARTIST to { spec, modifier -> ArtistRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.PLAYLIST to { spec, modifier -> PlaylistRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.SETTINGS to { spec, modifier -> SettingsRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.LISTEN_TOGETHER to { spec, modifier -> ListenTogetherRouteSkeleton(spec, modifier) },
    SkeletonRouteKey.NOTIFICATIONS to { spec, modifier -> NotificationsRouteSkeleton(spec, modifier) }
)

/**
 * Dynamic skeleton loader that maps each route key to its own custom placeholder layout
 * mirroring the real UI structure of that screen.
 */
@Composable
fun RouteSkeletonLoader(
    route: SkeletonRouteKey,
    spec: RouteSkeletonSpec = RouteSkeletonSpec(route = route),
    modifier: Modifier = Modifier
) {
    val renderer = ROUTE_SKELETON_RENDERERS.getValue(route)
    renderer(spec, modifier)
}

@Composable
fun RouteSkeletonLoader(
    screen: MusicScreen,
    spec: RouteSkeletonSpec = RouteSkeletonSpec(route = screen.toSkeletonRouteKey()),
    modifier: Modifier = Modifier
) {
    RouteSkeletonLoader(route = screen.toSkeletonRouteKey(), spec = spec, modifier = modifier)
}

@Composable
fun PlaylistTrackRowsSkeleton(
    itemCount: Int = 6,
    hPad: Dp = 16.dp,
    modifier: Modifier = Modifier
) {
    val brush = rememberSdShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("playlist_tracks_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        repeat(itemCount) {
            ShimmerTrackRow(brush = brush, hPad = hPad, artSize = 50.dp, showTrailingAction = true)
        }
    }
}

@Composable
private fun HomeRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (spec.showHeaderPlaceholder) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spec.hPad, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ShimmerBox(modifier = Modifier.size(38.dp), shape = CircleShape, brush = brush)
                ShimmerBox(modifier = Modifier.width(60.dp).height(34.dp), shape = CircleShape, brush = brush)
                ShimmerBox(modifier = Modifier.width(74.dp).height(34.dp), shape = CircleShape, brush = brush)
                Spacer(modifier = Modifier.weight(1f))
                ShimmerBox(modifier = Modifier.width(88.dp).height(40.dp), shape = CircleShape, brush = brush)
            }
        }
        ShimmerHomeInitialFeedSkeleton(hPad = spec.hPad, brush = brush)
    }
}

@Composable
private fun MixRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    val cols = spec.columnCount.coerceAtLeast(1)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spec.hPad)
            .testTag("mix_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        repeat(4) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                repeat(cols) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(brush)
                    ) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            ShimmerBox(
                                modifier = Modifier.fillMaxWidth(0.70f).height(13.dp),
                                shape = RoundedCornerShape(5.dp),
                                brush = brush
                            )
                            ShimmerBox(
                                modifier = Modifier.fillMaxWidth(0.45f).height(10.dp),
                                shape = RoundedCornerShape(5.dp),
                                brush = brush
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = spec.maxContentWidth)
                .fillMaxSize()
                .testTag("analytics_shimmer_skeleton"),
            contentPadding = PaddingValues(
                start = spec.hPad,
                end = spec.hPad,
                top = spec.headerTopPad + 8.dp,
                bottom = spec.bottomPad
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false
        ) {
            item(key = "analytics_hero_skeleton") {
                ShimmerBox(
                    modifier = Modifier.fillMaxWidth().height(148.dp),
                    shape = RoundedCornerShape(22.dp),
                    brush = brush
                )
            }
            item(key = "analytics_ranges_skeleton") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) {
                        ShimmerBox(
                            modifier = Modifier.width(66.dp).height(34.dp),
                            shape = CircleShape,
                            brush = brush
                        )
                    }
                }
            }
            item(key = "analytics_stats_skeleton") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            repeat(2) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ShimmerBox(modifier = Modifier.width(68.dp).height(11.dp), brush = brush)
                                        ShimmerBox(modifier = Modifier.width(92.dp).height(22.dp), brush = brush)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "analytics_chart_skeleton") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        val heights = listOf(0.45f, 0.72f, 0.56f, 0.92f, 0.64f, 0.80f, 0.50f)
                        heights.forEach { frac ->
                            ShimmerBox(
                                modifier = Modifier
                                    .width(18.dp)
                                    .fillMaxHeight(frac),
                                shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
                                brush = brush
                            )
                        }
                    }
                }
            }
            items(3) {
                ShimmerTrackRow(brush = brush, hPad = 0.dp, artSize = 48.dp)
            }
        }
    }
}

@Composable
private fun LibraryRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    val cols = spec.columnCount.coerceAtLeast(2)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spec.hPad)
            .testTag("library_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (spec.showHeaderPlaceholder) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ShimmerBox(modifier = Modifier.width(88.dp).height(26.dp), brush = brush)
                if (spec.isLandscape) {
                    repeat(4) {
                        ShimmerBox(modifier = Modifier.width(72.dp).height(32.dp), shape = CircleShape, brush = brush)
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                ShimmerBox(modifier = Modifier.width(86.dp).height(40.dp), shape = CircleShape, brush = brush)
            }
            if (!spec.isLandscape) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) {
                        ShimmerBox(modifier = Modifier.width(76.dp).height(34.dp), shape = CircleShape, brush = brush)
                    }
                }
            }
        }
        repeat(2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                repeat(cols.coerceAtMost(3)) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ShimmerBox(
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                            shape = RoundedCornerShape(14.dp),
                            brush = brush
                        )
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.76f).height(13.dp), brush = brush)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.48f).height(10.dp), brush = brush)
                    }
                }
            }
        }
        repeat(4) {
            ShimmerTrackRow(brush = brush, hPad = 0.dp, artSize = 50.dp)
        }
    }
}

@Composable
private fun SearchRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    val filterKey = spec.searchFilter.lowercase()
    val isArtistFilter = filterKey.contains("artist")
    val isVideoFilter = filterKey.contains("video")
    val cols = spec.columnCount.coerceAtLeast(1)

    @Composable
    fun SearchSkeletonResultItem(itemModifier: Modifier) {
        Row(
            modifier = itemModifier.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                isArtistFilter -> ShimmerBox(modifier = Modifier.size(54.dp), shape = CircleShape, brush = brush)
                isVideoFilter -> ShimmerBox(
                    modifier = Modifier.width(88.dp).height(50.dp),
                    shape = RoundedCornerShape(10.dp),
                    brush = brush
                )
                else -> ShimmerBox(modifier = Modifier.size(54.dp), shape = RoundedCornerShape(10.dp), brush = brush)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                ShimmerBox(modifier = Modifier.fillMaxWidth(0.70f).height(14.dp), brush = brush)
                ShimmerBox(
                    modifier = Modifier.fillMaxWidth(if (isArtistFilter) 0.36f else 0.48f).height(11.dp),
                    brush = brush
                )
            }
            if (!isArtistFilter) {
                ShimmerBox(modifier = Modifier.size(20.dp), shape = CircleShape, brush = brush)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spec.hPad)
            .testTag("search_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (cols >= 2) {
            val rows = (spec.itemCount + cols - 1) / cols
            repeat(rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    repeat(cols) {
                        SearchSkeletonResultItem(Modifier.weight(1f))
                    }
                }
            }
        } else {
            repeat(spec.itemCount) {
                SearchSkeletonResultItem(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun NowPlayingRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = true)
    val controlsColumn: @Composable (Modifier) -> Unit = { colModifier ->
        Column(
            modifier = colModifier,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShimmerBox(modifier = Modifier.fillMaxWidth().height(6.dp), shape = CircleShape, brush = brush)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ShimmerBox(modifier = Modifier.width(34.dp).height(10.dp), brush = brush)
                    ShimmerBox(modifier = Modifier.width(34.dp).height(10.dp), brush = brush)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShimmerBox(modifier = Modifier.size(44.dp), shape = CircleShape, brush = brush)
                ShimmerBox(modifier = Modifier.size(64.dp), shape = CircleShape, brush = brush)
                ShimmerBox(modifier = Modifier.size(44.dp), shape = CircleShape, brush = brush)
            }
            ShimmerBox(modifier = Modifier.fillMaxWidth().height(6.dp), shape = CircleShape, brush = brush)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShimmerBox(modifier = Modifier.size(42.dp), shape = CircleShape, brush = brush)
                ShimmerBox(modifier = Modifier.width(164.dp).height(44.dp), shape = CircleShape, brush = brush)
                ShimmerBox(modifier = Modifier.size(42.dp), shape = CircleShape, brush = brush)
            }
        }
    }

    if (spec.isLandscape) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = spec.hPad, vertical = 14.dp)
                .testTag("now_playing_shimmer_skeleton"),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ShimmerBox(
                modifier = Modifier
                    .weight(1.05f)
                    .fillMaxHeight(0.90f),
                shape = RoundedCornerShape(24.dp),
                brush = brush
            )
            controlsColumn(Modifier.weight(0.95f))
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 24.dp)
                .testTag("now_playing_shimmer_skeleton"),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = RoundedCornerShape(26.dp),
                brush = brush
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.72f).height(22.dp), brush = brush)
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.46f).height(14.dp), brush = brush)
                }
                repeat(3) {
                    ShimmerBox(modifier = Modifier.size(28.dp), shape = CircleShape, brush = brush)
                }
            }
            controlsColumn(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AlbumRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = spec.maxContentWidth)
                .fillMaxSize()
                .testTag("detail_shimmer_skeleton"),
            contentPadding = PaddingValues(
                start = spec.hPad,
                end = spec.hPad,
                top = spec.headerTopPad + 8.dp,
                bottom = spec.bottomPad
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            userScrollEnabled = false
        ) {
            item(key = "album_hero_skeleton") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    tonalElevation = 2.dp,
                    modifier = Modifier.testTag("album_shimmer_skeleton")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShimmerBox(
                                modifier = Modifier.size(spec.heroSize),
                                shape = RoundedCornerShape(16.dp),
                                brush = brush
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                ShimmerBox(modifier = Modifier.width(54.dp).height(11.dp), brush = brush)
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.86f).height(20.dp), brush = brush)
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.56f).height(14.dp), brush = brush)
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.68f).height(12.dp), brush = brush)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ShimmerBox(modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(14.dp), brush = brush)
                            ShimmerBox(modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(14.dp), brush = brush)
                        }
                    }
                }
            }
            // Numbered album track rows mirroring AlbumDetailScreen
            items(spec.itemCount.coerceAtLeast(6)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ShimmerBox(modifier = Modifier.width(20.dp).height(14.dp), shape = RoundedCornerShape(4.dp), brush = brush)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.66f).height(14.dp), brush = brush)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.42f).height(11.dp), brush = brush)
                    }
                    ShimmerBox(modifier = Modifier.width(34.dp).height(11.dp), brush = brush)
                    ShimmerBox(modifier = Modifier.size(20.dp), shape = CircleShape, brush = brush)
                }
            }
        }
    }
}

@Composable
private fun ArtistRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = spec.maxContentWidth)
                .fillMaxSize()
                .testTag("detail_shimmer_skeleton"),
            contentPadding = PaddingValues(
                start = spec.hPad,
                end = spec.hPad,
                top = spec.headerTopPad + 8.dp,
                bottom = spec.bottomPad
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false
        ) {
            item(key = "artist_hero_skeleton") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    tonalElevation = 2.dp,
                    modifier = Modifier.testTag("artist_shimmer_skeleton")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ShimmerBox(
                                modifier = Modifier.size(spec.heroSize),
                                shape = CircleShape,
                                brush = brush
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                ShimmerBox(modifier = Modifier.width(58.dp).height(11.dp), brush = brush)
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.78f).height(22.dp), brush = brush)
                                ShimmerBox(modifier = Modifier.fillMaxWidth(0.46f).height(12.dp), brush = brush)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShimmerBox(modifier = Modifier.fillMaxWidth().height(11.dp), brush = brush)
                            ShimmerBox(modifier = Modifier.fillMaxWidth(0.84f).height(11.dp), brush = brush)
                        }
                        ShimmerBox(
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            brush = brush
                        )
                    }
                }
            }
            item(key = "artist_top_songs_header_skeleton") {
                ShimmerBox(modifier = Modifier.width(116.dp).height(20.dp), brush = brush)
            }
            items(4) {
                ShimmerTrackRow(brush = brush, hPad = 2.dp, artSize = 48.dp, showTrailingAction = true)
            }
            item(key = "artist_albums_shelf_skeleton") {
                ShimmerSquareShelf(brush = brush, hPad = 0.dp, cardSize = 132.dp, count = 4)
            }
            item(key = "artist_related_rail_skeleton") {
                ShimmerArtistsRail(brush = brush, hPad = 0.dp, count = 5)
            }
        }
    }
}

@Composable
private fun PlaylistRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = spec.maxContentWidth)
                .fillMaxSize()
                .testTag("detail_shimmer_skeleton"),
            contentPadding = PaddingValues(
                start = spec.hPad,
                end = spec.hPad,
                top = spec.headerTopPad + 12.dp,
                bottom = spec.bottomPad
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            item(key = "playlist_hero_skeleton") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_shimmer_skeleton"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ShimmerBox(
                        modifier = Modifier.size((spec.heroSize + 44.dp).coerceAtMost(210.dp)),
                        shape = RoundedCornerShape(20.dp),
                        brush = brush
                    )
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.62f).height(22.dp), brush = brush)
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.42f).height(13.dp), brush = brush)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShimmerBox(modifier = Modifier.size(44.dp), shape = CircleShape, brush = brush)
                        ShimmerBox(modifier = Modifier.size(56.dp), shape = CircleShape, brush = brush)
                        ShimmerBox(modifier = Modifier.size(44.dp), shape = CircleShape, brush = brush)
                    }
                    ShimmerBox(
                        modifier = Modifier.fillMaxWidth().height(42.dp),
                        shape = CircleShape,
                        brush = brush
                    )
                }
            }
            items(spec.itemCount.coerceAtLeast(6)) {
                ShimmerTrackRow(brush = brush, hPad = 2.dp, artSize = 50.dp, showTrailingAction = true)
            }
        }
    }
}

@Composable
private fun SettingsRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spec.hPad)
            .testTag("settings_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        repeat(3) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShimmerBox(modifier = Modifier.width(104.dp).height(13.dp), brush = brush)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        repeat(3) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                ShimmerBox(modifier = Modifier.size(36.dp), shape = CircleShape, brush = brush)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.56f).height(14.dp), brush = brush)
                                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.76f).height(11.dp), brush = brush)
                                }
                                ShimmerBox(modifier = Modifier.width(42.dp).height(22.dp), shape = CircleShape, brush = brush)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListenTogetherRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spec.hPad)
            .testTag("listen_together_shimmer_skeleton"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ShimmerBox(modifier = Modifier.size(72.dp), shape = CircleShape, brush = brush)
        ShimmerBox(modifier = Modifier.width(172.dp).height(24.dp), brush = brush)
        ShimmerBox(modifier = Modifier.fillMaxWidth(0.78f).height(13.dp), brush = brush)
        ShimmerBox(modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp), brush = brush)
        if (spec.isLandscape) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ShimmerBox(modifier = Modifier.weight(1f).height(120.dp), shape = RoundedCornerShape(20.dp), brush = brush)
                ShimmerBox(modifier = Modifier.weight(1f).height(120.dp), shape = RoundedCornerShape(20.dp), brush = brush)
            }
        } else {
            ShimmerBox(modifier = Modifier.fillMaxWidth().height(108.dp), shape = RoundedCornerShape(20.dp), brush = brush)
            ShimmerBox(modifier = Modifier.fillMaxWidth().height(120.dp), shape = RoundedCornerShape(20.dp), brush = brush)
        }
    }
}

@Composable
private fun NotificationsRouteSkeleton(spec: RouteSkeletonSpec, modifier: Modifier) {
    val brush = rememberSdShimmerBrush(onDarkSurface = spec.onDarkSurface)
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .testTag("notifications_shimmer_skeleton"),
        contentPadding = PaddingValues(
            start = spec.hPad,
            end = spec.hPad,
            top = spec.headerTopPad + 10.dp,
            bottom = spec.bottomPad
        ),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        userScrollEnabled = false
    ) {
        items(spec.itemCount.coerceAtLeast(5)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                ShimmerBox(modifier = Modifier.size(52.dp), shape = CircleShape, brush = brush)
                Spacer(modifier = Modifier.width(16.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ShimmerBox(modifier = Modifier.width(96.dp).height(13.dp), brush = brush)
                        ShimmerBox(modifier = Modifier.width(64.dp).height(12.dp), brush = brush)
                    }
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.92f).height(20.dp), brush = brush)
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.68f).height(20.dp), brush = brush)
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.84f).height(12.dp), brush = brush)
                }
            }
        }
    }
}
