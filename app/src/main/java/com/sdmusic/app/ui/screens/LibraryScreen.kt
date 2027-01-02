package com.sdmusic.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sdmusic.app.R
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.ActiveSourceKeys
import com.sdmusic.app.data.model.DownloadTask
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.model.formatAudioFileSize
import com.sdmusic.app.data.youtube.YouTubeLibraryUiState
import com.sdmusic.app.data.youtube.YouTubePlaylistSummary
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.CreatePlaylistDialog
import com.sdmusic.app.ui.components.DownloadQueueSection
import com.sdmusic.app.ui.components.ImmersivePlaylistHeroHeader
import com.sdmusic.app.ui.components.ImmersivePlaylistTrackRow
import com.sdmusic.app.ui.components.PlaylistFloatingGlassTopBar
import com.sdmusic.app.ui.components.PlaylistSearchFullScreenOverlay
import com.sdmusic.app.ui.components.PlaylistSearchTrackItem
import com.sdmusic.app.ui.components.TrackDownloadBadge
import com.sdmusic.app.ui.components.activePlaylistHighlight
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.components.rememberPlaylistDominantColor
import com.sdmusic.app.ui.components.resolvePlaylistCollageUrls
import androidx.compose.foundation.lazy.rememberLazyListState
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.motion.SdMotion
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
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import kotlinx.coroutines.launch
import java.util.Locale

private val LIBRARY_SKY_PILL = Color(0xFF8FD3FE)
private val LIBRARY_SKY_TEXT = Color(0xFF0A1622)

enum class LibraryFilter(val label: String) {
    PLAYLISTS("Playlists"),
    LIKED("Liked"),
    DOWNLOADS("Downloads"),
    HISTORY("History")
}

private sealed interface LibrarySubDestination {
    data object Root : LibrarySubDestination
    data class UserPlaylistView(val playlistId: String) : LibrarySubDestination
    data class YouTubePlaylistView(val playlistId: String) : LibrarySubDestination
}

@Immutable
data class LibraryFocusTarget(
    val filter: LibraryFilter = LibraryFilter.PLAYLISTS,
    val userPlaylistId: String? = null,
    val keepYouTubePlaylistOpen: Boolean = false,
    val targetVideoId: String? = null,
    val token: Int = 0
)

@Composable
fun LibraryScreen(
    libraryState: UserLibraryState,
    downloadProgress: Map<String, Float>,
    authState: AuthUiState,
    activeVideoId: String?,
    hasActiveTrack: Boolean,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    failedVideoIds: Set<String> = emptySet(),
    youTubeState: YouTubeLibraryUiState = YouTubeLibraryUiState(),
    onConnectYouTube: () -> Unit = {},
    onRefreshYouTube: () -> Unit = {},
    onDisconnectYouTube: () -> Unit = {},
    onOpenYouTubePlaylist: (YouTubePlaylistSummary) -> Unit = {},
    onCloseYouTubePlaylist: () -> Unit = {},
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onPlayCollectionTracks: (List<QueueTrack>, Int, String?, String?) -> Unit = { tracks, idx, _, _ ->
        onPlayTracks(tracks, idx)
    },
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onDeleteDownload: (QueueTrack) -> Unit,
    onDeleteDownloads: (List<QueueTrack>) -> Unit = { tracks -> tracks.forEach(onDeleteDownload) },
    downloadTasks: Map<String, DownloadTask> = emptyMap(),
    onPauseDownload: (String) -> Unit = {},
    onResumeDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onPauseAllDownloads: () -> Unit = {},
    onResumeAllDownloads: () -> Unit = {},
    onCancelAllDownloads: () -> Unit = {},
    onUndoDislike: (QueueTrack) -> Unit,
    onClearHistory: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenSettings: () -> Unit,
    openDownloadsToken: Int = 0,
    libraryFocusTarget: LibraryFocusTarget = LibraryFocusTarget(),
    onSearchModeChanged: (Boolean) -> Unit = {},
    knownStreamSizesById: Map<String, Long> = emptyMap(),
    preferredBitrateKbps: Int = 160
) {
    val isDark = isSdDarkTheme()
    val hapticFeedback = LocalHapticFeedback.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBlurState = rememberBackdropBlurState()
    val bgColor = MaterialTheme.colorScheme.background
    val offlineSizesById = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.associate { it.track.videoId to it.sizeBytes }
    }

    var selectedFilterName by rememberSaveable { mutableStateOf(libraryFocusTarget.filter.name) }
    val selectedFilter = LibraryFilter.entries.firstOrNull { it.name == selectedFilterName } ?: LibraryFilter.PLAYLISTS
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastHandledOpenDownloadsToken by rememberSaveable { mutableIntStateOf(0) }
    var lastHandledFocusToken by rememberSaveable { mutableIntStateOf(0) }
    var pendingProgrammaticFilterName by remember { mutableStateOf<String?>(null) }
    var pendingSnapToFilter by remember { mutableStateOf(false) }
    var pendingCollectionScrollToken by remember { mutableIntStateOf(0) }
    var lastHandledCollectionScrollToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(openDownloadsToken) {
        if (openDownloadsToken > 0 && openDownloadsToken != lastHandledOpenDownloadsToken) {
            lastHandledOpenDownloadsToken = openDownloadsToken
            selectedFilterName = LibraryFilter.DOWNLOADS.name
            pendingProgrammaticFilterName = LibraryFilter.DOWNLOADS.name
            pendingSnapToFilter = true
            openPlaylistId = null
            if (youTubeState.selectedPlaylist != null) {
                onCloseYouTubePlaylist()
            }
        }
    }
    LaunchedEffect(libraryFocusTarget.token) {
        if (libraryFocusTarget.token > 0 && libraryFocusTarget.token != lastHandledFocusToken) {
            lastHandledFocusToken = libraryFocusTarget.token
            selectedFilterName = libraryFocusTarget.filter.name
            pendingProgrammaticFilterName = libraryFocusTarget.filter.name
            pendingSnapToFilter = true
            openPlaylistId = libraryFocusTarget.userPlaylistId
            if (!libraryFocusTarget.keepYouTubePlaylistOpen && youTubeState.selectedPlaylist != null) {
                onCloseYouTubePlaylist()
            }
            if (libraryFocusTarget.userPlaylistId == null &&
                !libraryFocusTarget.keepYouTubePlaylistOpen &&
                !libraryFocusTarget.targetVideoId.isNullOrBlank()
            ) {
                pendingCollectionScrollToken = libraryFocusTarget.token
            }
        }
    }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var playlistPendingDelete by remember { mutableStateOf<UserPlaylist?>(null) }
    var downloadPendingDelete by remember { mutableStateOf<QueueTrack?>(null) }
    var showConfirmCancelAllDownloads by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var showBatchDeleteDownloadsConfirm by remember { mutableStateOf(false) }
    var trackPendingRemoveFromPlaylist by remember { mutableStateOf<Triple<String, String, QueueTrack>?>(null) }
    var selectedDownloadIds by rememberSaveable { mutableStateOf(listOf<String>()) }

    val selectedDownloadIdSet = remember(selectedDownloadIds) { selectedDownloadIds.toSet() }
    val isDownloadSelectionMode = selectedFilter == LibraryFilter.DOWNLOADS && selectedDownloadIdSet.isNotEmpty()

    LaunchedEffect(libraryState.offlineIds) {
        if (selectedDownloadIds.isNotEmpty()) {
            selectedDownloadIds = selectedDownloadIds.filter { it in libraryState.offlineIds }
        }
    }
    LaunchedEffect(selectedFilter) {
        if (selectedFilter != LibraryFilter.DOWNLOADS && selectedDownloadIds.isNotEmpty()) {
            selectedDownloadIds = emptyList()
        }
    }

    val toggleDownloadSelection: (String) -> Unit = { videoId ->
        selectedDownloadIds = if (videoId in selectedDownloadIdSet) {
            selectedDownloadIds.filterNot { it == videoId }
        } else {
            selectedDownloadIds + videoId
        }
    }

    val hiddenIds = remember(failedVideoIds, libraryState.offlineIds) {
        failedVideoIds - libraryState.offlineIds
    }
    val visiblePlaylists = remember(libraryState.playlists, hiddenIds) {
        val base = libraryState.playlists.distinctBy { it.id }
        if (hiddenIds.isEmpty()) base
        else base.map { pl ->
            pl.copy(tracks = pl.tracks.filter { it.videoId !in hiddenIds })
        }
    }
    val visibleLikedTracks = remember(libraryState.likedTracks, hiddenIds) {
        val base = libraryState.likedTracks.distinctBy { it.videoId }
        if (hiddenIds.isEmpty()) base
        else base.filter { it.videoId !in hiddenIds }
    }
    val visibleHistory = remember(libraryState.history, hiddenIds) {
        val filtered = if (hiddenIds.isEmpty()) libraryState.history
        else libraryState.history.filter { it.track.videoId !in hiddenIds }
        filtered.take(UserLibraryRepository.MAX_HISTORY_ENTRIES)
    }

    val openedPlaylist = remember(openPlaylistId, visiblePlaylists) {
        visiblePlaylists.firstOrNull { it.id == openPlaylistId }
    }

    BackHandler(
        enabled = openedPlaylist != null ||
            youTubeState.selectedPlaylist != null ||
            isDownloadSelectionMode
    ) {
        when {
            youTubeState.selectedPlaylist != null -> onCloseYouTubePlaylist()
            openedPlaylist != null -> openPlaylistId = null
            isDownloadSelectionMode -> selectedDownloadIds = emptyList()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val bottomClearance = navBottom + if (useNavRail) {
            if (hasActiveTrack) 84.dp else 16.dp
        } else if (hasActiveTrack) {
            if (responsive.isLandscapeCompactPhone) 86.dp else 146.dp
        } else {
            86.dp
        }

        val context = LocalContext.current
        val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }

        var lastSelectedYouTubePlaylist by remember { mutableStateOf(youTubeState.selectedPlaylist) }
        LaunchedEffect(youTubeState.selectedPlaylist) {
            if (youTubeState.selectedPlaylist != null) {
                lastSelectedYouTubePlaylist = youTubeState.selectedPlaylist
            }
        }
        var lastOpenedPlaylist by remember { mutableStateOf(openedPlaylist) }
        LaunchedEffect(openedPlaylist) {
            if (openedPlaylist != null) {
                lastOpenedPlaylist = openedPlaylist
            }
        }

        val targetSubDest = when {
            youTubeState.selectedPlaylist != null ->
                LibrarySubDestination.YouTubePlaylistView(youTubeState.selectedPlaylist.id)
            openedPlaylist != null ->
                LibrarySubDestination.UserPlaylistView(openedPlaylist.id)
            else -> LibrarySubDestination.Root
        }

        AnimatedContent(
            targetState = targetSubDest,
            transitionSpec = {
                if (targetState !is LibrarySubDestination.Root) {
                    SdMotion.screenPushTransition(reducedMotion)
                } else {
                    SdMotion.screenPopTransition(reducedMotion)
                }
            },
            contentKey = { dest ->
                when (dest) {
                    LibrarySubDestination.Root -> "library_root"
                    is LibrarySubDestination.UserPlaylistView -> "library_upl_${dest.playlistId}"
                    is LibrarySubDestination.YouTubePlaylistView -> "library_ytpl_${dest.playlistId}"
                }
            },
            modifier = Modifier.fillMaxSize(),
            label = "library_subdestination_transition"
        ) { dest ->
            when (dest) {
                is LibrarySubDestination.YouTubePlaylistView -> {
                    val displayPlaylist = youTubeState.selectedPlaylist?.takeIf { it.id == dest.playlistId }
                        ?: lastSelectedYouTubePlaylist
                    if (displayPlaylist != null) {
                        YouTubePlaylistDetailView(
                            playlist = displayPlaylist,
                            tracks = youTubeState.selectedPlaylistTracks.filter { it.videoId !in hiddenIds },
                            isLoading = youTubeState.isLoadingTracks,
                            errorMessage = youTubeState.errorMessage,
                            activeVideoId = activeVideoId,
                            activeParentId = activeParentId,
                            isPlaying = isPlaying,
                            offlineIds = libraryState.offlineIds,
                            downloadProgress = downloadProgress,
                            downloadTasks = downloadTasks,
                            bottomClearance = bottomClearance,
                            scrollToTrackToken = if (libraryFocusTarget.keepYouTubePlaylistOpen) libraryFocusTarget.token else 0,
                            onBack = onCloseYouTubePlaylist,
                            onPlayTracks = { tr, idx ->
                                onPlayCollectionTracks(
                                    tr,
                                    idx,
                                    ActiveSourceKeys.youtubePlaylist(displayPlaylist.id),
                                    displayPlaylist.title
                                )
                            },
                            onOpenTrackMenu = onOpenTrackMenu,
                            onSearchModeChanged = onSearchModeChanged,
                            offlineSizesById = offlineSizesById,
                            knownStreamSizesById = knownStreamSizesById,
                            preferredBitrateKbps = preferredBitrateKbps
                        )
                    }
                }
                is LibrarySubDestination.UserPlaylistView -> {
                    val displayPlaylist = visiblePlaylists.firstOrNull { it.id == dest.playlistId }
                        ?: lastOpenedPlaylist
                    if (displayPlaylist != null) {
                        UserPlaylistDetailView(
                            playlist = displayPlaylist,
                            activeVideoId = activeVideoId,
                            activeParentId = activeParentId,
                            isPlaying = isPlaying,
                            offlineIds = libraryState.offlineIds,
                            downloadTasks = downloadTasks,
                            bottomClearance = bottomClearance,
                            scrollToTrackToken = if (libraryFocusTarget.userPlaylistId == displayPlaylist.id) libraryFocusTarget.token else 0,
                            onBack = { openPlaylistId = null },
                            onPlayTracks = { tr, idx ->
                                onPlayCollectionTracks(
                                    tr,
                                    idx,
                                    ActiveSourceKeys.userPlaylist(displayPlaylist.id),
                                    displayPlaylist.name
                                )
                            },
                            onRename = { renamingPlaylist = displayPlaylist },
                            onDelete = {
                                playlistPendingDelete = displayPlaylist
                            },
                            onRemoveTrack = { vid ->
                                val targetTrack = displayPlaylist.tracks.firstOrNull { it.videoId == vid }
                                if (targetTrack != null) {
                                    trackPendingRemoveFromPlaylist = Triple(displayPlaylist.id, displayPlaylist.name, targetTrack)
                                }
                            },
                            onOpenTrackMenu = onOpenTrackMenu,
                            onSearchModeChanged = onSearchModeChanged,
                            offlineSizesById = offlineSizesById,
                            knownStreamSizesById = knownStreamSizesById,
                            preferredBitrateKbps = preferredBitrateKbps
                        )
                    }
                }
                LibrarySubDestination.Root -> {
            val density = LocalDensity.current
            val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            var headerHeightPx by remember { mutableIntStateOf(0) }
            val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
            val effectiveHeaderTopPad = maxOf(
                measuredHeaderTopPad,
                statusTopPad + if (responsive.isLandscape) 56.dp else 98.dp
            )
            val hPad = responsive.screenPadding
            val sectionGap = if (responsive.isNarrow) 9.dp else 11.dp
            val coroutineScope = rememberCoroutineScope()
            val filterRowState = rememberLazyListState()
            val playlistsListState = rememberLazyListState()
            val likedListState = rememberLazyListState()
            val downloadsListState = rememberLazyListState()
            val historyListState = rememberLazyListState()
            val pagerState = rememberPagerState(
                initialPage = LibraryFilter.entries.indexOf(selectedFilter).coerceAtLeast(0),
                pageCount = { LibraryFilter.entries.size }
            )
            LaunchedEffect(pagerState.settledPage) {
                val filterAtPage = LibraryFilter.entries.getOrNull(pagerState.settledPage) ?: return@LaunchedEffect
                val pending = pendingProgrammaticFilterName
                if (pending != null) {
                    if (filterAtPage.name == pending) {
                        pendingProgrammaticFilterName = null
                        pendingSnapToFilter = false
                    }
                    return@LaunchedEffect
                }
                if (selectedFilterName != filterAtPage.name) {
                    selectedFilterName = filterAtPage.name
                }
            }
            LaunchedEffect(selectedFilterName, pendingProgrammaticFilterName) {
                val targetIdx = LibraryFilter.entries.indexOfFirst { it.name == selectedFilterName }.coerceAtLeast(0)
                val isProgrammatic = pendingProgrammaticFilterName == selectedFilterName
                if (pagerState.currentPage != targetIdx) {
                    try {
                        if (isProgrammatic && pendingSnapToFilter) {
                            pagerState.scrollToPage(targetIdx)
                        } else if (isProgrammatic || !pagerState.isScrollInProgress) {
                            pagerState.animateScrollToPage(targetIdx)
                        }
                    } finally {
                        if (pendingProgrammaticFilterName == selectedFilterName) {
                            pendingProgrammaticFilterName = null
                            pendingSnapToFilter = false
                        }
                    }
                } else if (isProgrammatic && pagerState.settledPage == targetIdx) {
                    pendingProgrammaticFilterName = null
                    pendingSnapToFilter = false
                }
                filterRowState.animateScrollToItem(targetIdx)
            }
            val activeTabListState = when (selectedFilter) {
                LibraryFilter.PLAYLISTS -> playlistsListState
                LibraryFilter.LIKED -> likedListState
                LibraryFilter.DOWNLOADS -> downloadsListState
                LibraryFilter.HISTORY -> historyListState
            }
            val headerScrollFraction = rememberHeaderScrollFraction(activeTabListState)
            val focusTargetVid = libraryFocusTarget.targetVideoId ?: activeVideoId
            LaunchedEffect(
                pendingCollectionScrollToken,
                selectedFilter,
                focusTargetVid,
                visibleLikedTracks.size,
                libraryState.offlineTracks.size,
                visibleHistory.size
            ) {
                if (pendingCollectionScrollToken > 0 &&
                    pendingCollectionScrollToken != lastHandledCollectionScrollToken &&
                    !focusTargetVid.isNullOrBlank()
                ) {
                    val cols = responsive.trackColumns
                    val listItemIndex: Int? = when (selectedFilter) {
                        LibraryFilter.LIKED -> {
                            val idx = visibleLikedTracks.indexOfFirst { it.videoId == focusTargetVid }
                            if (idx >= 0) 1 + (if (cols >= 2) idx / 2 else idx) else null
                        }
                        LibraryFilter.DOWNLOADS -> {
                            val idx = libraryState.offlineTracks.indexOfFirst { it.track.videoId == focusTargetVid }
                            if (idx >= 0) {
                                val hasActiveQueue = downloadTasks.values.any { it.status.isActiveOrPending }
                                val queueHeaderCount = if (hasActiveQueue || downloadProgress.isNotEmpty()) 1 else 0
                                1 + queueHeaderCount + (if (cols >= 2) idx / 2 else idx)
                            } else null
                        }
                        LibraryFilter.HISTORY -> {
                            val slice = visibleHistory.take(UserLibraryRepository.MAX_HISTORY_ENTRIES)
                            val idx = slice.indexOfFirst { it.track.videoId == focusTargetVid }
                            if (idx >= 0) 1 + (if (cols >= 2) idx / 2 else idx) else null
                        }
                        LibraryFilter.PLAYLISTS -> null
                    }
                    if (listItemIndex != null) {
                        lastHandledCollectionScrollToken = pendingCollectionScrollToken
                        activeTabListState.scrollToItem(listItemIndex)
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .backdropBlurSource(headerBlurState, bgColor),
                contentAlignment = Alignment.TopCenter
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("library_tab_pager")
                ) { pageIndex ->
                    val pageFilter = LibraryFilter.entries[pageIndex]
                    val pageListState = when (pageFilter) {
                        LibraryFilter.PLAYLISTS -> playlistsListState
                        LibraryFilter.LIKED -> likedListState
                        LibraryFilter.DOWNLOADS -> downloadsListState
                        LibraryFilter.HISTORY -> historyListState
                    }
                    val pageTag = if (pageFilter == selectedFilter) {
                        "library_lazy_column"
                    } else {
                        "library_lazy_column_${pageFilter.name.lowercase()}"
                    }
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        LazyColumn(
                            state = pageListState,
                            modifier = Modifier
                                .widthIn(max = responsive.contentMaxWidth)
                                .fillMaxSize()
                                .testTag(pageTag),
                            contentPadding = PaddingValues(
                                top = effectiveHeaderTopPad + 3.dp,
                                bottom = bottomClearance
                            ),
                            verticalArrangement = Arrangement.spacedBy(sectionGap)
                        ) {
                        // Custom Playlists Section
                        if (pageFilter == LibraryFilter.PLAYLISTS) {
                    item(key = "sec_playlists_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Playlists (${visiblePlaylists.size})",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { showCreateDialog = true }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New", maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    if (visiblePlaylists.isEmpty()) {
                        item(key = "sec_playlists_empty") {
                            EmptyLibraryHint(
                                text = "No custom playlists yet. Tap + to create your first playlist.",
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                        }
                    } else if (responsive.trackColumns >= 2) {
                        val pairedPlaylists = visiblePlaylists.chunked(2)
                        itemsIndexed(pairedPlaylists, key = { idx, pair -> "pl_pair_${pair.first().id}_$idx" }) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { pl ->
                                    LibraryPlaylistRow(
                                        playlist = pl,
                                        isActiveParent = activeParentId == ActiveSourceKeys.userPlaylist(pl.id),
                                        isPlaying = isPlaying,
                                        hPad = 4.dp,
                                        onOpen = { openPlaylistId = pl.id },
                                        onRename = { renamingPlaylist = pl },
                                        onDelete = { playlistPendingDelete = pl },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    } else {
                        items(visiblePlaylists, key = { "pl_${it.id}" }) { pl ->
                            LibraryPlaylistRow(
                                playlist = pl,
                                isActiveParent = activeParentId == ActiveSourceKeys.userPlaylist(pl.id),
                                isPlaying = isPlaying,
                                hPad = hPad,
                                onOpen = { openPlaylistId = pl.id },
                                onRename = { renamingPlaylist = pl },
                                onDelete = { playlistPendingDelete = pl },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Liked Songs Section
                if (pageFilter == LibraryFilter.LIKED) {
                    item(key = "sec_liked_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Liked Songs (${visibleLikedTracks.size})",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (visibleLikedTracks.isNotEmpty()) {
                                TextButton(onClick = { onPlayCollectionTracks(visibleLikedTracks, 0, ActiveSourceKeys.LIKED, "Liked Songs") }) {
                                    Text("Play all", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                    if (visibleLikedTracks.isEmpty()) {
                        item(key = "sec_liked_empty") {
                            EmptyLibraryHint(
                                text = "Tap the heart icon on any song to save it here.",
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                        }
                    } else {
                        val visibleLikedSlice = visibleLikedTracks
                        if (responsive.trackColumns >= 2) {
                            val pairedLiked = visibleLikedSlice.chunked(2)
                            itemsIndexed(pairedLiked, key = { idx, pair -> "liked_pair_${pair.first().videoId}_$idx" }) { _, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { track ->
                                        val idx = visibleLikedTracks.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
                                        Box(modifier = Modifier.weight(1f)) {
                                            LibraryTrackRow(
                                                track = track,
                                                isActive = track.videoId == activeVideoId,
                                                isPlaying = isPlaying,
                                                badge = null,
                                                isDownloaded = track.videoId in libraryState.offlineIds,
                                                downloadTask = downloadTasks[track.videoId],
                                                hPad = 4.dp,
                                                onClick = { onPlayCollectionTracks(visibleLikedTracks, idx, ActiveSourceKeys.LIKED, "Liked Songs") },
                                                onMenu = { onOpenTrackMenu(track) }
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        } else {
                            items(visibleLikedSlice, key = { "liked_${it.videoId}" }) { track ->
                                val idx = visibleLikedTracks.indexOfFirst { it.videoId == track.videoId }.coerceAtLeast(0)
                                LibraryTrackRow(
                                    track = track,
                                    isActive = track.videoId == activeVideoId,
                                    isPlaying = isPlaying,
                                    badge = null,
                                    isDownloaded = track.videoId in libraryState.offlineIds,
                                    downloadTask = downloadTasks[track.videoId],
                                    hPad = hPad,
                                    onClick = { onPlayCollectionTracks(visibleLikedTracks, idx, ActiveSourceKeys.LIKED, "Liked Songs") },
                                    onMenu = { onOpenTrackMenu(track) }
                                )
                            }
                        }
                    }
                }

                // Offline Downloads Section
                if (pageFilter == LibraryFilter.DOWNLOADS) {
                    item(key = "sec_downloads_header") {
                        if (isDownloadSelectionMode) {
                            val allSelected = libraryState.offlineTracks.isNotEmpty() &&
                                selectedDownloadIdSet.size == libraryState.offlineTracks.size
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("downloads_selection_bar"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    IconButton(
                                        onClick = { selectedDownloadIds = emptyList() },
                                        modifier = Modifier.testTag("downloads_selection_cancel_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.cd_exit_selection)
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.downloads_selected_count, selectedDownloadIdSet.size),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = {
                                            selectedDownloadIds = if (allSelected) {
                                                emptyList()
                                            } else {
                                                libraryState.offlineTracks.map { it.track.videoId }
                                            }
                                        },
                                        modifier = Modifier.testTag("downloads_selection_select_all_button")
                                    ) {
                                        Text(
                                            text = if (allSelected) {
                                                stringResource(R.string.downloads_deselect_all)
                                            } else {
                                                stringResource(R.string.downloads_select_all)
                                            },
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    IconButton(
                                        onClick = { showBatchDeleteDownloadsConfirm = true },
                                        modifier = Modifier.testTag("downloads_selection_delete_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = stringResource(R.string.cd_delete_selected_downloads),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Offline Downloads (${libraryState.offlineTracks.size})",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (libraryState.offlineTracks.isNotEmpty()) {
                                    TextButton(
                                        onClick = {
                                            onPlayCollectionTracks(
                                                libraryState.offlineTracks.map { it.track },
                                                0,
                                                ActiveSourceKeys.DOWNLOADS,
                                                "Offline Downloads"
                                            )
                                        }
                                    ) {
                                        Text("Play offline", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                    val hasActiveQueue = downloadTasks.values.any { it.status.isActiveOrPending }
                    if (hasActiveQueue) {
                        item(key = "sec_download_queue") {
                            DownloadQueueSection(
                                downloadTasks = downloadTasks,
                                hPad = hPad,
                                onPauseTrack = onPauseDownload,
                                onResumeTrack = onResumeDownload,
                                onCancelTrack = onCancelDownload,
                                onPauseAll = onPauseAllDownloads,
                                onResumeAll = onResumeAllDownloads,
                                onRequestCancelAll = { showConfirmCancelAllDownloads = true }
                            )
                        }
                    } else if (downloadProgress.isNotEmpty()) {
                        item(key = "sec_active_downloads") {
                            Column(
                                modifier = Modifier.padding(horizontal = hPad),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                downloadProgress.forEach { (vid, pct) ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Downloading ($vid) · ${(pct * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                        LinearProgressIndicator(
                                            progress = { pct.coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (libraryState.offlineTracks.isEmpty() && !hasActiveQueue) {
                        item(key = "sec_downloads_empty") {
                            EmptyLibraryHint(
                                text = "Use the 3-dot menu -> Download on any song to save it for offline playback.",
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                        }
                    } else if (libraryState.offlineTracks.isNotEmpty()) {
                        val offlineQueue = libraryState.offlineTracks.map { it.track }
                        if (responsive.trackColumns >= 2) {
                            val pairedDl = libraryState.offlineTracks.chunked(2)
                            itemsIndexed(pairedDl, key = { idx, pair -> "dl_pair_${pair.first().track.videoId}_$idx" }) { _, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { item ->
                                        val idx = offlineQueue.indexOfFirst { it.videoId == item.track.videoId }.coerceAtLeast(0)
                                        val sizeLabel = formatAudioFileSize(item.sizeBytes).ifBlank { "0 KB" }
                                        val isSelected = item.track.videoId in selectedDownloadIdSet
                                        Box(modifier = Modifier.weight(1f)) {
                                            LibraryTrackRow(
                                                track = item.track,
                                                isActive = item.track.videoId == activeVideoId,
                                                isPlaying = isPlaying,
                                                badge = "Offline · $sizeLabel",
                                                hPad = 4.dp,
                                                selectionMode = isDownloadSelectionMode,
                                                isSelected = isSelected,
                                                testTagOverride = "download_track_row_${item.track.videoId}",
                                                onClick = {
                                                    if (isDownloadSelectionMode) {
                                                        toggleDownloadSelection(item.track.videoId)
                                                    } else {
                                                        onPlayCollectionTracks(offlineQueue, idx, ActiveSourceKeys.DOWNLOADS, "Offline Downloads")
                                                    }
                                                },
                                                onLongClick = {
                                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    toggleDownloadSelection(item.track.videoId)
                                                },
                                                onMenu = { onOpenTrackMenu(item.track) },
                                                trailingAction = if (isDownloadSelectionMode) null else {
                                                    {
                                                        IconButton(
                                                            onClick = { downloadPendingDelete = item.track },
                                                            modifier = Modifier.testTag("delete_download_button_${item.track.videoId}")
                                                        ) {
                                                            Icon(
                                                                Icons.Rounded.DeleteOutline,
                                                                contentDescription = "Remove download",
                                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        } else {
                            itemsIndexed(libraryState.offlineTracks, key = { idx, item -> "dl_${item.track.videoId}_$idx" }) { _, item ->
                                val idx = offlineQueue.indexOfFirst { it.videoId == item.track.videoId }.coerceAtLeast(0)
                                val sizeLabel = formatAudioFileSize(item.sizeBytes).ifBlank { "0 KB" }
                                val isSelected = item.track.videoId in selectedDownloadIdSet
                                LibraryTrackRow(
                                    track = item.track,
                                    isActive = item.track.videoId == activeVideoId,
                                    isPlaying = isPlaying,
                                    badge = "Offline · $sizeLabel",
                                    hPad = hPad,
                                    selectionMode = isDownloadSelectionMode,
                                    isSelected = isSelected,
                                    testTagOverride = "download_track_row_${item.track.videoId}",
                                    onClick = {
                                        if (isDownloadSelectionMode) {
                                            toggleDownloadSelection(item.track.videoId)
                                        } else {
                                            onPlayCollectionTracks(offlineQueue, idx, ActiveSourceKeys.DOWNLOADS, "Offline Downloads")
                                        }
                                    },
                                    onLongClick = {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                        toggleDownloadSelection(item.track.videoId)
                                    },
                                    onMenu = { onOpenTrackMenu(item.track) },
                                    trailingAction = if (isDownloadSelectionMode) null else {
                                        {
                                            IconButton(
                                                onClick = { downloadPendingDelete = item.track },
                                                modifier = Modifier.testTag("delete_download_button_${item.track.videoId}")
                                            ) {
                                                Icon(
                                                    Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Remove download",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // Listening History Section
                if (pageFilter == LibraryFilter.HISTORY) {
                    item(key = "sec_history_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Listening History (${visibleHistory.size})",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (visibleHistory.isNotEmpty()) {
                                TextButton(
                                    onClick = { showClearHistoryConfirm = true },
                                    modifier = Modifier.testTag("history_clear_button")
                                ) { Text("Clear", maxLines = 1, softWrap = false) }
                            }
                        }
                    }
                    if (visibleHistory.isEmpty()) {
                        item(key = "sec_history_empty") {
                            EmptyLibraryHint(
                                text = "Songs you listen to will automatically appear here.",
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                        }
                    } else {
                        val visibleHistorySlice = visibleHistory.take(UserLibraryRepository.MAX_HISTORY_ENTRIES)
                        val historyQueue = visibleHistorySlice.map { it.track }
                        if (responsive.trackColumns >= 2) {
                            val pairedHist = visibleHistorySlice.chunked(2)
                            itemsIndexed(pairedHist, key = { idx, pair -> "hist_pair_${pair.first().track.videoId}_$idx" }) { _, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    pair.forEach { entry ->
                                        val idx = historyQueue.indexOfFirst { it.videoId == entry.track.videoId }.coerceAtLeast(0)
                                        val histBadge = if (entry.playCount > 1) "${entry.playCount} plays" else null
                                        Box(modifier = Modifier.weight(1f)) {
                                            LibraryTrackRow(
                                                track = entry.track,
                                                isActive = entry.track.videoId == activeVideoId,
                                                isPlaying = isPlaying,
                                                badge = histBadge,
                                                isDownloaded = entry.track.videoId in libraryState.offlineIds,
                                                downloadTask = downloadTasks[entry.track.videoId],
                                                hPad = 4.dp,
                                                onClick = { onPlayCollectionTracks(historyQueue, idx, ActiveSourceKeys.HISTORY, "Listening History") },
                                                onMenu = { onOpenTrackMenu(entry.track) }
                                            )
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        } else {
                            itemsIndexed(visibleHistorySlice, key = { idx, entry -> "hist_${entry.track.videoId}_$idx" }) { _, entry ->
                                val idx = historyQueue.indexOfFirst { it.videoId == entry.track.videoId }.coerceAtLeast(0)
                                val histBadge = if (entry.playCount > 1) "${entry.playCount} plays" else null
                                LibraryTrackRow(
                                    track = entry.track,
                                    isActive = entry.track.videoId == activeVideoId,
                                    isPlaying = isPlaying,
                                    badge = histBadge,
                                    isDownloaded = entry.track.videoId in libraryState.offlineIds,
                                    downloadTask = downloadTasks[entry.track.videoId],
                                    hPad = hPad,
                                    onClick = { onPlayCollectionTracks(historyQueue, idx, ActiveSourceKeys.HISTORY, "Listening History") },
                                    onMenu = { onOpenTrackMenu(entry.track) }
                                )
                            }
                        }
                    }
                }
                    }
                }
            }
            }

            // Floating scroll-aware Liquid Glass Top Header with sticky Home-style filter chips
            LiquidGlassTopHeaderBar(
                backdropBlurState = headerBlurState,
                fallbackBackgroundColor = bgColor,
                blurRadius = 18.dp,
                scrollFraction = headerScrollFraction,
                onHeightChanged = { headerHeightPx = it },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .testTag("library_top_header")
            ) {
                val actionsCapsule: @Composable () -> Unit = {
                    val isCompactLandscape = responsive.isLandscapeCompactPhone
                    val actionCapsuleHeight = if (isCompactLandscape) 40.dp else 48.dp
                    val actionButtonSize = if (isCompactLandscape) 40.dp else 44.dp
                    GlossyGlassSurface(
                        modifier = Modifier.height(actionCapsuleHeight),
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
                            horizontalArrangement = Arrangement.spacedBy(if (isCompactLandscape) 2.dp else 0.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(actionButtonSize)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { showCreateDialog = true },
                                contentAlignment = Alignment.Center
                            ) {
                                GlassContrastIcon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Create playlist",
                                    tint = glassPrimaryTextColor(isDark),
                                    isDark = isDark,
                                    modifier = Modifier.size(if (isCompactLandscape) 22.dp else 24.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(actionButtonSize)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button, onClick = onOpenSettings),
                                contentAlignment = Alignment.Center
                            ) {
                                GlassContrastIcon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    tint = glassPrimaryTextColor(isDark),
                                    isDark = isDark,
                                    modifier = Modifier.size(if (isCompactLandscape) 21.dp else 23.dp)
                                )
                            }
                        }
                    }
                }

                val filterChipsRow: @Composable (Modifier, PaddingValues) -> Unit = { rowModifier, contentPad ->
                    LazyRow(
                        state = filterRowState,
                        modifier = rowModifier.testTag("library_filters_row"),
                        contentPadding = contentPad,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(LibraryFilter.entries, key = { it.name }) { filter ->
                            val selected = selectedFilter == filter
                            val pillBg by animateColorAsState(
                                targetValue = if (selected) {
                                    LIBRARY_SKY_PILL.copy(alpha = if (isDark) 0.22f else 0.28f)
                                } else {
                                    Color.Transparent
                                },
                                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                                label = "library_chip_bg_${filter.name}"
                            )
                            val pillBorder by animateColorAsState(
                                targetValue = if (selected) {
                                    LIBRARY_SKY_PILL.copy(alpha = if (isDark) 0.78f else 0.92f)
                                } else {
                                    Color.Transparent
                                },
                                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                                label = "library_chip_border_${filter.name}"
                            )
                            val pillTextColor by animateColorAsState(
                                targetValue = when {
                                    selected && isDark -> LIBRARY_SKY_PILL
                                    selected -> LIBRARY_SKY_TEXT
                                    isDark -> Color.White
                                    else -> Color(0xFF0F172A)
                                },
                                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                                label = "library_chip_text_${filter.name}"
                            )
                            val chipTextShadow = rememberGlassTextShadow(isDark)
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .clickable(role = Role.Tab) {
                                        selectedFilterName = filter.name
                                        pendingProgrammaticFilterName = filter.name
                                        pendingSnapToFilter = false
                                    }
                                    .testTag("library_filter_${filter.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                GlossyGlassSurface(
                                    modifier = Modifier.height(if (responsive.isLandscapeCompactPhone) 31.dp else 35.dp),
                                    shape = CircleShape,
                                    shadowElevation = if (selected) 6.dp else 10.dp,
                                    frostedAlpha = glassFrostedAlpha(isDark),
                                    specularStrength = if (selected) 0.72f else glassSpecularStrength(isDark),
                                    backdropBlurState = headerBlurState,
                                    blurRadius = GLASS_BLUR_RADIUS,
                                    surfaceTintColor = pillBg,
                                    borderColorOverride = if (selected) pillBorder else Color.Unspecified
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .padding(horizontal = if (responsive.isNarrow) 12.dp else 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = filter.label,
                                            style = MaterialTheme.typography.labelMedium.copy(shadow = chipTextShadow),
                                            fontWeight = FontWeight.SemiBold,
                                            color = pillTextColor,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (responsive.isLandscape) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .widthIn(max = responsive.contentMaxWidth)
                            .fillMaxWidth()
                            .padding(
                                horizontal = hPad,
                                vertical = if (responsive.isLandscapeCompactPhone) 4.dp else 6.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Library",
                            style = if (responsive.isLandscapeCompactPhone) {
                                MaterialTheme.typography.titleLarge
                            } else {
                                MaterialTheme.typography.headlineSmall
                            },
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        filterChipsRow(Modifier.weight(1f), PaddingValues(horizontal = 2.dp))
                        actionsCapsule()
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .widthIn(max = responsive.contentMaxWidth)
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Library",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )

                            actionsCapsule()
                        }

                        // Sticky HomeScreen-style Liquid Glass filter chips row
                        filterChipsRow(Modifier.fillMaxWidth(), PaddingValues(horizontal = hPad))
                    }
                }
            }
            }
        }
            }
        }
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onCreate = { name ->
                showCreateDialog = false
                onCreatePlaylist(name)
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    renamingPlaylist?.let { target ->
        CreatePlaylistDialog(
            initialName = target.name,
            title = "Rename playlist",
            confirmLabel = "Save",
            onCreate = { newName ->
                onRenamePlaylist(target.id, newName)
                renamingPlaylist = null
            },
            onDismiss = { renamingPlaylist = null }
        )
    }

    playlistPendingDelete?.let { target ->
        SdAnimatedAlertDialog(
            onDismissRequest = { playlistPendingDelete = null },
            modifier = Modifier.testTag("confirm_delete_playlist_dialog"),
            title = { Text(stringResource(R.string.confirm_delete_playlist_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.confirm_delete_playlist_body, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (openPlaylistId == target.id) {
                            openPlaylistId = null
                        }
                        onDeletePlaylist(target.id)
                        playlistPendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_playlist_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_delete_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { playlistPendingDelete = null } }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    downloadPendingDelete?.let { target ->
        SdAnimatedAlertDialog(
            onDismissRequest = { downloadPendingDelete = null },
            modifier = Modifier.testTag("confirm_delete_download_dialog"),
            title = { Text(stringResource(R.string.confirm_delete_download_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.confirm_delete_download_body, target.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDownload(target)
                        downloadPendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_download_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_delete_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { downloadPendingDelete = null } }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    if (showBatchDeleteDownloadsConfirm) {
        val selectedTracks = libraryState.offlineTracks
            .filter { it.track.videoId in selectedDownloadIdSet }
            .map { it.track }
        SdAnimatedAlertDialog(
            onDismissRequest = { showBatchDeleteDownloadsConfirm = false },
            modifier = Modifier.testTag("confirm_delete_downloads_batch_dialog"),
            title = {
                Text(
                    text = stringResource(R.string.confirm_delete_downloads_title, selectedTracks.size),
                    fontWeight = FontWeight.Bold
                )
            },
            text = { Text(stringResource(R.string.confirm_delete_downloads_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDownloads(selectedTracks)
                        selectedDownloadIds = emptyList()
                        showBatchDeleteDownloadsConfirm = false
                    },
                    modifier = Modifier.testTag("confirm_delete_downloads_batch_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_delete_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { showBatchDeleteDownloadsConfirm = false } }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    if (showClearHistoryConfirm) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showClearHistoryConfirm = false },
            modifier = Modifier.testTag("confirm_clear_history_dialog"),
            title = { Text(stringResource(R.string.confirm_clear_history_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.confirm_clear_history_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearHistory()
                        showClearHistoryConfirm = false
                    },
                    modifier = Modifier.testTag("confirm_clear_history_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_clear_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { showClearHistoryConfirm = false } }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    trackPendingRemoveFromPlaylist?.let { (playlistId, playlistName, targetTrack) ->
        SdAnimatedAlertDialog(
            onDismissRequest = { trackPendingRemoveFromPlaylist = null },
            modifier = Modifier.testTag("confirm_remove_from_playlist_dialog"),
            title = { Text(stringResource(R.string.confirm_remove_from_playlist_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.confirm_remove_from_playlist_body, targetTrack.title, playlistName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemoveFromPlaylist(playlistId, targetTrack.videoId)
                        trackPendingRemoveFromPlaylist = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_remove_from_playlist_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_remove_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { trackPendingRemoveFromPlaylist = null } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_remove_from_playlist_button")
                ) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    if (showConfirmCancelAllDownloads) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showConfirmCancelAllDownloads = false },
            modifier = Modifier.testTag("confirm_cancel_all_dl_dialog"),
            title = { Text("Cancel all downloads?", fontWeight = FontWeight.Bold) },
            text = { Text("All queued and active downloads will be stopped and cleared from the queue.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCancelAllDownloads()
                        showConfirmCancelAllDownloads = false
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_cancel_all_dl_button")
                ) {
                    Text("Cancel All", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(onClick = { requestDismiss?.invoke() ?: run { showConfirmCancelAllDownloads = false } }) {
                    Text("Keep")
                }
            }
        )
    }
}

@Composable
private fun UserPlaylistDetailView(
    playlist: UserPlaylist,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    offlineIds: Set<String> = emptySet(),
    downloadTasks: Map<String, DownloadTask> = emptyMap(),
    bottomClearance: androidx.compose.ui.unit.Dp,
    scrollToTrackToken: Int = 0,
    onBack: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onRemoveTrack: (String) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onSearchModeChanged: (Boolean) -> Unit = {},
    offlineSizesById: Map<String, Long> = emptyMap(),
    knownStreamSizesById: Map<String, Long> = emptyMap(),
    preferredBitrateKbps: Int = 160
) {
    val detailBlurState = rememberBackdropBlurState()
    val isDark = isSdDarkTheme()
    val baseBg = MaterialTheme.colorScheme.background
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val iconTint = if (isDark) Color.White else Color(0xFF0F172A)

    val collageUrls = remember(playlist.tracks) {
        resolvePlaylistCollageUrls(playlist.tracks.map { it.thumbnail })
    }
    val screenBg = rememberPlaylistDominantColor(artworkUrls = collageUrls, fallbackColor = baseBg)

    var isSearchOpen by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(playlist.id) { mutableStateOf("") }

    LaunchedEffect(isSearchOpen) {
        onSearchModeChanged(isSearchOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onSearchModeChanged(false) }
    }

    val filteredTracks = remember(playlist.tracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) playlist.tracks
        else playlist.tracks.filter {
            it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(screenBg)
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val heroHeight = if (responsive.isShortScreen || responsive.isLandscape) {
            (statusTopPad + 232.dp).coerceAtMost(maxHeight * 0.62f)
        } else {
            (statusTopPad + 368.dp).coerceIn(330.dp, 420.dp)
        }
        val trackCountText = "${playlist.tracks.size} ${if (playlist.tracks.size == 1) "track" else "tracks"}"
        val listState = rememberLazyListState()
        val headerScrollFraction = rememberHeaderScrollFraction(listState)
        val density = LocalDensity.current
        var lastHandledScrollToken by remember { mutableIntStateOf(0) }
        LaunchedEffect(scrollToTrackToken, playlist.id, activeVideoId, playlist.tracks.size) {
            if (scrollToTrackToken > 0 &&
                scrollToTrackToken != lastHandledScrollToken &&
                activeVideoId != null
            ) {
                val targetIdx = playlist.tracks.indexOfFirst { it.videoId == activeVideoId }
                if (targetIdx >= 0) {
                    if (searchQuery.isNotBlank() && filteredTracks.none { it.videoId == activeVideoId }) {
                        searchQuery = ""
                    }
                    lastHandledScrollToken = scrollToTrackToken
                    val topOffsetPx = with(density) { (statusTopPad + 76.dp).roundToPx() }
                    listState.scrollToItem(index = targetIdx + 1, scrollOffset = -topOffsetPx)
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = responsive.detailMaxWidth)
                .fillMaxSize()
                .background(screenBg)
                .backdropBlurSource(detailBlurState, screenBg),
            contentPadding = PaddingValues(bottom = bottomClearance)
        ) {
            item(key = "upl_header") {
                ImmersivePlaylistHeroHeader(
                    title = playlist.name,
                    author = "Your Library",
                    metaLine = "Playlist",
                    collageUrls = collageUrls,
                    surfaceColor = screenBg,
                    heroHeight = heroHeight,
                    titleStyle = MaterialTheme.typography.headlineSmall,
                    description = null,
                    trackCountLabel = if (searchQuery.isNotBlank()) {
                        "${filteredTracks.size} of $trackCountText"
                    } else {
                        trackCountText
                    },
                    canPlay = playlist.tracks.isNotEmpty(),
                    canShuffle = playlist.tracks.size > 1,
                    onPlay = { onPlayTracks(playlist.tracks, 0) },
                    onShuffle = { onPlayTracks(playlist.tracks.shuffled(), 0) }
                )
            }
            if (playlist.tracks.isEmpty()) {
                item(key = "upl_empty") {
                    EmptyLibraryHint(
                        text = "This playlist is empty. Tap the 3-dot menu -> Add to a playlist on any song.",
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            } else if (filteredTracks.isEmpty()) {
                item(key = "upl_search_empty") {
                    EmptyLibraryHint(
                        text = "No matching tracks in this playlist.",
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            } else {
                itemsIndexed(filteredTracks, key = { idx, tr -> "plt_${tr.videoId}_$idx" }) { idx, track ->
                    val isCurrent = track.videoId == activeVideoId
                    ImmersivePlaylistTrackRow(
                        title = track.title,
                        artistSubtitle = track.artist,
                        artworkUrl = track.thumbnail,
                        isCurrent = isCurrent,
                        isDownloaded = track.videoId in offlineIds,
                        downloadTask = downloadTasks[track.videoId],
                        onClick = { onPlayTracks(filteredTracks, idx) },
                        rowTestTag = if (isCurrent) "active_track_row_${track.videoId}" else null,
                        trailingExtra = {
                            IconButton(
                                onClick = { onRemoveTrack(track.videoId) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.RemoveCircleOutline,
                                    contentDescription = "Remove from playlist",
                                    tint = iconTint.copy(alpha = 0.65f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        menuButton = {
                            IconButton(
                                onClick = { onOpenTrackMenu(track) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Track options",
                                    tint = if (isCurrent) MaterialTheme.colorScheme.primary else iconTint.copy(alpha = 0.85f)
                                )
                            }
                        }
                    )
                }
            }
        }

        PlaylistFloatingGlassTopBar(
            backdropBlurState = detailBlurState,
            onBack = onBack,
            searchQuery = searchQuery,
            isSearchOpen = isSearchOpen,
            onToggleSearch = {
                isSearchOpen = !isSearchOpen
                if (!isSearchOpen) searchQuery = ""
            },
            onSearchQueryChange = { searchQuery = it },
            fallbackBackgroundColor = screenBg,
            scrollFraction = headerScrollFraction,
            maxContentWidth = responsive.detailMaxWidth,
            primaryActionIcon = {
                IconButton(onClick = onRename, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Rename playlist",
                        tint = iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            },
            moreActionSlot = {
                var menuExpanded by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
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
                            text = { Text("Rename Playlist") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Playlist", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        val searchContext = LocalContext.current
        val searchReducedMotion = remember(searchContext) { SdMotion.isReducedMotionEnabled(searchContext) }
        AnimatedVisibility(
            visible = isSearchOpen,
            enter = SdMotion.overlaySearchEnterTransition(searchReducedMotion),
            exit = SdMotion.overlaySearchExitTransition(searchReducedMotion),
            modifier = Modifier.fillMaxSize()
        ) {
            val searchItems = remember(
                filteredTracks,
                activeVideoId,
                offlineIds,
                downloadTasks
            ) {
                filteredTracks.mapIndexed { idx, track ->
                    PlaylistSearchTrackItem(
                        key = "upls_${track.videoId}_$idx",
                        videoId = track.videoId,
                        title = track.title,
                        artistSubtitle = track.artist,
                        artworkUrl = track.thumbnail,
                        isCurrent = track.videoId == activeVideoId,
                        isDownloaded = track.videoId in offlineIds,
                        downloadTask = downloadTasks[track.videoId]
                    )
                }
            }
            PlaylistSearchFullScreenOverlay(
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                onClose = {
                    isSearchOpen = false
                    searchQuery = ""
                },
                items = searchItems,
                hasAnyPlaylistTracks = playlist.tracks.isNotEmpty(),
                emptyFilteredMessage = "No matching tracks in this playlist.",
                emptyPlaylistMessage = "This playlist is empty.",
                maxContentWidth = responsive.detailMaxWidth,
                backHandlerEnabled = isSearchOpen,
                onItemClick = { idx ->
                    onPlayTracks(filteredTracks, idx)
                },
                onItemMenuClick = { idx ->
                    filteredTracks.getOrNull(idx)?.let(onOpenTrackMenu)
                }
            )
        }
    }
}

@Composable
private fun LibraryPlaylistRow(
    playlist: UserPlaylist,
    isActiveParent: Boolean = false,
    isPlaying: Boolean = false,
    hPad: androidx.compose.ui.unit.Dp,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val plKey = ActiveSourceKeys.userPlaylist(playlist.id)
    Row(
        modifier = modifier
            .activePlaylistHighlight(isActiveParent, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .padding(
                horizontal = hPad,
                vertical = 4.dp
            )
            .then(if (isActiveParent) Modifier.testTag("active_parent_card_$plKey") else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ArtworkImage(
            url = playlist.tracks.firstOrNull()?.thumbnail,
            contentDescription = playlist.name,
            modifier = Modifier.size(50.dp),
            shape = ArtworkShape.ROUNDED,
            decodeSizePx = 180
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isActiveParent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${playlist.tracks.size} songs",
                style = MaterialTheme.typography.bodySmall,
                color = if (isActiveParent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onRename) {
            Icon(
                Icons.Rounded.Edit,
                contentDescription = "Rename",
                tint = if (isActiveParent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = "Delete",
                tint = if (isActiveParent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryTrackRow(
    track: QueueTrack,
    isActive: Boolean,
    isPlaying: Boolean = false,
    badge: String?,
    isDownloaded: Boolean = false,
    downloadTask: DownloadTask? = null,
    hPad: androidx.compose.ui.unit.Dp = 16.dp,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    testTagOverride: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onMenu: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val rowBg = when {
        isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isSelected) (hPad - 6.dp).coerceAtLeast(0.dp) else 0.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .activeTrackHighlight(isActive && !selectionMode, RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(
                horizontal = if (isSelected) 8.dp else hPad,
                vertical = if (isSelected) 6.dp else 4.dp
            )
            .then(
                when {
                    testTagOverride != null -> Modifier.testTag(testTagOverride)
                    isActive -> Modifier.testTag("active_track_row_${track.videoId}")
                    else -> Modifier
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (selectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                modifier = Modifier.testTag("select_download_checkbox_${track.videoId}")
            )
        }
        ArtworkImage(
            url = track.thumbnail,
            contentDescription = track.title,
            modifier = Modifier.size(48.dp),
            shape = ArtworkShape.ROUNDED,
            decodeSizePx = 180
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isActive && !selectionMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isDownloaded || (downloadTask != null && downloadTask.status.isActiveOrPending)) {
                    TrackDownloadBadge(
                        isDownloaded = isDownloaded,
                        task = downloadTask,
                        size = 14.dp
                    )
                }
                Text(
                    text = if (!badge.isNullOrBlank()) "${track.artist} · $badge" else track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isActive && !selectionMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!selectionMode) {
            trailingAction?.invoke()
            IconButton(onClick = onMenu) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track options",
                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryHint(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun YouTubePlaylistDetailView(
    playlist: YouTubePlaylistSummary,
    tracks: List<QueueTrack>,
    isLoading: Boolean,
    errorMessage: String?,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    offlineIds: Set<String> = emptySet(),
    downloadProgress: Map<String, Float> = emptyMap(),
    downloadTasks: Map<String, DownloadTask> = emptyMap(),
    bottomClearance: androidx.compose.ui.unit.Dp,
    scrollToTrackToken: Int = 0,
    onBack: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onSearchModeChanged: (Boolean) -> Unit = {},
    offlineSizesById: Map<String, Long> = emptyMap(),
    knownStreamSizesById: Map<String, Long> = emptyMap(),
    preferredBitrateKbps: Int = 160
) {
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val baseBg = MaterialTheme.colorScheme.background
    val blurState = rememberBackdropBlurState()
    val isDark = isSdDarkTheme()
    val iconTint = if (isDark) Color.White else Color(0xFF0F172A)

    val collageUrls = remember(tracks, playlist.thumbnail) {
        resolvePlaylistCollageUrls(
            trackThumbnails = tracks.map { it.thumbnail },
            fallbackThumbnail = playlist.thumbnail
        )
    }
    val screenBg = rememberPlaylistDominantColor(artworkUrls = collageUrls, fallbackColor = baseBg)

    var isSearchOpen by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(playlist.id) { mutableStateOf("") }

    LaunchedEffect(isSearchOpen) {
        onSearchModeChanged(isSearchOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onSearchModeChanged(false) }
    }

    val filteredTracks = remember(tracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) tracks
        else tracks.filter {
            it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(screenBg)) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val heroHeight = if (responsive.isShortScreen || responsive.isLandscape) {
            (statusTopPad + 232.dp).coerceAtMost(maxHeight * 0.62f)
        } else {
            (statusTopPad + 368.dp).coerceIn(330.dp, 420.dp)
        }
        val trackCountText = "${tracks.size} ${if (tracks.size == 1) "track" else "tracks"}"
        val listState = rememberLazyListState()
        val headerScrollFraction = rememberHeaderScrollFraction(listState)
        val density = LocalDensity.current
        var lastHandledScrollToken by remember { mutableIntStateOf(0) }
        LaunchedEffect(scrollToTrackToken, playlist.id, activeVideoId, isLoading, tracks.size) {
            if (scrollToTrackToken > 0 &&
                scrollToTrackToken != lastHandledScrollToken &&
                !isLoading &&
                activeVideoId != null
            ) {
                val targetIdx = tracks.indexOfFirst { it.videoId == activeVideoId }
                if (targetIdx >= 0) {
                    if (searchQuery.isNotBlank() && filteredTracks.none { it.videoId == activeVideoId }) {
                        searchQuery = ""
                    }
                    lastHandledScrollToken = scrollToTrackToken
                    val topOffsetPx = with(density) { (statusTopPad + 76.dp).roundToPx() }
                    listState.scrollToItem(index = targetIdx + 1, scrollOffset = -topOffsetPx)
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = responsive.detailMaxWidth)
                .fillMaxSize()
                .background(screenBg)
                .backdropBlurSource(blurState, screenBg),
            contentPadding = PaddingValues(bottom = bottomClearance)
        ) {
            item(key = "yt_pl_hero") {
                ImmersivePlaylistHeroHeader(
                    title = playlist.title,
                    author = "YouTube",
                    metaLine = "Playlist",
                    collageUrls = collageUrls,
                    surfaceColor = screenBg,
                    heroHeight = heroHeight,
                    titleStyle = MaterialTheme.typography.titleLarge,
                    description = null,
                    trackCountLabel = if (searchQuery.isNotBlank()) {
                        "${filteredTracks.size} of $trackCountText"
                    } else {
                        trackCountText
                    },
                    canPlay = tracks.isNotEmpty(),
                    canShuffle = tracks.size > 1,
                    onPlay = { onPlayTracks(tracks, 0) },
                    onShuffle = { onPlayTracks(tracks.shuffled(), 0) }
                )
            }
            if (isLoading) {
                item(key = "yt_pl_loading") {
                    com.sdmusic.app.ui.components.PlaylistTrackRowsSkeleton(
                        itemCount = 6,
                        hPad = 16.dp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            } else if (!errorMessage.isNullOrBlank()) {
                item(key = "yt_pl_error") {
                    EmptyLibraryHint(text = errorMessage, modifier = Modifier.padding(horizontal = 16.dp))
                }
            } else if (tracks.isEmpty()) {
                item(key = "yt_pl_empty") {
                    EmptyLibraryHint(text = "This playlist has no playable songs.", modifier = Modifier.padding(horizontal = 16.dp))
                }
            } else if (filteredTracks.isEmpty()) {
                item(key = "yt_pl_search_empty") {
                    EmptyLibraryHint(text = "No matching tracks in this playlist.", modifier = Modifier.padding(horizontal = 16.dp))
                }
            } else {
                itemsIndexed(filteredTracks, key = { idx, tr -> "yt_pl_tr_${tr.videoId}_$idx" }) { idx, track ->
                    val isCurrent = track.videoId == activeVideoId
                    ImmersivePlaylistTrackRow(
                        title = track.title,
                        artistSubtitle = track.artist,
                        artworkUrl = track.thumbnail,
                        isCurrent = isCurrent,
                        isDownloaded = track.videoId in offlineIds,
                        downloadTask = downloadTasks[track.videoId],
                        onClick = { onPlayTracks(filteredTracks, idx) },
                        rowTestTag = if (isCurrent) "active_track_row_${track.videoId}" else null,
                        menuButton = {
                            IconButton(
                                onClick = { onOpenTrackMenu(track) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Track options",
                                    tint = if (isCurrent) MaterialTheme.colorScheme.primary else iconTint.copy(alpha = 0.85f)
                                )
                            }
                        }
                    )
                }
            }
        }

        PlaylistFloatingGlassTopBar(
            backdropBlurState = blurState,
            onBack = onBack,
            searchQuery = searchQuery,
            isSearchOpen = isSearchOpen,
            onToggleSearch = {
                isSearchOpen = !isSearchOpen
                if (!isSearchOpen) searchQuery = ""
            },
            onSearchQueryChange = { searchQuery = it },
            fallbackBackgroundColor = screenBg,
            scrollFraction = headerScrollFraction,
            maxContentWidth = responsive.detailMaxWidth,
            moreActionSlot = if (tracks.isNotEmpty()) {
                {
                    var menuExpanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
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
                                text = { Text("Shuffle Play") },
                                leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onPlayTracks(tracks.shuffled(), 0)
                                }
                            )
                        }
                    }
                }
            } else null,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        val searchContext = LocalContext.current
        val searchReducedMotion = remember(searchContext) { SdMotion.isReducedMotionEnabled(searchContext) }
        AnimatedVisibility(
            visible = isSearchOpen,
            enter = SdMotion.overlaySearchEnterTransition(searchReducedMotion),
            exit = SdMotion.overlaySearchExitTransition(searchReducedMotion),
            modifier = Modifier.fillMaxSize()
        ) {
            val searchItems = remember(
                filteredTracks,
                activeVideoId,
                offlineIds,
                downloadTasks
            ) {
                filteredTracks.mapIndexed { idx, track ->
                    PlaylistSearchTrackItem(
                        key = "ytpls_${track.videoId}_$idx",
                        videoId = track.videoId,
                        title = track.title,
                        artistSubtitle = track.artist,
                        artworkUrl = track.thumbnail,
                        isCurrent = track.videoId == activeVideoId,
                        isDownloaded = track.videoId in offlineIds,
                        downloadTask = downloadTasks[track.videoId]
                    )
                }
            }
            PlaylistSearchFullScreenOverlay(
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                onClose = {
                    isSearchOpen = false
                    searchQuery = ""
                },
                items = searchItems,
                hasAnyPlaylistTracks = tracks.isNotEmpty(),
                emptyFilteredMessage = "No matching tracks in this playlist.",
                emptyPlaylistMessage = "This playlist has no playable songs.",
                maxContentWidth = responsive.detailMaxWidth,
                backHandlerEnabled = isSearchOpen,
                onItemClick = { idx ->
                    onPlayTracks(filteredTracks, idx)
                },
                onItemMenuClick = { idx ->
                    filteredTracks.getOrNull(idx)?.let(onOpenTrackMenu)
                }
            )
        }
    }
}

