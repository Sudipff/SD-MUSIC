package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.data.model.*
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.FullScreenErrorState
import com.sdmusic.app.ui.components.ShimmerDetailScreenSkeleton
import com.sdmusic.app.ui.components.TrackOverflowMenuButton
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberBackdropBlurState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaylistDetailScreen(
    titleHint: String?,
    playlistDetails: MusicPlaylistDetails?,
    isLoading: Boolean,
    isPullRefreshing: Boolean,
    error: UiError?,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    excludedVideoIds: Set<String> = emptySet(),
    strictPlaylistMatch: Boolean = false,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRefreshPrepend: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onSavePlaylist: (MusicPlaylistDetails, List<QueueTrack>) -> Unit = { _, _ -> },
    onAddToPlaylist: (QueueTrack) -> Unit = {},
    onOpenTrackMenu: ((QueueTrack) -> Unit)? = null
) {
    val headerBlurState = rememberBackdropBlurState()
    val bgColor = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 56.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val hPad = responsive.horizontalMargin
        val heroArtSize = responsive.heroArtSize
        val bottomPad = if (useNavRail) {
            navBottomPad + if (activeVideoId != null) 92.dp else 24.dp
        } else {
            navBottomPad + if (activeVideoId != null) 96.dp else 24.dp
        }

        val stateKey = when {
            isLoading && playlistDetails == null -> 0
            error != null && playlistDetails == null -> 1
            playlistDetails != null -> 2
            else -> 3
        }
        AnimatedContent(
            targetState = stateKey,
            transitionSpec = { SdMotion.contentCrossfade() },
            label = "playlist_detail_state",
            modifier = Modifier
                .fillMaxSize()
                .backdropBlurSource(headerBlurState, bgColor)
        ) { state ->
        when (state) {
            0 -> {
                ShimmerDetailScreenSkeleton(
                    isCircleHero = false,
                    heroArtSize = heroArtSize,
                    hPad = hPad,
                    headerTopPad = effectiveHeaderTopPad,
                    bottomPad = bottomPad,
                    maxContentWidth = responsive.detailMaxWidth
                )
            }

            1 -> {
                if (error != null) {
                    FullScreenErrorState(
                        error = error,
                        onRetry = onRetry,
                        onBack = onBack
                    )
                }
            }

            2 -> {
                if (playlistDetails == null) return@AnimatedContent
                val visibleTracks = remember(playlistDetails, excludedVideoIds, strictPlaylistMatch) {
                    val base = if (excludedVideoIds.isEmpty()) playlistDetails.tracks
                    else playlistDetails.tracks.filter { it.videoId !in excludedVideoIds }
                    if (strictPlaylistMatch) PlaylistRelevanceFilter.filterTracks(playlistDetails, base)
                    else base
                }
                val queueTracks = remember(visibleTracks, playlistDetails.thumbnail) {
                    visibleTracks.map { track ->
                        track.toQueueTrack(fallbackThumbnail = playlistDetails.thumbnail)
                    }
                }

                val pullRefreshState = rememberPullToRefreshState()
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    PullToRefreshBox(
                        isRefreshing = isPullRefreshing,
                        onRefresh = onRefreshPrepend,
                        state = pullRefreshState,
                        indicator = {
                            PullToRefreshDefaults.Indicator(
                                state = pullRefreshState,
                                isRefreshing = isPullRefreshing,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = effectiveHeaderTopPad + 4.dp)
                            )
                        },
                        modifier = Modifier
                            .widthIn(max = responsive.detailMaxWidth)
                            .fillMaxSize()
                    ) {
                        val listState = rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = hPad,
                                end = hPad,
                                top = effectiveHeaderTopPad + 8.dp,
                                bottom = bottomPad
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                        item(key = "playlist_header", contentType = "playlist_header") {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                tonalElevation = 2.dp
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(responsive.cardPadding),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ArtworkImage(
                                            url = playlistDetails.thumbnail,
                                            contentDescription = playlistDetails.title,
                                            modifier = Modifier.size(heroArtSize),
                                            shape = ArtworkShape.LARGE,
                                            fallbackIconSize = 36.dp,
                                            decodeSizePx = 320
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "PLAYLIST",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                letterSpacing = 1.sp
                                            )
                                            Text(
                                                text = playlistDetails.title,
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (!playlistDetails.author.isNullOrBlank()) {
                                                Text(
                                                    text = playlistDetails.author,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            val displayTrackCount = if (visibleTracks.size != playlistDetails.tracks.size) {
                                                "${visibleTracks.size} tracks"
                                            } else {
                                                playlistDetails.trackCount?.takeIf(String::isNotBlank)
                                                    ?: "${visibleTracks.size} tracks"
                                            }
                                            val meta = listOfNotNull(
                                                displayTrackCount,
                                                playlistDetails.duration?.takeIf(String::isNotBlank)
                                            ).joinToString(" • ")
                                            if (meta.isNotBlank()) {
                                                Text(
                                                    text = meta,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    if (!playlistDetails.description.isNullOrBlank()) {
                                        Text(
                                            text = playlistDetails.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { onPlayTracks(queueTracks, 0) },
                                            enabled = queueTracks.isNotEmpty(),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .widthIn(min = 120.dp)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Play Playlist", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                        OutlinedButton(
                                            onClick = { onPlayTracks(queueTracks.shuffled(), 0) },
                                            enabled = queueTracks.size > 1,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Shuffle", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }

                        if (responsive.trackColumns >= 2) {
                            val rows = visibleTracks.mapIndexed { idx, tr -> idx to tr }.chunked(2)
                            itemsIndexed(
                                items = rows,
                                key = { rIdx, pair -> "pl_row_${rIdx}_${pair.first().second.videoId}" },
                                contentType = { _, _ -> "playlist_track_row" }
                            ) { _, pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    pair.forEach { (index, track) ->
                                        Box(modifier = Modifier.weight(1f)) {
                                            PlaylistTrackRow(
                                                index = index,
                                                track = track,
                                                fallbackThumbnail = playlistDetails.thumbnail,
                                                queueTracks = queueTracks,
                                                activeVideoId = activeVideoId,
                                                isPlaying = isPlaying,
                                                onPlayTracks = onPlayTracks,
                                                onPlayNext = onPlayNext,
                                                onAddToQueue = onAddToQueue,
                                                onAddToPlaylist = onAddToPlaylist,
                                                onOpenTrackMenu = onOpenTrackMenu,
                                                onOpenArtist = onOpenArtist
                                            )
                                        }
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = visibleTracks,
                                key = { idx, tr -> "pl_${tr.videoId}_$idx" },
                                contentType = { _, _ -> "playlist_track" }
                            ) { index, track ->
                                PlaylistTrackRow(
                                    index = index,
                                    track = track,
                                    fallbackThumbnail = playlistDetails.thumbnail,
                                    queueTracks = queueTracks,
                                    activeVideoId = activeVideoId,
                                    isPlaying = isPlaying,
                                    onPlayTracks = onPlayTracks,
                                    onPlayNext = onPlayNext,
                                    onAddToQueue = onAddToQueue,
                                    onAddToPlaylist = onAddToPlaylist,
                                    onOpenTrackMenu = onOpenTrackMenu,
                                    onOpenArtist = onOpenArtist
                                )
                            }
                        }
                    }
                }
                }
            }
            else -> Unit
        }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 24.dp,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = responsive.detailMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("playlist_detail_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = playlistDetails?.title ?: titleHint ?: "Playlist",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (playlistDetails != null) {
                    var menuExpanded by remember { mutableStateOf(false) }
                    val saveableTracks = remember(playlistDetails, excludedVideoIds, strictPlaylistMatch) {
                        val base = if (excludedVideoIds.isEmpty()) playlistDetails.tracks
                        else playlistDetails.tracks.filter { it.videoId !in excludedVideoIds }
                        val filtered = if (strictPlaylistMatch) PlaylistRelevanceFilter.filterTracks(playlistDetails, base)
                        else base
                        filtered.map { it.toQueueTrack(fallbackThumbnail = playlistDetails.thumbnail) }
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("playlist_detail_more_button")
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Save Playlist") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onSavePlaylist(playlistDetails, saveableTracks)
                                },
                                modifier = Modifier.testTag("playlist_detail_save_playlist_item")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistTrackRow(
    index: Int,
    track: MusicAlbumTrack,
    fallbackThumbnail: String,
    queueTracks: List<QueueTrack>,
    activeVideoId: String?,
    isPlaying: Boolean = false,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onAddToPlaylist: (QueueTrack) -> Unit = {},
    onOpenTrackMenu: ((QueueTrack) -> Unit)? = null,
    onOpenArtist: (String, String?) -> Unit
) {
    val isCurrent = activeVideoId == track.videoId
    val asSearchItem = remember(track, fallbackThumbnail) {
        MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = track.videoId,
            title = track.title,
            subtitle = track.artists.displayNames(),
            artists = track.artists,
            duration = track.duration,
            durationSeconds = track.durationSeconds,
            thumbnail = track.thumbnail.ifBlank { fallbackThumbnail },
            isExplicit = track.isExplicit
        )
    }

    Surface(
        onClick = { onPlayTracks(queueTracks, index) },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
        modifier = Modifier
            .activeTrackHighlight(isCurrent, RoundedCornerShape(16.dp))
            .then(if (isCurrent) Modifier.testTag("active_track_row_${track.videoId}") else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ArtworkImage(
                url = track.thumbnail.ifBlank { fallbackThumbnail },
                contentDescription = track.title,
                modifier = Modifier.size(48.dp),
                shape = ArtworkShape.ROUNDED,
                decodeSizePx = 160
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = asSearchItem.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!track.duration.isNullOrBlank()) {
                Text(
                    text = track.duration,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (onOpenTrackMenu != null) {
                IconButton(
                    onClick = {
                        val queueTrack = queueTracks.getOrNull(index) ?: asSearchItem.toQueueTrack()
                        if (queueTrack != null) {
                            onOpenTrackMenu(queueTrack)
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("playlist_track_menu_${track.videoId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Track options for ${track.title}",
                        tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                TrackOverflowMenuButton(
                    item = asSearchItem,
                    onPlayNow = { onPlayTracks(queueTracks, index) },
                    onPlayNext = { onPlayNext(asSearchItem) },
                    onAddToQueue = { onAddToQueue(asSearchItem) },
                    onAddToPlaylist = {
                        asSearchItem.toQueueTrack()?.let(onAddToPlaylist)
                    },
                    onOpenArtist = onOpenArtist,
                    iconTint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
