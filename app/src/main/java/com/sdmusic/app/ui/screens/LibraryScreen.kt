package com.sdmusic.app.ui.screens

import androidx.activity.compose.BackHandler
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
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.youtube.YouTubeLibraryUiState
import com.sdmusic.app.data.youtube.YouTubePlaylistSummary
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.CreatePlaylistDialog
import com.sdmusic.app.ui.components.activePlaylistHighlight
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import java.util.Locale

private enum class LibraryFilter(val label: String) {
    PLAYLISTS("Playlists"),
    LIKED("Liked"),
    DOWNLOADS("Downloads"),
    HISTORY("History")
}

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
    onUndoDislike: (QueueTrack) -> Unit,
    onClearHistory: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val isDark = isSdDarkTheme()
    val hapticFeedback = LocalHapticFeedback.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBlurState = rememberBackdropBlurState()
    val bgColor = MaterialTheme.colorScheme.background

    var selectedFilterName by rememberSaveable { mutableStateOf(LibraryFilter.PLAYLISTS.name) }
    val selectedFilter = LibraryFilter.entries.firstOrNull { it.name == selectedFilterName } ?: LibraryFilter.PLAYLISTS
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var playlistPendingDelete by remember { mutableStateOf<UserPlaylist?>(null) }
    var downloadPendingDelete by remember { mutableStateOf<QueueTrack?>(null) }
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

    BackHandler(enabled = openedPlaylist != null || youTubeState.selectedPlaylist != null || isDownloadSelectionMode) {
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

        if (youTubeState.selectedPlaylist != null) {
            YouTubePlaylistDetailView(
                playlist = youTubeState.selectedPlaylist,
                tracks = youTubeState.selectedPlaylistTracks.filter { it.videoId !in hiddenIds },
                isLoading = youTubeState.isLoadingTracks,
                errorMessage = youTubeState.errorMessage,
                activeVideoId = activeVideoId,
                activeParentId = activeParentId,
                isPlaying = isPlaying,
                bottomClearance = bottomClearance,
                onBack = onCloseYouTubePlaylist,
                onPlayTracks = { tr, idx ->
                    onPlayCollectionTracks(
                        tr,
                        idx,
                        ActiveSourceKeys.youtubePlaylist(youTubeState.selectedPlaylist.id),
                        youTubeState.selectedPlaylist.title
                    )
                },
                onOpenTrackMenu = onOpenTrackMenu
            )
        } else if (openedPlaylist != null) {
            UserPlaylistDetailView(
                playlist = openedPlaylist,
                activeVideoId = activeVideoId,
                activeParentId = activeParentId,
                isPlaying = isPlaying,
                bottomClearance = bottomClearance,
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
                onOpenTrackMenu = onOpenTrackMenu
            )
        } else {
            val density = LocalDensity.current
            val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            var headerHeightPx by remember { mutableIntStateOf(0) }
            val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
            val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 54.dp)
            val hPad = responsive.screenPadding
            val sectionGap = if (responsive.isNarrow) 9.dp else 11.dp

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
                        .fillMaxSize()
                        .testTag("library_lazy_column"),
                    contentPadding = PaddingValues(
                        top = effectiveHeaderTopPad + 3.dp,
                        bottom = bottomClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)
                ) {
                // Filter chips row
                item(key = "library_filters") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(LibraryFilter.entries, key = { it.name }) { filter ->
                            val selected = selectedFilter == filter
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) Color(0xFF8FD3FE)
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable { selectedFilterName = filter.name }
                                    .padding(horizontal = if (responsive.isNarrow) 12.dp else 14.dp, vertical = 7.dp)
                                    .testTag("library_filter_${filter.name.lowercase()}")
                            ) {
                                Text(
                                    text = filter.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color(0xFF0A1622) else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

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
                    if (downloadProgress.isNotEmpty()) {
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
                    if (libraryState.offlineTracks.isEmpty()) {
                        item(key = "sec_downloads_empty") {
                            EmptyLibraryHint(
                                text = "Use the 3-dot menu -> Download on any song to save it for offline playback.",
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                        }
                    } else {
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
                        text = "Library",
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
                        frostedAlpha = if (isDark) 0.18f else 0.34f,
                        specularStrength = 1.5f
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
                                Icon(
                                    Icons.Rounded.Add,
                                    contentDescription = "Create playlist",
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
                                Icon(
                                    Icons.Rounded.Settings,
                                    contentDescription = "Settings",
                                    modifier = Modifier.size(21.dp)
                                )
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserPlaylistDetailView(
    playlist: UserPlaylist,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    bottomClearance: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onRemoveTrack: (String) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit
) {
    val detailBlurState = rememberBackdropBlurState()
    val detailBg = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 56.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(detailBg)
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }

        LazyColumn(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .widthIn(max = responsive.detailMaxWidth)
                .fillMaxSize()
                .backdropBlurSource(detailBlurState, detailBg),
            contentPadding = PaddingValues(top = effectiveHeaderTopPad + 4.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
        item(key = "upl_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ArtworkImage(
                    url = playlist.tracks.firstOrNull()?.thumbnail,
                    contentDescription = playlist.name,
                    modifier = Modifier.size(if (responsive.isLandscape && responsive.isShortScreen) 116.dp else 164.dp),
                    shape = ArtworkShape.LARGE,
                    decodeSizePx = 440
                )
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${playlist.tracks.size} songs",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (playlist.tracks.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onPlayTracks(playlist.tracks, 0) },
                            shape = CircleShape,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { onPlayTracks(playlist.tracks.shuffled(), 0) },
                            shape = CircleShape,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        if (playlist.tracks.isEmpty()) {
            item(key = "upl_empty") {
                EmptyLibraryHint(
                    text = "This playlist is empty. Tap the 3-dot menu -> Add to a playlist on any song.",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                )
            }
        } else {
            itemsIndexed(playlist.tracks, key = { idx, tr -> "plt_${tr.videoId}_$idx" }) { idx, track ->
                LibraryTrackRow(
                    track = track,
                    isActive = track.videoId == activeVideoId,
                    isPlaying = isPlaying,
                    badge = null,
                    onClick = { onPlayTracks(playlist.tracks, idx) },
                    onMenu = { onOpenTrackMenu(track) },
                    trailingAction = {
                        IconButton(onClick = { onRemoveTrack(track.videoId) }) {
                            Icon(
                                Icons.Rounded.RemoveCircleOutline,
                                contentDescription = "Remove from playlist",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }
        }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = detailBlurState,
            fallbackBackgroundColor = detailBg,
            blurRadius = 15.dp,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = responsive.detailMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = responsive.screenPadding, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row {
                    IconButton(onClick = onRename, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename playlist")
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete playlist")
                    }
                }
            }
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
        Column(modifier = Modifier.weight(1f)) {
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
            Text(
                text = if (!badge.isNullOrBlank()) "${track.artist} · $badge" else track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = if (isActive && !selectionMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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
    bottomClearance: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit
) {
    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val effectiveHeaderTopPad = maxOf(with(density) { headerHeightPx.toDp() }, statusTopPad + 60.dp)
    val bgColor = MaterialTheme.colorScheme.background
    val blurState = rememberBackdropBlurState()

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(bgColor)) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        LazyColumn(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .widthIn(max = responsive.detailMaxWidth)
                .fillMaxSize()
                .backdropBlurSource(blurState, bgColor),
            contentPadding = PaddingValues(top = effectiveHeaderTopPad + 4.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (isLoading) {
                item(key = "yt_pl_loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (!errorMessage.isNullOrBlank()) {
                item(key = "yt_pl_error") {
                    EmptyLibraryHint(text = errorMessage, modifier = Modifier.padding(horizontal = 12.dp))
                }
            } else if (tracks.isEmpty()) {
                item(key = "yt_pl_empty") {
                    EmptyLibraryHint(text = "This playlist has no playable songs.", modifier = Modifier.padding(horizontal = 12.dp))
                }
            } else {
                item(key = "yt_pl_play_all") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${tracks.size} songs",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { onPlayTracks(tracks, 0) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play all", maxLines = 1, softWrap = false)
                        }
                    }
                }
                itemsIndexed(tracks, key = { idx, tr -> "yt_pl_tr_${tr.videoId}_$idx" }) { idx, track ->
                    LibraryTrackRow(
                        track = track,
                        isActive = track.videoId == activeVideoId,
                        isPlaying = isPlaying,
                        badge = track.duration,
                        hPad = 12.dp,
                        onClick = { onPlayTracks(tracks, idx) },
                        onMenu = { onOpenTrackMenu(track) }
                    )
                }
            }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = blurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 15.dp,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = responsive.detailMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
            }
        }
    }
}

