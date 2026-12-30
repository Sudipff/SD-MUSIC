package com.sdmusic.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.personalization.CuratedMoodPlaylist
import com.sdmusic.app.ui.components.MixTileCard
import com.sdmusic.app.ui.components.MixTileCardData
import com.sdmusic.app.ui.components.buildIntelligentMixTiles
import com.sdmusic.app.ui.components.rememberSdShimmerBrush
import androidx.compose.foundation.lazy.rememberLazyListState
import com.sdmusic.app.ui.theme.GLASS_BLUR_RADIUS
import com.sdmusic.app.ui.theme.GlassContrastIcon
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.glassFrostedAlpha
import com.sdmusic.app.ui.theme.glassPrimaryTextColor
import com.sdmusic.app.ui.theme.glassSpecularStrength
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState

@Composable
fun MixScreen(
    uiState: MusicBrowserUiState,
    libraryState: UserLibraryState,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    hasActiveTrack: Boolean,
    onSelectMoodMix: (String) -> Unit,
    onPlayAllMixes: () -> Unit,
    onItemClick: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onStartRadio: (QueueTrack) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMoodPlaylist: (CuratedMoodPlaylist) -> Unit = {},
    onPlayTracks: (List<QueueTrack>, Int) -> Unit = { _, _ -> },
    onOpenAnalytics: () -> Unit = {},
    onOpenLiked: () -> Unit = {}
) {
    val isDark = isSdDarkTheme()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBlurState = rememberBackdropBlurState()
    val listState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(listState)
    val bgColor = MaterialTheme.colorScheme.background

    val mixTiles = remember(
        uiState.songMixes,
        uiState.recBatches,
        uiState.homeSections,
        uiState.failedVideoIds,
        libraryState.history,
        libraryState.likedTracks,
        libraryState.dislikedIds,
        libraryState.offlineIds
    ) {
        buildIntelligentMixTiles(uiState, libraryState)
    }

    val handleTileClick: (MixTileCardData) -> Unit = remember(onOpenLiked, onPlayTracks, onOpenMoodPlaylist, onPlayAllMixes) {
        { tile ->
            when {
                tile.id == "liked_music" -> {
                    if (tile.tracks.isNotEmpty()) {
                        onPlayTracks(tile.tracks, 0)
                    } else {
                        onOpenLiked()
                    }
                }
                tile.tracks.isNotEmpty() -> {
                    onPlayTracks(tile.tracks, 0)
                }
                tile.moodPlaylist != null -> {
                    onOpenMoodPlaylist(tile.moodPlaylist)
                }
                else -> {
                    onPlayAllMixes()
                }
            }
        }
    }

    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 54.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .testTag("mix_screen")
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val hPad = responsive.screenPadding
        val columnCount = if (maxWidth >= 600.dp) 4 else 3
        val gridRows = remember(mixTiles, columnCount) { mixTiles.chunked(columnCount) }

        val useNavRail = LocalUseNavigationRail.current
        val bottomClearance = navBottom + if (useNavRail) {
            if (hasActiveTrack) 84.dp else 16.dp
        } else if (hasActiveTrack) {
            if (responsive.isLandscapeCompactPhone) 86.dp else 146.dp
        } else {
            86.dp
        }

        val showInitialShimmer = uiState.recLoadingInitial &&
            uiState.songMixes.isEmpty() &&
            libraryState.history.isEmpty() &&
            libraryState.likedTracks.isEmpty()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .backdropBlurSource(headerBlurState, bgColor),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = responsive.contentMaxWidth)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    top = effectiveHeaderTopPad + 8.dp,
                    bottom = bottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (showInitialShimmer) {
                    item(key = "mix_loading_shimmer") {
                        val shimmerBrush = rememberSdShimmerBrush()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad)
                                .testTag("mix_shimmer_skeleton"),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            repeat(4) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    repeat(columnCount) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(shimmerBrush)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = gridRows,
                        key = { idx, row -> "mix_grid_row_${row.firstOrNull()?.id ?: idx}" }
                    ) { _, rowItems ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowItems.forEach { tile ->
                                MixTileCard(
                                    data = tile,
                                    onClick = { handleTileClick(tile) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat((columnCount - rowItems.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                // Bottom Explore Analytics CTA pill (inspired by reference screenshot)
                item(key = "mix_explore_analytics_cta") {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            onClick = onOpenAnalytics,
                            shape = CircleShape,
                            color = Color(0xFF1A1610),
                            border = BorderStroke(1.dp, Color(0xFF4A3D22)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("mix_explore_analytics_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = Color(0xFFFBBF24),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Explore Analytics",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFF5E6C8)
                                )
                            }
                        }
                    }
                }

                // Subtle centered footer
                item(key = "mix_footer") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "© 2026 SD Music v${BuildConfig.VERSION_NAME}",
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.42f),
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Personalized for your taste",
                            fontSize = 10.5.sp,
                            color = Color.White.copy(alpha = 0.30f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Scroll-aware Top Header ("Mix for you"): seamless at top, frosted on scroll
        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 18.dp,
            scrollFraction = headerScrollFraction,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = responsive.contentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = hPad, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Mix for you",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                GlossyGlassSurface(
                    modifier = Modifier.height(44.dp),
                    shape = CircleShape,
                    shadowElevation = 10.dp,
                    frostedAlpha = glassFrostedAlpha(isDark),
                    specularStrength = glassSpecularStrength(isDark),
                    backdropBlurState = headerBlurState,
                    blurRadius = GLASS_BLUR_RADIUS
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onCreatePlaylist),
                            contentAlignment = Alignment.Center
                        ) {
                            GlassContrastIcon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Create playlist",
                                tint = glassPrimaryTextColor(isDark),
                                isDark = isDark,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onOpenSettings),
                            contentAlignment = Alignment.Center
                        ) {
                            GlassContrastIcon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                tint = glassPrimaryTextColor(isDark),
                                isDark = isDark,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
