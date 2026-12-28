package com.sdmusic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.toQueueTrack
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ShimmerSquareShelf
import com.sdmusic.app.ui.components.ShimmerTrackRow
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.components.rememberSdShimmerBrush
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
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
    onOpenSettings: () -> Unit
) {
    val isDark = isSdDarkTheme()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBlurState = rememberBackdropBlurState()
    val bgColor = MaterialTheme.colorScheme.background

    val excludedIds = remember(libraryState.dislikedIds, uiState.failedVideoIds, libraryState.offlineIds) {
        libraryState.dislikedIds + (uiState.failedVideoIds - libraryState.offlineIds)
    }
    val visibleMixes = remember(uiState.songMixes, excludedIds) {
        uiState.songMixes.filter { it.videoId == null || it.videoId !in excludedIds }
    }
    val mixSeeds = remember(libraryState.likedTracks, libraryState.history, visibleMixes, excludedIds) {
        val topPlayed = libraryState.history
            .sortedWith(compareByDescending<com.sdmusic.app.data.model.HistoryEntry> { it.playCount }.thenByDescending { it.playedAtMs })
            .map { it.track }
        (libraryState.likedTracks + topPlayed +
            visibleMixes.mapNotNull { it.toQueueTrack() })
            .filter { it.videoId !in excludedIds }
            .distinctBy { it.videoId }
            .take(12)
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
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val hPad = responsive.screenPadding
        val sectionGap = if (responsive.isNarrow || (responsive.isLandscape && responsive.isShortScreen)) 11.dp else 14.dp
        val useNavRail = LocalUseNavigationRail.current
        val bottomClearance = navBottom + if (useNavRail) {
            if (hasActiveTrack) 84.dp else 16.dp
        } else if (hasActiveTrack) {
            if (responsive.isLandscapeCompactPhone) 86.dp else 146.dp
        } else {
            86.dp
        }
        val seedCardSize = responsive.shelfCardSize

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .backdropBlurSource(headerBlurState, bgColor),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = responsive.contentMaxWidth)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    top = effectiveHeaderTopPad + 3.dp,
                    bottom = bottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(sectionGap)
            ) {
            // Quick Radio Seeds from user's tracks
            if (mixSeeds.isNotEmpty()) {
                item(key = "mix_radio_seeds") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Start Radio From",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = hPad)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = hPad),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(mixSeeds, key = { idx, track -> "seed_${track.videoId}_$idx" }) { _, track ->
                                val isSeedActive = track.videoId == activeVideoId
                                Column(
                                    modifier = Modifier
                                        .width(seedCardSize)
                                        .activeTrackHighlight(isSeedActive, RoundedCornerShape(16.dp))
                                        .clickable { onStartRadio(track) }
                                        .then(
                                            if (isSeedActive) Modifier.testTag("active_seed_card_${track.videoId}")
                                            else Modifier
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box {
                                        ArtworkImage(
                                            url = track.thumbnail,
                                            contentDescription = track.title,
                                            modifier = Modifier.size(seedCardSize),
                                            shape = ArtworkShape.ROUNDED,
                                            decodeSizePx = 360
                                        )
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(8.dp)
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.65f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Sensors,
                                                contentDescription = "Start radio",
                                                tint = if (isSeedActive) MaterialTheme.colorScheme.primary else Color(0xFF8FD3FE),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${track.title} Radio",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSeedActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isSeedActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.recLoadingInitial && visibleMixes.isEmpty()) {
                item(key = "mix_loading_shimmer") {
                    val shimmerBrush = rememberSdShimmerBrush()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mix_shimmer_skeleton"),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ShimmerSquareShelf(brush = shimmerBrush, hPad = hPad)
                        repeat(5) {
                            ShimmerTrackRow(brush = shimmerBrush, hPad = hPad)
                        }
                    }
                }
            }

            // Song Mixes Track List
            if (visibleMixes.isNotEmpty()) {
                item(key = "mix_tracks_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Curated Mix Queue",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onPlayAllMixes) {
                            Text(
                                text = "Play all",
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                val mixQueueItems = visibleMixes.take(20)
                if (responsive.trackColumns >= 2) {
                    val colCount = responsive.trackColumns
                    val gridRows = mixQueueItems.chunked(colCount)
                    itemsIndexed(
                        items = gridRows,
                        key = { idx, rowItems -> "mix_row_grid_${rowItems.firstOrNull()?.videoId ?: idx}_$idx" }
                    ) { _, rowItems ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { item ->
                                val isCurrent = item.videoId != null && item.videoId == activeVideoId
                                MixQueueTrackRow(
                                    item = item,
                                    isCurrent = isCurrent,
                                    isPlaying = isPlaying,
                                    hPad = 4.dp,
                                    onClick = { onItemClick(item, visibleMixes) },
                                    onMenu = { item.toQueueTrack()?.let(onOpenTrackMenu) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat((colCount - rowItems.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = mixQueueItems,
                        key = { idx, item -> "mix_row_${item.videoId ?: item.title}_$idx" }
                    ) { _, item ->
                        val isCurrent = item.videoId != null && item.videoId == activeVideoId
                        MixQueueTrackRow(
                            item = item,
                            isCurrent = isCurrent,
                            isPlaying = isPlaying,
                            hPad = hPad,
                            onClick = { onItemClick(item, visibleMixes) },
                            onMenu = { item.toQueueTrack()?.let(onOpenTrackMenu) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
        }

        // Floating Liquid Glass Top Header with live refractive blur
        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 15.dp,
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
                    text = "Mix",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                GlossyGlassSurface(
                    modifier = Modifier.height(36.dp),
                    shape = CircleShape,
                    shadowElevation = 10.dp,
                    frostedAlpha = if (isDark) 0.18f else 0.34f,
                    specularStrength = 1.5f
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onCreatePlaylist),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Create playlist",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onOpenSettings),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MixQueueTrackRow(
    item: MusicSearchItem,
    isCurrent: Boolean,
    isPlaying: Boolean = false,
    hPad: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .activeTrackHighlight(isCurrent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(
                start = hPad,
                end = 4.dp,
                top = 4.dp,
                bottom = 4.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ArtworkImage(
            url = item.thumbnail,
            contentDescription = item.title,
            modifier = Modifier.size(50.dp),
            shape = ArtworkShape.ROUNDED,
            decodeSizePx = 180
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onMenu) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "More options",
                tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
