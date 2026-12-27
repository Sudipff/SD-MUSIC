package com.sdmusic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.ActiveSourceKeys
import com.sdmusic.app.data.model.HOME_MOOD_CHIPS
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

    val moodMixes = remember { HOME_MOOD_CHIPS.filter { it.id != "all" } }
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
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 60.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val hPad = responsive.screenPadding
        val sectionGap = if (responsive.isNarrow || (responsive.isLandscape && responsive.isShortScreen)) 16.dp else 20.dp
        val useNavRail = LocalUseNavigationRail.current
        val bottomClearance = navBottom + if (useNavRail) {
            if (hasActiveTrack) 92.dp else 20.dp
        } else if (hasActiveTrack) {
            if (responsive.isLandscapeCompactPhone) 94.dp else 162.dp
        } else {
            94.dp
        }
        val seedCardSize = if (responsive.isLandscape && responsive.isShortScreen) responsive.shelfCardSize else 148.dp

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
                    top = effectiveHeaderTopPad + 6.dp,
                    bottom = bottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(sectionGap)
            ) {
            // Quick Radio Starter Banner
            item(key = "mix_hero") {
                val heroGradient = remember {
                    Brush.linearGradient(
                        listOf(Color(0xFF1E3A5F), Color(0xFF2D1B4E), Color(0xFF141824))
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad)
                        .clip(RoundedCornerShape(22.dp))
                        .background(heroGradient)
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(22.dp)
                        )
                        .padding(if (responsive.isNarrow) 14.dp else 18.dp)
                ) {
                    if (responsive.isLandscape || responsive.isMediumOrExpanded) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Sensors,
                                        contentDescription = null,
                                        tint = Color(0xFF8FD3FE),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "ENDLESS RADIO & MIXES",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF8FD3FE)
                                    )
                                }
                                Text(
                                    text = "Non-stop music tuned to your mood",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                            Button(
                                onClick = onPlayAllMixes,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF8FD3FE),
                                    contentColor = Color(0xFF0A1622)
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("mix_play_all_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Start Instant Mix", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sensors,
                                    contentDescription = null,
                                    tint = Color(0xFF8FD3FE),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "ENDLESS RADIO & MIXES",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF8FD3FE)
                                )
                            }
                            Text(
                                text = "Non-stop music tuned to your mood",
                                style = if (responsive.isNarrow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Button(
                                onClick = onPlayAllMixes,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF8FD3FE),
                                    contentColor = Color(0xFF0A1622)
                                ),
                                modifier = Modifier.testTag("mix_play_all_button")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Start Instant Mix", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Mood Radio Pills
            item(key = "mix_moods") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Mood Radio",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = hPad)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(moodMixes, key = { it.id }) { mood ->
                            val selected = uiState.selectedMood == mood.id
                            val isMoodActive = activeParentId == ActiveSourceKeys.mix(mood.id)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        when {
                                            isMoodActive -> MaterialTheme.colorScheme.primary
                                            selected -> Color(0xFF8FD3FE)
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    )
                                    .border(
                                        width = if (isMoodActive) 2.dp else 0.dp,
                                        color = if (isMoodActive) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.45f) else Color.Transparent,
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .clickable { onSelectMoodMix(mood.id) }
                                    .padding(horizontal = 18.dp, vertical = 12.dp)
                                    .testTag(if (isMoodActive) "active_mood_pill_${mood.id}" else "mood_pill_${mood.id}")
                            ) {
                                Text(
                                    text = if (isMoodActive) "● ${mood.label}" else mood.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isMoodActive -> MaterialTheme.colorScheme.onPrimary
                                        selected -> Color(0xFF0A1622)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Quick Radio Seeds from user's tracks
            if (mixSeeds.isNotEmpty()) {
                item(key = "mix_radio_seeds") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Start Radio From",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = hPad)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = hPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(mixSeeds, key = { idx, track -> "seed_${track.videoId}_$idx" }) { _, track ->
                                val isSeedActive = track.videoId == activeVideoId
                                Column(
                                    modifier = Modifier
                                        .width(seedCardSize)
                                        .activeTrackHighlight(isSeedActive, RoundedCornerShape(16.dp))
                                        .clickable { onStartRadio(track) }
                                        .padding(if (isSeedActive) 6.dp else 0.dp)
                                        .then(
                                            if (isSeedActive) Modifier.testTag("active_seed_card_${track.videoId}")
                                            else Modifier
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box {
                                        ArtworkImage(
                                            url = track.thumbnail,
                                            contentDescription = track.title,
                                            modifier = Modifier.size(if (isSeedActive) seedCardSize - 12.dp else seedCardSize),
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
                                                tint = Color(0xFF8FD3FE),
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
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = onPlayAllMixes) {
                            Text("Play all", color = MaterialTheme.colorScheme.primary)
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
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                    .padding(horizontal = hPad, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Mix",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold
                )

                GlossyGlassSurface(
                    shape = CircleShape,
                    shadowElevation = 10.dp,
                    frostedAlpha = if (isDark) 0.18f else 0.34f,
                    specularStrength = 1.5f
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onCreatePlaylist) {
                            Icon(Icons.Rounded.Add, contentDescription = "Create playlist")
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings")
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
            .padding(horizontal = if (isCurrent) (hPad - 4.dp).coerceAtLeast(4.dp) else 0.dp)
            .activeTrackHighlight(isCurrent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(
                start = if (isCurrent) 8.dp else hPad,
                end = if (isCurrent) 4.dp else hPad,
                top = 6.dp,
                bottom = 6.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArtworkImage(
            url = item.thumbnail,
            contentDescription = item.title,
            modifier = Modifier.size(52.dp),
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
