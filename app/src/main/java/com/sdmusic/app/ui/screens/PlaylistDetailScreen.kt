package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.data.model.*
import com.sdmusic.app.ui.components.FullScreenErrorState
import com.sdmusic.app.ui.components.ImmersivePlaylistHeroHeader
import com.sdmusic.app.ui.components.ImmersivePlaylistTrackRow
import com.sdmusic.app.ui.components.PlaylistFloatingGlassTopBar
import com.sdmusic.app.ui.components.RouteSkeletonLoader
import com.sdmusic.app.ui.components.RouteSkeletonSpec
import com.sdmusic.app.ui.components.SkeletonRouteKey
import com.sdmusic.app.ui.components.TrackOverflowMenuButton
import com.sdmusic.app.ui.components.rememberPlaylistDominantColor
import com.sdmusic.app.ui.components.resolvePlaylistCollageUrls
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction

@OptIn(ExperimentalMaterial3Api::class)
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
    offlineIds: Set<String> = emptySet(),
    downloadProgress: Map<String, Float> = emptyMap(),
    downloadTasks: Map<String, DownloadTask> = emptyMap(),
    isSaved: Boolean = false,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRefreshPrepend: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onSavePlaylist: (MusicPlaylistDetails, List<QueueTrack>) -> Unit = { _, _ -> },
    onAddToPlaylist: (QueueTrack) -> Unit = {},
    onOpenTrackMenu: ((QueueTrack) -> Unit)? = null,
    onDownloadAll: ((List<QueueTrack>) -> Unit)? = null,
    onDownloadPlaylist: ((playlistId: String, title: String, tracks: List<QueueTrack>, author: String?, thumbnail: String) -> Unit)? = null,
    onPausePlaylistDownload: ((playlistId: String) -> Unit)? = null,
    onResumePlaylistDownload: ((playlistId: String) -> Unit)? = null,
    onCancelPlaylistDownload: ((playlistId: String) -> Unit)? = null,
    scrollToActiveTrackToken: Int = 0
) {
    val headerBlurState = rememberBackdropBlurState()
    val listState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(listState)
    val density = LocalDensity.current
    val isDark = isSdDarkTheme()
    val baseBgColor = MaterialTheme.colorScheme.background
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val effectiveHeaderTopPad = statusTopPad + 64.dp

    val visibleTracksAll = remember(playlistDetails, excludedVideoIds, strictPlaylistMatch) {
        if (playlistDetails == null) emptyList()
        else {
            val base = if (excludedVideoIds.isEmpty()) playlistDetails.tracks
            else playlistDetails.tracks.filter { it.videoId !in excludedVideoIds }
            if (strictPlaylistMatch) PlaylistRelevanceFilter.filterTracks(playlistDetails, base)
            else base
        }
    }

    val collageUrls = remember(visibleTracksAll, playlistDetails?.thumbnail) {
        resolvePlaylistCollageUrls(
            trackThumbnails = visibleTracksAll.map { it.thumbnail },
            fallbackThumbnail = playlistDetails?.thumbnail
        )
    }

    val screenBgColor = rememberPlaylistDominantColor(
        artworkUrls = collageUrls,
        fallbackColor = baseBgColor
    )

    var isSearchOpen by rememberSaveable(playlistDetails?.playlistId) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(playlistDetails?.playlistId) { mutableStateOf("") }

    val queueTracksAll = remember(visibleTracksAll, playlistDetails?.thumbnail) {
        val fallback = playlistDetails?.thumbnail.orEmpty()
        visibleTracksAll.map { it.toQueueTrack(fallbackThumbnail = fallback) }
    }

    val filteredTracks = remember(visibleTracksAll, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) visibleTracksAll
        else visibleTracksAll.filter { track ->
            track.title.contains(q, ignoreCase = true) ||
                track.artists.displayNames().contains(q, ignoreCase = true)
        }
    }

    val filteredQueueTracks = remember(filteredTracks, playlistDetails?.thumbnail) {
        val fallback = playlistDetails?.thumbnail.orEmpty()
        filteredTracks.map { it.toQueueTrack(fallbackThumbnail = fallback) }
    }

    val resolvedPlaylistId = remember(playlistDetails?.playlistId, playlistDetails?.title, titleHint) {
        playlistDetails?.playlistId?.takeIf { it.isNotBlank() }
            ?: "pl_${(playlistDetails?.title ?: titleHint ?: "playlist").lowercase().hashCode()}"
    }
    val playlistDownloadStatus = remember(queueTracksAll, offlineIds, downloadTasks) {
        computePlaylistDownloadStatus(
            trackIds = queueTracksAll.map { it.videoId },
            offlineIds = offlineIds,
            downloadTasks = downloadTasks
        )
    }
    val allDownloaded = playlistDownloadStatus.state == PlaylistDownloadState.COMPLETED
    val isDownloadingAny = remember(queueTracksAll, downloadProgress, playlistDownloadStatus) {
        playlistDownloadStatus.state == PlaylistDownloadState.DOWNLOADING ||
            playlistDownloadStatus.state == PlaylistDownloadState.QUEUED ||
            queueTracksAll.any { it.videoId in downloadProgress }
    }
    var showConfirmCancelPlaylistDl by remember { mutableStateOf(false) }

    val iconTint = if (isDark) Color.White else Color(0xFF0F172A)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(screenBgColor),
        contentAlignment = Alignment.TopCenter
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val hPad = responsive.horizontalMargin
        val heroArtSize = responsive.heroArtSize
        val heroHeight = if (responsive.isShortScreen || responsive.isLandscape) {
            (statusTopPad + 232.dp).coerceAtMost(maxHeight * 0.62f)
        } else {
            (statusTopPad + 368.dp).coerceIn(330.dp, 420.dp)
        }
        val bottomPad = if (useNavRail) {
            navBottomPad + if (activeVideoId != null) 96.dp else 28.dp
        } else {
            navBottomPad + if (activeVideoId != null) 152.dp else 88.dp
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
                .backdropBlurSource(headerBlurState, screenBgColor)
        ) { state ->
            when (state) {
                0 -> {
                    RouteSkeletonLoader(
                        route = SkeletonRouteKey.PLAYLIST,
                        spec = RouteSkeletonSpec(
                            route = SkeletonRouteKey.PLAYLIST,
                            hPad = hPad,
                            headerTopPad = effectiveHeaderTopPad,
                            bottomPad = bottomPad,
                            maxContentWidth = responsive.detailMaxWidth,
                            heroSize = heroArtSize
                        )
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
                    var lastHandledScrollToken by remember { mutableIntStateOf(0) }
                    LaunchedEffect(scrollToActiveTrackToken, playlistDetails.playlistId, visibleTracksAll.size, activeVideoId) {
                        if (scrollToActiveTrackToken > 0 &&
                            scrollToActiveTrackToken != lastHandledScrollToken &&
                            activeVideoId != null
                        ) {
                            val targetIdx = visibleTracksAll.indexOfFirst { it.videoId == activeVideoId }
                            if (targetIdx >= 0) {
                                if (searchQuery.isNotBlank() && filteredTracks.none { it.videoId == activeVideoId }) {
                                    searchQuery = ""
                                }
                                lastHandledScrollToken = scrollToActiveTrackToken
                                val topOffsetPx = with(density) { (effectiveHeaderTopPad + 12.dp).roundToPx() }
                                listState.scrollToItem(index = targetIdx + 1, scrollOffset = -topOffsetPx)
                            }
                        }
                    }
                    val pullRefreshState = rememberPullToRefreshState()
                    val displayTrackCount = if (visibleTracksAll.size != playlistDetails.tracks.size) {
                        "${visibleTracksAll.size} ${if (visibleTracksAll.size == 1) "track" else "tracks"}"
                    } else {
                        playlistDetails.trackCount?.takeIf(String::isNotBlank)
                            ?: "${visibleTracksAll.size} ${if (visibleTracksAll.size == 1) "track" else "tracks"}"
                    }
                    val metaLine = remember(playlistDetails, displayTrackCount) {
                        val parts = buildList {
                            add("Playlist")
                            val dur = playlistDetails.duration?.takeIf(String::isNotBlank)
                            if (dur != null) add(dur)
                        }
                        parts.joinToString(" • ")
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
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
                                        .padding(top = effectiveHeaderTopPad + 8.dp)
                                )
                            },
                            modifier = Modifier
                                .widthIn(max = responsive.detailMaxWidth)
                                .fillMaxSize()
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(screenBgColor),
                                contentPadding = PaddingValues(bottom = bottomPad)
                            ) {
                                item(key = "playlist_hero", contentType = "playlist_hero") {
                                    ImmersivePlaylistHeroHeader(
                                        title = playlistDetails.title,
                                        author = playlistDetails.author,
                                        metaLine = metaLine,
                                        collageUrls = collageUrls,
                                        surfaceColor = screenBgColor,
                                        heroHeight = heroHeight,
                                        titleStyle = MaterialTheme.typography.titleLarge,
                                        description = playlistDetails.description,
                                        trackCountLabel = if (searchQuery.isNotBlank()) {
                                            "${filteredTracks.size} of $displayTrackCount"
                                        } else {
                                            displayTrackCount
                                        },
                                        canPlay = queueTracksAll.isNotEmpty(),
                                        canShuffle = queueTracksAll.size > 1,
                                        allDownloaded = allDownloaded,
                                        isDownloadingAny = isDownloadingAny,
                                        playlistDownloadStatus = playlistDownloadStatus,
                                        onPlay = { onPlayTracks(queueTracksAll, 0) },
                                        onShuffle = { onPlayTracks(queueTracksAll.shuffled(), 0) },
                                        onDownloadAll = when {
                                            onDownloadPlaylist != null -> {
                                                {
                                                    onDownloadPlaylist(
                                                        resolvedPlaylistId,
                                                        playlistDetails.title.ifBlank { titleHint ?: "Playlist" },
                                                        queueTracksAll,
                                                        playlistDetails.author,
                                                        playlistDetails.thumbnail
                                                    )
                                                }
                                            }
                                            onDownloadAll != null -> {
                                                { onDownloadAll(queueTracksAll) }
                                            }
                                            else -> null
                                        },
                                        onPauseDownloadAll = onPausePlaylistDownload?.let { cb ->
                                            { cb(resolvedPlaylistId) }
                                        },
                                        onResumeDownloadAll = onResumePlaylistDownload?.let { cb ->
                                            { cb(resolvedPlaylistId) }
                                        }
                                    )
                                }

                                if (filteredTracks.isEmpty()) {
                                    item(key = "playlist_empty_state") {
                                        val isFilteredEmpty = searchQuery.isNotBlank() && visibleTracksAll.isNotEmpty()
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 24.dp, vertical = 40.dp)
                                                .testTag("playlist_empty_state"),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isFilteredEmpty) Icons.Rounded.SearchOff else Icons.Rounded.MusicOff,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                modifier = Modifier.size(40.dp)
                                            )
                                            Text(
                                                text = if (isFilteredEmpty) "No matching tracks" else "No playable songs in this playlist",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface,
                                                textAlign = TextAlign.Center
                                            )
                                            Text(
                                                text = if (isFilteredEmpty) {
                                                    "Try a different title or artist name."
                                                } else {
                                                    "All tracks may be unavailable or filtered from playback."
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (isDark) Color.White.copy(alpha = 0.68f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = filteredTracks,
                                        key = { idx, tr -> "pl_${tr.videoId}_$idx" },
                                        contentType = { _, _ -> "playlist_track" }
                                    ) { index, track ->
                                        val fallbackThumb = playlistDetails.thumbnail
                                        val isCurrent = activeVideoId == track.videoId
                                        val asSearchItem = remember(track, fallbackThumb) {
                                            MusicSearchItem(
                                                type = MusicItemType.SONG,
                                                videoId = track.videoId,
                                                title = track.title,
                                                subtitle = track.artists.displayNames(),
                                                artists = track.artists,
                                                duration = track.duration,
                                                durationSeconds = track.durationSeconds,
                                                thumbnail = track.thumbnail.ifBlank { fallbackThumb },
                                                isExplicit = track.isExplicit
                                            )
                                        }

                                        ImmersivePlaylistTrackRow(
                                            title = track.title,
                                            artistSubtitle = asSearchItem.subtitle,
                                            artworkUrl = track.thumbnail.ifBlank { fallbackThumb },
                                            isCurrent = isCurrent,
                                            isDownloaded = track.videoId in offlineIds,
                                            downloadTask = downloadTasks[track.videoId],
                                            onClick = { onPlayTracks(filteredQueueTracks, index) },
                                            rowTestTag = if (isCurrent) "active_track_row_${track.videoId}" else null,
                                            menuButton = {
                                                if (onOpenTrackMenu != null) {
                                                    IconButton(
                                                        onClick = {
                                                            val qt = filteredQueueTracks.getOrNull(index) ?: asSearchItem.toQueueTrack()
                                                            if (qt != null) onOpenTrackMenu(qt)
                                                        },
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .testTag("playlist_track_menu_${track.videoId}")
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.MoreVert,
                                                            contentDescription = "Track options for ${track.title}",
                                                            tint = if (isCurrent) MaterialTheme.colorScheme.primary else iconTint.copy(alpha = 0.85f)
                                                        )
                                                    }
                                                } else {
                                                    TrackOverflowMenuButton(
                                                        item = asSearchItem,
                                                        onPlayNow = { onPlayTracks(filteredQueueTracks, index) },
                                                        onPlayNext = { onPlayNext(asSearchItem) },
                                                        onAddToQueue = { onAddToQueue(asSearchItem) },
                                                        onAddToPlaylist = {
                                                            asSearchItem.toQueueTrack()?.let(onAddToPlaylist)
                                                        },
                                                        onOpenArtist = onOpenArtist,
                                                        iconTint = if (isCurrent) MaterialTheme.colorScheme.primary else iconTint.copy(alpha = 0.85f)
                                                    )
                                                }
                                            }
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

        // Floating Liquid Glass controls: circular Back on left + 3-icon glass capsule on right
        PlaylistFloatingGlassTopBar(
            backdropBlurState = headerBlurState,
            onBack = onBack,
            searchQuery = searchQuery,
            isSearchOpen = isSearchOpen,
            onToggleSearch = {
                isSearchOpen = !isSearchOpen
                if (!isSearchOpen) searchQuery = ""
            },
            onSearchQueryChange = { searchQuery = it },
            fallbackBackgroundColor = screenBgColor,
            scrollFraction = if (stateKey == 2) headerScrollFraction else 0f,
            maxContentWidth = responsive.detailMaxWidth,
            showSearchAction = playlistDetails != null,
            primaryActionIcon = if (playlistDetails != null) {
                {
                    IconButton(
                        onClick = { onSavePlaylist(playlistDetails, queueTracksAll) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("playlist_detail_save_heart_button")
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (isSaved) "Saved to Library" else "Save playlist",
                            tint = if (isSaved) Color(0xFFFB7185) else iconTint,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            } else null,
            moreActionSlot = if (playlistDetails != null) {
                {
                    var menuExpanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("playlist_detail_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Playlist options",
                                tint = iconTint,
                                modifier = Modifier.size(21.dp)
                            )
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
                                    onSavePlaylist(playlistDetails, queueTracksAll)
                                },
                                modifier = Modifier.testTag("playlist_detail_save_playlist_item")
                            )
                            if ((onDownloadPlaylist != null || onDownloadAll != null) && queueTracksAll.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text(if (allDownloaded) "All Downloaded" else "Download All") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    enabled = !allDownloaded && !isDownloadingAny,
                                    onClick = {
                                        menuExpanded = false
                                        if (onDownloadPlaylist != null) {
                                            onDownloadPlaylist(
                                                resolvedPlaylistId,
                                                playlistDetails.title.ifBlank { titleHint ?: "Playlist" },
                                                queueTracksAll,
                                                playlistDetails.author,
                                                playlistDetails.thumbnail
                                            )
                                        } else {
                                            onDownloadAll?.invoke(queueTracksAll)
                                        }
                                    }
                                )
                            }
                            if (onCancelPlaylistDownload != null &&
                                (playlistDownloadStatus.state == PlaylistDownloadState.DOWNLOADING ||
                                    playlistDownloadStatus.state == PlaylistDownloadState.QUEUED ||
                                    playlistDownloadStatus.state == PlaylistDownloadState.PAUSED)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Cancel Playlist Download") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Cancel,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        showConfirmCancelPlaylistDl = true
                                    }
                                )
                            }
                            if (queueTracksAll.size > 1) {
                                DropdownMenuItem(
                                    text = { Text("Shuffle Play") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Shuffle,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onPlayTracks(queueTracksAll.shuffled(), 0)
                                    }
                                )
                            }
                        }
                    }
                }
            } else null,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        if (showConfirmCancelPlaylistDl) {
            AlertDialog(
                onDismissRequest = { showConfirmCancelPlaylistDl = false },
                title = { Text("Cancel playlist download?") },
                text = { Text("Pending downloads for \"${playlistDetails?.title ?: titleHint ?: "this playlist"}\" will be stopped and removed from the queue.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showConfirmCancelPlaylistDl = false
                            onCancelPlaylistDownload?.invoke(resolvedPlaylistId)
                        },
                        modifier = Modifier.testTag("confirm_cancel_playlist_dl_button")
                    ) {
                        Text("Cancel Downloads", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirmCancelPlaylistDl = false }) {
                        Text("Keep")
                    }
                }
            )
        }
    }
}
