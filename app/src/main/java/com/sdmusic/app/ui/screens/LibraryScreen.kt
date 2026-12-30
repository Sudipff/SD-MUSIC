package com.sdmusic.app.ui.screens

import androidx.activity.compose.BackHandler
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
import com.sdmusic.app.data.model.DownloadedPlaylist
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.PlaylistDownloadState
import com.sdmusic.app.data.model.PlaylistDownloadStatus
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.model.computePlaylistDownloadStatus
import com.sdmusic.app.data.youtube.YouTubeLibraryUiState
import com.sdmusic.app.data.youtube.YouTubePlaylistSummary
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.CreatePlaylistDialog
import com.sdmusic.app.ui.components.DownloadQueueSection
import com.sdmusic.app.ui.components.DownloadedPlaylistCard
import com.sdmusic.app.ui.components.ImmersivePlaylistHeroHeader
import com.sdmusic.app.ui.components.ImmersivePlaylistTrackRow
import com.sdmusic.app.ui.components.PlaylistDownloadBadge
import com.sdmusic.app.ui.components.PlaylistFloatingGlassTopBar
import com.sdmusic.app.ui.components.TrackDownloadBadge
import com.sdmusic.app.ui.components.activePlaylistHighlight
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.components.formatBytesCompact
import com.sdmusic.app.ui.components.rememberPlaylistDominantColor
import com.sdmusic.app.ui.components.resolvePlaylistCollageUrls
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
import com.sdmusic.app.ui.theme.rememberGlassTextShadow
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import java.util.Locale

private val LIBRARY_SKY_PILL = Color(0xFF8FD3FE)
private val LIBRARY_SKY_TEXT = Color(0xFF0A1622)

enum class LibraryFilter(val label: String) {
    PLAYLISTS("Playlists"),
    LIKED("Liked"),
    DOWNLOADS("Downloads"),
    HISTORY("History")
}

@Immutable
data class LibraryFocusTarget(
    val filter: LibraryFilter = LibraryFilter.PLAYLISTS,
    val userPlaylistId: String? = null,
    val downloadedPlaylistId: String? = null,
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
    onDownloadPlaylist: ((List<QueueTrack>) -> Unit)? = null,
    downloadTasks: Map<String, DownloadTask> = emptyMap(),
    onDownloadPlaylistMeta: ((playlistId: String, title: String, tracks: List<QueueTrack>, author: String?, thumbnail: String) -> Unit)? = null,
    onPauseDownload: (String) -> Unit = {},
    onResumeDownload: (String) -> Unit = {},
    onCancelDownload: (String) -> Unit = {},
    onPausePlaylistDownload: (String) -> Unit = {},
    onResumePlaylistDownload: (String) -> Unit = {},
    onCancelPlaylistDownload: (String) -> Unit = {},
    onPauseAllDownloads: () -> Unit = {},
    onResumeAllDownloads: () -> Unit = {},
    onCancelAllDownloads: () -> Unit = {},
    onDeleteDownloadedPlaylist: (String) -> Unit = {},
    onUndoDislike: (QueueTrack) -> Unit,
    onClearHistory: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenSettings: () -> Unit,
    openDownloadsToken: Int = 0,
    libraryFocusTarget: LibraryFocusTarget = LibraryFocusTarget()
) {
    val isDark = isSdDarkTheme()
    val hapticFeedback = LocalHapticFeedback.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBlurState = rememberBackdropBlurState()
    val bgColor = MaterialTheme.colorScheme.background

    var selectedFilterName by rememberSaveable { mutableStateOf(libraryFocusTarget.filter.name) }
    val selectedFilter = LibraryFilter.entries.firstOrNull { it.name == selectedFilterName } ?: LibraryFilter.PLAYLISTS
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var openDownloadedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openDownloadsToken) {
        if (openDownloadsToken > 0) {
            selectedFilterName = LibraryFilter.DOWNLOADS.name
            openPlaylistId = null
            openDownloadedPlaylistId = null
            if (youTubeState.selectedPlaylist != null) {
                onCloseYouTubePlaylist()
            }
        }
    }
    var lastHandledFocusToken by remember { mutableIntStateOf(0) }
    var pendingCollectionScrollToken by remember { mutableIntStateOf(0) }
    var lastHandledCollectionScrollToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(libraryFocusTarget.token) {
        if (libraryFocusTarget.token > 0 && libraryFocusTarget.token != lastHandledFocusToken) {
            lastHandledFocusToken = libraryFocusTarget.token
            selectedFilterName = libraryFocusTarget.filter.name
            openPlaylistId = libraryFocusTarget.userPlaylistId
            openDownloadedPlaylistId = libraryFocusTarget.downloadedPlaylistId
            if (!libraryFocusTarget.keepYouTubePlaylistOpen && youTubeState.selectedPlaylist != null) {
                onCloseYouTubePlaylist()
            }
            if (libraryFocusTarget.userPlaylistId == null &&
                libraryFocusTarget.downloadedPlaylistId == null &&
                !libraryFocusTarget.keepYouTubePlaylistOpen
            ) {
                pendingCollectionScrollToken = libraryFocusTarget.token
            }
        }
    }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var playlistPendingDelete by remember { mutableStateOf<UserPlaylist?>(null) }
    var downloadPendingDelete by remember { mutableStateOf<QueueTrack?>(null) }
    var downloadedPlaylistPendingDelete by remember { mutableStateOf<DownloadedPlaylist?>(null) }
    var cancelPlaylistDownloadPending by remember { mutableStateOf<Pair<String, String>?>(null) }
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
        if (hiddenIds.isEmpty()) libraryState.playlists
        else libraryState.playlists.map { pl ->
            pl.copy(tracks = pl.tracks.filter { it.videoId !in hiddenIds })
        }
    }
    val visibleLikedTracks = remember(libraryState.likedTracks, hiddenIds) {
        if (hiddenIds.isEmpty()) libraryState.likedTracks
        else libraryState.likedTracks.filter { it.videoId !in hiddenIds }
    }
    val visibleHistory = remember(libraryState.history, hiddenIds) {
        val filtered = if (hiddenIds.isEmpty()) libraryState.history
        else libraryState.history.filter { it.track.videoId !in hiddenIds }
        filtered.take(UserLibraryRepository.MAX_HISTORY_ENTRIES)
    }

    val openedPlaylist = remember(openPlaylistId, visiblePlaylists) {
        visiblePlaylists.firstOrNull { it.id == openPlaylistId }
    }
    val openedDownloadedPlaylist = remember(openDownloadedPlaylistId, libraryState.downloadedPlaylists) {
        libraryState.downloadedPlaylists.firstOrNull { it.id == openDownloadedPlaylistId }
    }
    val offlineById = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.associateBy { it.track.videoId }
    }

    BackHandler(
        enabled = openedPlaylist != null ||
            openedDownloadedPlaylist != null ||
            youTubeState.selectedPlaylist != null ||
            isDownloadSelectionMode
    ) {
        when {
            youTubeState.selectedPlaylist != null -> onCloseYouTubePlaylist()
            openedDownloadedPlaylist != null -> openDownloadedPlaylistId = null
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

        if (youTubeState.selectedPlaylist != null) {
            YouTubePlaylistDetailView(
                playlist = youTubeState.selectedPlaylist,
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
                        ActiveSourceKeys.youtubePlaylist(youTubeState.selectedPlaylist.id),
                        youTubeState.selectedPlaylist.title
                    )
                },
                onOpenTrackMenu = onOpenTrackMenu,
                onDownloadAll = onDownloadPlaylist,
                onDownloadPlaylistMeta = onDownloadPlaylistMeta,
                onPausePlaylistDownload = onPausePlaylistDownload,
                onResumePlaylistDownload = onResumePlaylistDownload,
                onRequestCancelPlaylistDownload = { id, title -> cancelPlaylistDownloadPending = id to title }
            )
        } else if (openedDownloadedPlaylist != null) {
            OfflineDownloadedPlaylistDetailView(
                playlist = openedDownloadedPlaylist,
                offlineById = offlineById,
                downloadTasks = downloadTasks,
                activeVideoId = activeVideoId,
                isPlaying = isPlaying,
                bottomClearance = bottomClearance,
                scrollToTrackToken = if (libraryFocusTarget.downloadedPlaylistId == openedDownloadedPlaylist.id) libraryFocusTarget.token else 0,
                onBack = { openDownloadedPlaylistId = null },
                onPlayTracks = { tr, idx ->
                    onPlayCollectionTracks(
                        tr,
                        idx,
                        ActiveSourceKeys.DOWNLOADS,
                        openedDownloadedPlaylist.title
                    )
                },
                onOpenTrackMenu = onOpenTrackMenu,
                onPausePlaylistDownload = { onPausePlaylistDownload(openedDownloadedPlaylist.id) },
                onResumePlaylistDownload = { onResumePlaylistDownload(openedDownloadedPlaylist.id) },
                onRequestCancelPlaylistDownload = {
                    cancelPlaylistDownloadPending = openedDownloadedPlaylist.id to openedDownloadedPlaylist.title
                },
                onRequestRemovePlaylist = {
                    downloadedPlaylistPendingDelete = openedDownloadedPlaylist
                }
            )
        } else if (openedPlaylist != null) {
            UserPlaylistDetailView(
                playlist = openedPlaylist,
                activeVideoId = activeVideoId,
                activeParentId = activeParentId,
                isPlaying = isPlaying,
                offlineIds = libraryState.offlineIds,
                downloadProgress = downloadProgress,
                downloadTasks = downloadTasks,
                bottomClearance = bottomClearance,
                scrollToTrackToken = if (libraryFocusTarget.userPlaylistId == openedPlaylist.id) libraryFocusTarget.token else 0,
                onBack = { openPlaylistId = null },
                onPlayTracks = { tr, idx ->
                    onPlayCollectionTracks(
                        tr,
                        idx,
                        ActiveSourceKeys.userPlaylist(openedPlaylist.id),
                        openedPlaylist.name
                    )
                },
                onRename = { renamingPlaylist = openedPlaylist },
                onDelete = {
                    playlistPendingDelete = openedPlaylist
                },
                onRemoveTrack = { vid ->
                    val targetTrack = openedPlaylist.tracks.firstOrNull { it.videoId == vid }
                    if (targetTrack != null) {
                        trackPendingRemoveFromPlaylist = Triple(openedPlaylist.id, openedPlaylist.name, targetTrack)
                    }
                },
                onOpenTrackMenu = onOpenTrackMenu,
                onDownloadAll = onDownloadPlaylist,
                onDownloadPlaylistMeta = onDownloadPlaylistMeta,
                onPausePlaylistDownload = onPausePlaylistDownload,
                onResumePlaylistDownload = onResumePlaylistDownload,
                onRequestCancelPlaylistDownload = { id, title -> cancelPlaylistDownloadPending = id to title }
            )
        } else {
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
            val libraryListState = rememberLazyListState()
            val headerScrollFraction = rememberHeaderScrollFraction(libraryListState)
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
                                val dlPlCount = if (libraryState.downloadedPlaylists.isNotEmpty()) {
                                    1 + libraryState.downloadedPlaylists.size + 1
                                } else 0
                                1 + queueHeaderCount + dlPlCount + (if (cols >= 2) idx / 2 else idx)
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
                        libraryListState.scrollToItem(listItemIndex)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .backdropBlurSource(headerBlurState, bgColor),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    state = libraryListState,
                    modifier = Modifier
                        .widthIn(max = responsive.contentMaxWidth)
                        .fillMaxSize()
                        .testTag("library_lazy_column"),
                    contentPadding = PaddingValues(
                        top = effectiveHeaderTopPad + 3.dp,
                        bottom = bottomClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)
                ) {
                // Custom Playlists Section
                if (selectedFilter == LibraryFilter.PLAYLISTS) {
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
                                    val plStatus = remember(pl.tracks, libraryState.offlineIds, downloadTasks) {
                                        computePlaylistDownloadStatus(
                                            trackIds = pl.tracks.map { it.videoId },
                                            offlineIds = libraryState.offlineIds,
                                            downloadTasks = downloadTasks
                                        )
                                    }
                                    LibraryPlaylistRow(
                                        playlist = pl,
                                        isActiveParent = activeParentId == ActiveSourceKeys.userPlaylist(pl.id),
                                        isPlaying = isPlaying,
                                        downloadStatus = plStatus,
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
                            val plStatus = remember(pl.tracks, libraryState.offlineIds, downloadTasks) {
                                computePlaylistDownloadStatus(
                                    trackIds = pl.tracks.map { it.videoId },
                                    offlineIds = libraryState.offlineIds,
                                    downloadTasks = downloadTasks
                                )
                            }
                            LibraryPlaylistRow(
                                playlist = pl,
                                isActiveParent = activeParentId == ActiveSourceKeys.userPlaylist(pl.id),
                                isPlaying = isPlaying,
                                downloadStatus = plStatus,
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
                if (selectedFilter == LibraryFilter.LIKED) {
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
                if (selectedFilter == LibraryFilter.DOWNLOADS) {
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
                                onPausePlaylist = onPausePlaylistDownload,
                                onResumePlaylist = onResumePlaylistDownload,
                                onRequestCancelPlaylist = { id, title ->
                                    cancelPlaylistDownloadPending = id to title
                                },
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

                    // Downloaded Playlists Section
                    if (libraryState.downloadedPlaylists.isNotEmpty()) {
                        item(key = "sec_downloaded_playlists_header") {
                            Text(
                                text = "Downloaded Playlists (${libraryState.downloadedPlaylists.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .padding(horizontal = hPad)
                                    .padding(top = 6.dp)
                                    .testTag("downloaded_playlists_header")
                            )
                        }
                        items(
                            items = libraryState.downloadedPlaylists,
                            key = { "dl_pl_${it.id}" }
                        ) { dlPlaylist ->
                            val plOfflineTracks = remember(dlPlaylist.trackIds, offlineById) {
                                dlPlaylist.trackIds.mapNotNull { offlineById[it]?.track }
                            }
                            DownloadedPlaylistCard(
                                playlist = dlPlaylist,
                                offlineById = offlineById,
                                downloadTasks = downloadTasks,
                                isActive = activeParentId == ActiveSourceKeys.DOWNLOADS &&
                                    activeVideoId in dlPlaylist.trackIds,
                                hPad = hPad,
                                onOpen = { openDownloadedPlaylistId = dlPlaylist.id },
                                onPlayOffline = {
                                    if (plOfflineTracks.isNotEmpty()) {
                                        onPlayCollectionTracks(
                                            plOfflineTracks,
                                            0,
                                            ActiveSourceKeys.DOWNLOADS,
                                            dlPlaylist.title
                                        )
                                    }
                                },
                                onRemove = { downloadedPlaylistPendingDelete = dlPlaylist }
                            )
                        }
                        if (libraryState.offlineTracks.isNotEmpty()) {
                            item(key = "sec_individual_downloads_header") {
                                Text(
                                    text = "Individual Tracks (${libraryState.offlineTracks.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .padding(horizontal = hPad)
                                        .padding(top = 8.dp)
                                        .testTag("individual_downloads_header")
                                )
                            }
                        }
                    }

                    if (libraryState.offlineTracks.isEmpty() && !hasActiveQueue && libraryState.downloadedPlaylists.isEmpty()) {
                        item(key = "sec_downloads_empty") {
                            EmptyLibraryHint(
                                text = "Use the 3-dot menu -> Download on any song or playlist to save it for offline playback.",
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
                                        val mb = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
                                        val isSelected = item.track.videoId in selectedDownloadIdSet
                                        Box(modifier = Modifier.weight(1f)) {
                                            LibraryTrackRow(
                                                track = item.track,
                                                isActive = item.track.videoId == activeVideoId,
                                                isPlaying = isPlaying,
                                                badge = "Offline · $mb",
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
                            items(libraryState.offlineTracks, key = { "dl_${it.track.videoId}" }) { item ->
                                val idx = offlineQueue.indexOfFirst { it.videoId == item.track.videoId }.coerceAtLeast(0)
                                val mb = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
                                val isSelected = item.track.videoId in selectedDownloadIdSet
                                LibraryTrackRow(
                                    track = item.track,
                                    isActive = item.track.videoId == activeVideoId,
                                    isPlaying = isPlaying,
                                    badge = "Offline · $mb",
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
                if (selectedFilter == LibraryFilter.HISTORY) {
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
                                        Box(modifier = Modifier.weight(1f)) {
                                            LibraryTrackRow(
                                                track = entry.track,
                                                isActive = entry.track.videoId == activeVideoId,
                                                isPlaying = isPlaying,
                                                badge = if (entry.playCount > 1) "${entry.playCount} plays" else null,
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
                                LibraryTrackRow(
                                    track = entry.track,
                                    isActive = entry.track.videoId == activeVideoId,
                                    isPlaying = isPlaying,
                                    badge = if (entry.playCount > 1) "${entry.playCount} plays" else null,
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
                    GlossyGlassSurface(
                        modifier = Modifier.height(if (responsive.isLandscapeCompactPhone) 40.dp else 44.dp),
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
                                    .clickable(role = Role.Button) { showCreateDialog = true },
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

                val filterChipsRow: @Composable (Modifier, PaddingValues) -> Unit = { rowModifier, contentPad ->
                    LazyRow(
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
                                    .clickable(role = Role.Tab) { selectedFilterName = filter.name }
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
        AlertDialog(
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
                TextButton(onClick = { playlistPendingDelete = null }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    downloadPendingDelete?.let { target ->
        AlertDialog(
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
                TextButton(onClick = { downloadPendingDelete = null }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    if (showBatchDeleteDownloadsConfirm) {
        val selectedTracks = libraryState.offlineTracks
            .filter { it.track.videoId in selectedDownloadIdSet }
            .map { it.track }
        AlertDialog(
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
                TextButton(onClick = { showBatchDeleteDownloadsConfirm = false }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    if (showClearHistoryConfirm) {
        AlertDialog(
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
                TextButton(onClick = { showClearHistoryConfirm = false }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    trackPendingRemoveFromPlaylist?.let { (playlistId, playlistName, targetTrack) ->
        AlertDialog(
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
                TextButton(
                    onClick = { trackPendingRemoveFromPlaylist = null },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_remove_from_playlist_button")
                ) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    downloadedPlaylistPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { downloadedPlaylistPendingDelete = null },
            modifier = Modifier.testTag("confirm_delete_downloaded_playlist_dialog"),
            title = { Text("Remove downloaded playlist?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Offline files for \"${target.title}\" will be removed from storage. Tracks also saved in other downloaded playlists will be kept.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (openDownloadedPlaylistId == target.id) {
                            openDownloadedPlaylistId = null
                        }
                        onDeleteDownloadedPlaylist(target.id)
                        downloadedPlaylistPendingDelete = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_downloaded_playlist_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_remove_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { downloadedPlaylistPendingDelete = null }) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    cancelPlaylistDownloadPending?.let { (plId, plTitle) ->
        AlertDialog(
            onDismissRequest = { cancelPlaylistDownloadPending = null },
            modifier = Modifier.testTag("confirm_cancel_playlist_dl_dialog"),
            title = { Text("Cancel playlist download?", fontWeight = FontWeight.Bold) },
            text = { Text("Pending downloads for \"$plTitle\" will be stopped and removed from the queue.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCancelPlaylistDownload(plId)
                        cancelPlaylistDownloadPending = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_cancel_playlist_dl_button")
                ) {
                    Text("Cancel Downloads", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { cancelPlaylistDownloadPending = null }) {
                    Text("Keep")
                }
            }
        )
    }

    if (showConfirmCancelAllDownloads) {
        AlertDialog(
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
                TextButton(onClick = { showConfirmCancelAllDownloads = false }) {
                    Text("Keep")
                }
            }
        )
    }
}

@Composable
private fun OfflineDownloadedPlaylistDetailView(
    playlist: DownloadedPlaylist,
    offlineById: Map<String, OfflineTrack>,
    downloadTasks: Map<String, DownloadTask>,
    activeVideoId: String?,
    isPlaying: Boolean,
    bottomClearance: androidx.compose.ui.unit.Dp,
    scrollToTrackToken: Int = 0,
    onBack: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onPausePlaylistDownload: () -> Unit,
    onResumePlaylistDownload: () -> Unit,
    onRequestCancelPlaylistDownload: () -> Unit,
    onRequestRemovePlaylist: () -> Unit
) {
    val detailBlurState = rememberBackdropBlurState()
    val isDark = isSdDarkTheme()
    val baseBg = MaterialTheme.colorScheme.background
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val iconTint = if (isDark) Color.White else Color(0xFF0F172A)

    val offlineEntries = remember(playlist.trackIds, offlineById) {
        playlist.trackIds.mapNotNull { offlineById[it] }
    }
    val offlineTracks = remember(offlineEntries) { offlineEntries.map { it.track } }
    val totalBytes = remember(offlineEntries) { offlineEntries.sumOf { it.sizeBytes } }
    val collageUrls = remember(offlineTracks, playlist.thumbnail) {
        resolvePlaylistCollageUrls(
            trackThumbnails = offlineTracks.map { it.thumbnail },
            fallbackThumbnail = playlist.thumbnail
        )
    }
    val screenBg = rememberPlaylistDominantColor(artworkUrls = collageUrls, fallbackColor = baseBg)
    val plStatus = remember(playlist.trackIds, offlineById, downloadTasks) {
        computePlaylistDownloadStatus(playlist.trackIds, offlineById.keys, downloadTasks)
    }

    var isSearchOpen by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var searchQuery by rememberSaveable(playlist.id) { mutableStateOf("") }
    val filteredTracks = remember(offlineTracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) offlineTracks
        else offlineTracks.filter {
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
        val trackCountText = "${offlineTracks.size}/${playlist.trackIds.size} offline"
        val listState = rememberLazyListState()
        val headerScrollFraction = rememberHeaderScrollFraction(listState)
        val density = LocalDensity.current
        var lastHandledScrollToken by remember { mutableIntStateOf(0) }
        LaunchedEffect(scrollToTrackToken, activeVideoId, offlineTracks.size) {
            if (scrollToTrackToken > 0 &&
                scrollToTrackToken != lastHandledScrollToken &&
                activeVideoId != null
            ) {
                val targetIdx = offlineTracks.indexOfFirst { it.videoId == activeVideoId }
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
            item(key = "dl_pl_hero") {
                ImmersivePlaylistHeroHeader(
                    title = playlist.title,
                    author = playlist.author ?: "Offline Downloads",
                    metaLine = if (totalBytes > 0L) "Offline Playlist • ${formatBytesCompact(totalBytes)}" else "Offline Playlist",
                    collageUrls = collageUrls,
                    surfaceColor = screenBg,
                    heroHeight = heroHeight,
                    titleStyle = MaterialTheme.typography.headlineSmall,
                    description = null,
                    trackCountLabel = if (searchQuery.isNotBlank()) "${filteredTracks.size} of $trackCountText" else trackCountText,
                    canPlay = offlineTracks.isNotEmpty(),
                    canShuffle = offlineTracks.size > 1,
                    allDownloaded = plStatus.state == PlaylistDownloadState.COMPLETED,
                    isDownloadingAny = plStatus.state == PlaylistDownloadState.DOWNLOADING || plStatus.state == PlaylistDownloadState.QUEUED,
                    playlistDownloadStatus = plStatus,
                    onPlay = { onPlayTracks(offlineTracks, 0) },
                    onShuffle = { onPlayTracks(offlineTracks.shuffled(), 0) },
                    onPauseDownloadAll = onPausePlaylistDownload,
                    onResumeDownloadAll = onResumePlaylistDownload
                )
            }
            if (offlineTracks.isEmpty()) {
                item(key = "dl_pl_empty") {
                    EmptyLibraryHint(
                        text = "Tracks are still downloading or unavailable offline.",
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            } else if (filteredTracks.isEmpty()) {
                item(key = "dl_pl_search_empty") {
                    EmptyLibraryHint(
                        text = "No matching offline tracks in this playlist.",
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            } else {
                itemsIndexed(filteredTracks, key = { idx, tr -> "dl_plt_${tr.videoId}_$idx" }) { idx, track ->
                    val isCurrent = track.videoId == activeVideoId
                    ImmersivePlaylistTrackRow(
                        title = track.title,
                        artistSubtitle = track.artist,
                        artworkUrl = track.thumbnail,
                        isCurrent = isCurrent,
                        isDownloaded = true,
                        downloadTask = downloadTasks[track.videoId],
                        onClick = { onPlayTracks(filteredTracks, idx) },
                        rowTestTag = if (isCurrent) "active_track_row_${track.videoId}" else "offline_pl_track_${track.videoId}",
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
            moreActionSlot = {
                var menuExpanded by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Offline playlist options",
                            tint = iconTint,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        if (plStatus.state == PlaylistDownloadState.DOWNLOADING ||
                            plStatus.state == PlaylistDownloadState.QUEUED ||
                            plStatus.state == PlaylistDownloadState.PAUSED
                        ) {
                            DropdownMenuItem(
                                text = { Text("Cancel Pending Downloads") },
                                leadingIcon = { Icon(Icons.Rounded.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuExpanded = false
                                    onRequestCancelPlaylistDownload()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Remove from Storage", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                menuExpanded = false
                                onRequestRemovePlaylist()
                            }
                        )
                    }
                }
            },
            modifier = Modifier.align(Alignment.TopCenter)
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
    downloadProgress: Map<String, Float> = emptyMap(),
    downloadTasks: Map<String, DownloadTask> = emptyMap(),
    bottomClearance: androidx.compose.ui.unit.Dp,
    scrollToTrackToken: Int = 0,
    onBack: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onRemoveTrack: (String) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onDownloadAll: ((List<QueueTrack>) -> Unit)? = null,
    onDownloadPlaylistMeta: ((playlistId: String, title: String, tracks: List<QueueTrack>, author: String?, thumbnail: String) -> Unit)? = null,
    onPausePlaylistDownload: (String) -> Unit = {},
    onResumePlaylistDownload: (String) -> Unit = {},
    onRequestCancelPlaylistDownload: (String, String) -> Unit = { _, _ -> }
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

    val filteredTracks = remember(playlist.tracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) playlist.tracks
        else playlist.tracks.filter {
            it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true)
        }
    }
    val plStatus = remember(playlist.tracks, offlineIds, downloadTasks) {
        computePlaylistDownloadStatus(
            trackIds = playlist.tracks.map { it.videoId },
            offlineIds = offlineIds,
            downloadTasks = downloadTasks
        )
    }
    val allDownloaded = plStatus.state == PlaylistDownloadState.COMPLETED
    val isDownloadingAny = remember(playlist.tracks, downloadProgress, plStatus) {
        plStatus.state == PlaylistDownloadState.DOWNLOADING ||
            plStatus.state == PlaylistDownloadState.QUEUED ||
            playlist.tracks.any { it.videoId in downloadProgress }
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
                    allDownloaded = allDownloaded,
                    isDownloadingAny = isDownloadingAny,
                    playlistDownloadStatus = plStatus,
                    onPlay = { onPlayTracks(playlist.tracks, 0) },
                    onShuffle = { onPlayTracks(playlist.tracks.shuffled(), 0) },
                    onDownloadAll = when {
                        onDownloadPlaylistMeta != null -> {
                            {
                                onDownloadPlaylistMeta(
                                    playlist.id,
                                    playlist.name,
                                    playlist.tracks,
                                    "Your Library",
                                    playlist.tracks.firstOrNull()?.thumbnail.orEmpty()
                                )
                            }
                        }
                        onDownloadAll != null -> { { onDownloadAll(playlist.tracks) } }
                        else -> null
                    },
                    onPauseDownloadAll = { onPausePlaylistDownload(playlist.id) },
                    onResumeDownloadAll = { onResumePlaylistDownload(playlist.id) }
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
                        if ((onDownloadPlaylistMeta != null || onDownloadAll != null) && playlist.tracks.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(if (allDownloaded) "All Downloaded" else "Download All") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                        contentDescription = null
                                    )
                                },
                                enabled = !allDownloaded && !isDownloadingAny,
                                onClick = {
                                    menuExpanded = false
                                    if (onDownloadPlaylistMeta != null) {
                                        onDownloadPlaylistMeta(
                                            playlist.id,
                                            playlist.name,
                                            playlist.tracks,
                                            "Your Library",
                                            playlist.tracks.firstOrNull()?.thumbnail.orEmpty()
                                        )
                                    } else {
                                        onDownloadAll?.invoke(playlist.tracks)
                                    }
                                }
                            )
                        }
                        if (plStatus.state == PlaylistDownloadState.DOWNLOADING ||
                            plStatus.state == PlaylistDownloadState.QUEUED ||
                            plStatus.state == PlaylistDownloadState.PAUSED
                        ) {
                            DropdownMenuItem(
                                text = { Text("Cancel Playlist Download") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRequestCancelPlaylistDownload(playlist.id, playlist.name)
                                }
                            )
                        }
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
    }
}

@Composable
private fun LibraryPlaylistRow(
    playlist: UserPlaylist,
    isActiveParent: Boolean = false,
    isPlaying: Boolean = false,
    downloadStatus: PlaylistDownloadStatus = PlaylistDownloadStatus(),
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${playlist.tracks.size} songs",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isActiveParent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
                PlaylistDownloadBadge(status = downloadStatus)
            }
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
    onDownloadAll: ((List<QueueTrack>) -> Unit)? = null,
    onDownloadPlaylistMeta: ((playlistId: String, title: String, tracks: List<QueueTrack>, author: String?, thumbnail: String) -> Unit)? = null,
    onPausePlaylistDownload: (String) -> Unit = {},
    onResumePlaylistDownload: (String) -> Unit = {},
    onRequestCancelPlaylistDownload: (String, String) -> Unit = { _, _ -> }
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

    val filteredTracks = remember(tracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) tracks
        else tracks.filter {
            it.title.contains(q, ignoreCase = true) || it.artist.contains(q, ignoreCase = true)
        }
    }
    val plStatus = remember(tracks, offlineIds, downloadTasks) {
        computePlaylistDownloadStatus(
            trackIds = tracks.map { it.videoId },
            offlineIds = offlineIds,
            downloadTasks = downloadTasks
        )
    }
    val allDownloaded = plStatus.state == PlaylistDownloadState.COMPLETED
    val isDownloadingAny = remember(tracks, downloadProgress, plStatus) {
        plStatus.state == PlaylistDownloadState.DOWNLOADING ||
            plStatus.state == PlaylistDownloadState.QUEUED ||
            tracks.any { it.videoId in downloadProgress }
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
                    allDownloaded = allDownloaded,
                    isDownloadingAny = isDownloadingAny,
                    playlistDownloadStatus = plStatus,
                    onPlay = { onPlayTracks(tracks, 0) },
                    onShuffle = { onPlayTracks(tracks.shuffled(), 0) },
                    onDownloadAll = when {
                        onDownloadPlaylistMeta != null -> {
                            {
                                onDownloadPlaylistMeta(
                                    playlist.id,
                                    playlist.title,
                                    tracks,
                                    "YouTube",
                                    playlist.thumbnail
                                )
                            }
                        }
                        onDownloadAll != null -> { { onDownloadAll(tracks) } }
                        else -> null
                    },
                    onPauseDownloadAll = { onPausePlaylistDownload(playlist.id) },
                    onResumeDownloadAll = { onResumePlaylistDownload(playlist.id) }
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
                            if (onDownloadPlaylistMeta != null || onDownloadAll != null) {
                                DropdownMenuItem(
                                    text = { Text(if (allDownloaded) "All Downloaded" else "Download All") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                            contentDescription = null
                                        )
                                    },
                                    enabled = !allDownloaded && !isDownloadingAny,
                                    onClick = {
                                        menuExpanded = false
                                        if (onDownloadPlaylistMeta != null) {
                                            onDownloadPlaylistMeta(
                                                playlist.id,
                                                playlist.title,
                                                tracks,
                                                "YouTube",
                                                playlist.thumbnail
                                            )
                                        } else {
                                            onDownloadAll?.invoke(tracks)
                                        }
                                    }
                                )
                            }
                            if (plStatus.state == PlaylistDownloadState.DOWNLOADING ||
                                plStatus.state == PlaylistDownloadState.QUEUED ||
                                plStatus.state == PlaylistDownloadState.PAUSED
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Cancel Playlist Download") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onRequestCancelPlaylistDownload(playlist.id, playlist.title)
                                    }
                                )
                            }
                        }
                    }
                }
            } else null,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

