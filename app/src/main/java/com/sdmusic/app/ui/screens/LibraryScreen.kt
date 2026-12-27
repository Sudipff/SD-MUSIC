package com.sdmusic.app.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.cache.StorageCacheManager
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
    ALL("All"),
    PLAYLISTS("Playlists"),
    LIKED("Liked"),
    DOWNLOADS("Downloads"),
    HISTORY("History"),
    DISLIKED("Disliked"),
    YOUTUBE("YouTube")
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
    onUndoDislike: (QueueTrack) -> Unit,
    onClearHistory: () -> Unit,
    onSyncNow: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val isDark = isSdDarkTheme()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBlurState = rememberBackdropBlurState()
    val bgColor = MaterialTheme.colorScheme.background

    var selectedFilterName by rememberSaveable { mutableStateOf(LibraryFilter.ALL.name) }
    val selectedFilter = LibraryFilter.entries.firstOrNull { it.name == selectedFilterName } ?: LibraryFilter.ALL
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }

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
    val cloudUsageBytes = remember(
        authState.isSignedIn,
        authState.user?.id,
        libraryState.likedTracks,
        libraryState.dislikedTracks,
        libraryState.playlists,
        libraryState.history,
        libraryState.deletedLyricsVideoIds,
        libraryState.unplayableVideoIds
    ) {
        if (authState.isSignedIn) {
            UserLibraryRepository.estimateUserCloudUsageBytes(authState.user?.id, libraryState)
        } else {
            0L
        }
    }

    BackHandler(enabled = openedPlaylist != null || youTubeState.selectedPlaylist != null) {
        if (youTubeState.selectedPlaylist != null) {
            onCloseYouTubePlaylist()
        } else {
            openPlaylistId = null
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
            if (hasActiveTrack) 92.dp else 20.dp
        } else if (hasActiveTrack) {
            if (responsive.isLandscapeCompactPhone) 94.dp else 162.dp
        } else {
            94.dp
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
                    openPlaylistId = null
                    onDeletePlaylist(openedPlaylist.id)
                },
                onRemoveTrack = { vid -> onRemoveFromPlaylist(openedPlaylist.id, vid) },
                onOpenTrackMenu = onOpenTrackMenu
            )
        } else {
            val density = LocalDensity.current
            val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            var headerHeightPx by remember { mutableIntStateOf(0) }
            val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
            val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 60.dp)
            val hPad = responsive.screenPadding
            val sectionGap = if (responsive.isNarrow) 12.dp else 16.dp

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
                        top = effectiveHeaderTopPad + 6.dp,
                        bottom = bottomClearance
                    ),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)
                ) {
                // Filter chips row
                item(key = "library_filters") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = hPad),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                                    .padding(horizontal = if (responsive.isNarrow) 13.dp else 16.dp, vertical = 8.dp)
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

                // Cloud Sync status card with per-user total cloud usage beside the Sync action
                item(key = "library_sync_card") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                            .clickable(onClick = onSyncNow)
                            .padding(horizontal = if (responsive.isNarrow) 12.dp else 16.dp, vertical = 12.dp)
                            .testTag("library_sync_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (authState.isSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
                            contentDescription = null,
                            tint = Color(0xFF8FD3FE),
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (authState.isSignedIn) "Cloud Library Sync" else "Local Library · Sign in to Sync",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = libraryState.syncStatusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = StorageCacheManager.formatSize(cloudUsageBytes),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.testTag("library_cloud_usage_value")
                            )
                            if (libraryState.isSyncing) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Text(
                                    text = if (authState.isSignedIn) "Sync" else "Sign in",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF8FD3FE),
                                    modifier = Modifier.testTag("library_sync_action_text")
                                )
                            }
                        }
                    }
                }

                // Custom Playlists Section
                if (selectedFilter == LibraryFilter.ALL || selectedFilter == LibraryFilter.PLAYLISTS) {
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
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(onClick = { showCreateDialog = true }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New")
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
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { pl ->
                                    LibraryPlaylistRow(
                                        playlist = pl,
                                        isActiveParent = activeParentId == ActiveSourceKeys.userPlaylist(pl.id),
                                        isPlaying = isPlaying,
                                        hPad = 4.dp,
                                        onOpen = { openPlaylistId = pl.id },
                                        onRename = { renamingPlaylist = pl },
                                        onDelete = { onDeletePlaylist(pl.id) },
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
                                onDelete = { onDeletePlaylist(pl.id) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Liked Songs Section
                if (selectedFilter == LibraryFilter.ALL || selectedFilter == LibraryFilter.LIKED) {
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
                                fontWeight = FontWeight.Bold
                            )
                            if (visibleLikedTracks.isNotEmpty()) {
                                TextButton(onClick = { onPlayCollectionTracks(visibleLikedTracks, 0, ActiveSourceKeys.LIKED, "Liked Songs") }) {
                                    Text("Play all")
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
                        val visibleLikedSlice = if (selectedFilter == LibraryFilter.ALL) {
                            visibleLikedTracks.take(6)
                        } else visibleLikedTracks
                        if (responsive.trackColumns >= 2) {
                            val pairedLiked = visibleLikedSlice.chunked(2)
                            itemsIndexed(pairedLiked, key = { idx, pair -> "liked_pair_${pair.first().videoId}_$idx" }) { _, pair ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                if (selectedFilter == LibraryFilter.ALL || selectedFilter == LibraryFilter.DOWNLOADS) {
                    item(key = "sec_downloads_header") {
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
                                fontWeight = FontWeight.Bold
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
                                    Text("Play offline")
                                }
                            }
                        }
                    }
                    if (downloadProgress.isNotEmpty()) {
                        item(key = "sec_active_downloads") {
                            Column(
                                modifier = Modifier.padding(horizontal = hPad),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                downloadProgress.forEach { (vid, pct) ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surface)
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    pair.forEach { item ->
                                        val idx = offlineQueue.indexOfFirst { it.videoId == item.track.videoId }.coerceAtLeast(0)
                                        val mb = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024.0 * 1024.0))
                                        Box(modifier = Modifier.weight(1f)) {
                                            LibraryTrackRow(
                                                track = item.track,
                                                isActive = item.track.videoId == activeVideoId,
                                                isPlaying = isPlaying,
                                                badge = "Offline · $mb",
                                                hPad = 4.dp,
                                                onClick = { onPlayCollectionTracks(offlineQueue, idx, ActiveSourceKeys.DOWNLOADS, "Offline Downloads") },
                                                onMenu = { onOpenTrackMenu(item.track) },
                                                trailingAction = {
                                                    IconButton(onClick = { onDeleteDownload(item.track) }) {
                                                        Icon(
                                                            Icons.Rounded.DeleteOutline,
                                                            contentDescription = "Remove download",
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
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
                                LibraryTrackRow(
                                    track = item.track,
                                    isActive = item.track.videoId == activeVideoId,
                                    isPlaying = isPlaying,
                                    badge = "Offline · $mb",
                                    hPad = hPad,
                                    onClick = { onPlayCollectionTracks(offlineQueue, idx, ActiveSourceKeys.DOWNLOADS, "Offline Downloads") },
                                    onMenu = { onOpenTrackMenu(item.track) },
                                    trailingAction = {
                                        IconButton(onClick = { onDeleteDownload(item.track) }) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = "Remove download",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // Listening History Section
                if (selectedFilter == LibraryFilter.ALL || selectedFilter == LibraryFilter.HISTORY) {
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
                                fontWeight = FontWeight.Bold
                            )
                            if (visibleHistory.isNotEmpty()) {
                                TextButton(onClick = onClearHistory) { Text("Clear") }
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
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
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

                // Disliked Songs Section
                if (selectedFilter == LibraryFilter.DISLIKED) {
                    item(key = "sec_disliked_header") {
                        Text(
                            text = "Disliked Songs (${libraryState.dislikedTracks.size})",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = hPad)
                        )
                    }
                    if (libraryState.dislikedTracks.isEmpty()) {
                        item(key = "sec_disliked_empty") {
                            EmptyLibraryHint(
                                text = "No disliked songs.",
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                        }
                    } else if (responsive.trackColumns >= 2) {
                        val pairedDis = libraryState.dislikedTracks.chunked(2)
                        itemsIndexed(pairedDis, key = { idx, pair -> "dis_pair_${pair.first().videoId}_$idx" }) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { track ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        LibraryTrackRow(
                                            track = track,
                                            isActive = false,
                                            badge = "Hidden from mixes",
                                            hPad = 4.dp,
                                            onClick = { onUndoDislike(track) },
                                            onMenu = { onOpenTrackMenu(track) },
                                            trailingAction = {
                                                TextButton(onClick = { onUndoDislike(track) }) { Text("Undo") }
                                            }
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    } else {
                        itemsIndexed(libraryState.dislikedTracks, key = { idx, tr -> "dis_${tr.videoId}_$idx" }) { _, track ->
                            LibraryTrackRow(
                                track = track,
                                isActive = false,
                                badge = "Hidden from mixes",
                                hPad = hPad,
                                onClick = { onUndoDislike(track) },
                                onMenu = { onOpenTrackMenu(track) },
                                trailingAction = {
                                    TextButton(onClick = { onUndoDislike(track) }) { Text("Undo") }
                                }
                            )
                        }
                    }
                }

                // YouTube / YouTube Music OAuth Library Section
                if (selectedFilter == LibraryFilter.YOUTUBE) {
                    if (!youTubeState.isConnected) {
                        item(key = "yt_connect_card") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "YouTube Music Library",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Connect with Google (youtube.readonly) to load your YouTube Music playlists and liked songs here and play them in this app.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!youTubeState.errorMessage.isNullOrBlank()) {
                                    Text(
                                        text = youTubeState.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                Button(
                                    onClick = onConnectYouTube,
                                    enabled = !youTubeState.isLoading,
                                    modifier = Modifier.testTag("youtube_connect_button")
                                ) {
                                    if (youTubeState.isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text("Connect YouTube")
                                }
                            }
                        }
                    } else {
                        item(key = "yt_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "YouTube Library",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = onRefreshYouTube,
                                        modifier = Modifier.testTag("youtube_refresh_button")
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh YouTube library")
                                    }
                                    IconButton(
                                        onClick = onDisconnectYouTube,
                                        modifier = Modifier.testTag("youtube_disconnect_button")
                                    ) {
                                        Icon(Icons.Rounded.LinkOff, contentDescription = "Disconnect YouTube library")
                                    }
                                }
                            }
                        }
                        if (youTubeState.isLoading) {
                            item(key = "yt_loading") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                        if (!youTubeState.errorMessage.isNullOrBlank()) {
                            item(key = "yt_error") {
                                EmptyLibraryHint(
                                    text = youTubeState.errorMessage,
                                    modifier = Modifier.padding(horizontal = hPad)
                                )
                            }
                        }
                        item(key = "yt_playlists_title") {
                            Text(
                                text = "Playlists (${youTubeState.playlists.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                        }
                        if (youTubeState.playlists.isEmpty() && !youTubeState.isLoading) {
                            item(key = "yt_playlists_empty") {
                                EmptyLibraryHint(
                                    text = "No playlists found on this Google account.",
                                    modifier = Modifier.padding(horizontal = hPad)
                                )
                            }
                        } else {
                            items(youTubeState.playlists, key = { "yt_pl_${it.id}" }) { pl ->
                                val ytKey = ActiveSourceKeys.youtubePlaylist(pl.id)
                                val isYtActive = activeParentId == ytKey
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad)
                                        .activePlaylistHighlight(isYtActive, RoundedCornerShape(14.dp))
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isYtActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                            else MaterialTheme.colorScheme.surface
                                        )
                                        .clickable { onOpenYouTubePlaylist(pl) }
                                        .padding(10.dp)
                                        .testTag(if (isYtActive) "active_parent_card_$ytKey" else "youtube_playlist_${pl.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ArtworkImage(
                                        url = pl.thumbnail,
                                        contentDescription = pl.title,
                                        modifier = Modifier.size(52.dp),
                                        shape = ArtworkShape.ROUNDED,
                                        decodeSizePx = 180
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pl.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isYtActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${pl.itemCount} songs",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isYtActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = "Open playlist",
                                        tint = if (isYtActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        val visibleYtLiked = youTubeState.likedTracks.filter { it.videoId !in hiddenIds }
                        item(key = "yt_liked_title") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Liked Songs (${visibleYtLiked.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                if (visibleYtLiked.isNotEmpty()) {
                                    TextButton(onClick = { onPlayCollectionTracks(visibleYtLiked, 0, ActiveSourceKeys.YOUTUBE_LIKED, "YouTube Liked Songs") }) {
                                        Text("Play all")
                                    }
                                }
                            }
                        }
                        if (visibleYtLiked.isEmpty() && !youTubeState.isLoading) {
                            item(key = "yt_liked_empty") {
                                EmptyLibraryHint(
                                    text = "No liked songs returned from YouTube for this account.",
                                    modifier = Modifier.padding(horizontal = hPad)
                                )
                            }
                        } else {
                            itemsIndexed(visibleYtLiked, key = { idx, tr -> "yt_liked_${tr.videoId}_$idx" }) { idx, track ->
                                LibraryTrackRow(
                                    track = track,
                                    isActive = track.videoId == activeVideoId,
                                    isPlaying = isPlaying,
                                    badge = track.duration,
                                    hPad = hPad,
                                    onClick = { onPlayCollectionTracks(visibleYtLiked, idx, ActiveSourceKeys.YOUTUBE_LIKED, "YouTube Liked Songs") },
                                    onMenu = { onOpenTrackMenu(track) }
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
                            IconButton(onClick = { showCreateDialog = true }) {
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
}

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
            contentPadding = PaddingValues(top = effectiveHeaderTopPad + 8.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        item(key = "upl_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${playlist.tracks.size} songs",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (playlist.tracks.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = { onPlayTracks(playlist.tracks, 0) },
                            shape = CircleShape
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onPlayTracks(playlist.tracks.shuffled(), 0) },
                            shape = CircleShape
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle", fontWeight = FontWeight.Bold)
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
            .padding(horizontal = if (isActiveParent) (hPad - 4.dp).coerceAtLeast(0.dp) else 0.dp)
            .activePlaylistHighlight(isActiveParent, RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
            .padding(
                horizontal = if (isActiveParent) 8.dp else hPad,
                vertical = if (isActiveParent) 8.dp else 6.dp
            )
            .then(if (isActiveParent) Modifier.testTag("active_parent_card_$plKey") else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArtworkImage(
            url = playlist.tracks.firstOrNull()?.thumbnail,
            contentDescription = playlist.name,
            modifier = Modifier.size(54.dp),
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
            Icon(Icons.Rounded.Edit, contentDescription = "Rename", modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun LibraryTrackRow(
    track: QueueTrack,
    isActive: Boolean,
    isPlaying: Boolean = false,
    badge: String?,
    hPad: androidx.compose.ui.unit.Dp = 16.dp,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isActive) (hPad - 6.dp).coerceAtLeast(0.dp) else 0.dp)
            .activeTrackHighlight(isActive, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (isActive) 8.dp else hPad,
                vertical = if (isActive) 8.dp else 6.dp
            )
            .then(if (isActive) Modifier.testTag("active_track_row_${track.videoId}") else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArtworkImage(
            url = track.thumbnail,
            contentDescription = track.title,
            modifier = Modifier.size(50.dp),
            shape = ArtworkShape.ROUNDED,
            decodeSizePx = 180
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (!badge.isNullOrBlank()) "${track.artist} · $badge" else track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailingAction?.invoke()
        IconButton(onClick = onMenu) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Track options",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
            .padding(16.dp)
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
            contentPadding = PaddingValues(top = effectiveHeaderTopPad + 8.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isLoading) {
                item(key = "yt_pl_loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (!errorMessage.isNullOrBlank()) {
                item(key = "yt_pl_error") {
                    EmptyLibraryHint(text = errorMessage, modifier = Modifier.padding(horizontal = 16.dp))
                }
            } else if (tracks.isEmpty()) {
                item(key = "yt_pl_empty") {
                    EmptyLibraryHint(text = "This playlist has no playable songs.", modifier = Modifier.padding(horizontal = 16.dp))
                }
            } else {
                item(key = "yt_pl_play_all") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${tracks.size} songs",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Normal
                        )
                        Button(onClick = { onPlayTracks(tracks, 0) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play all")
                        }
                    }
                }
                itemsIndexed(tracks, key = { idx, tr -> "yt_pl_tr_${tr.videoId}_$idx" }) { idx, track ->
                    LibraryTrackRow(
                        track = track,
                        isActive = track.videoId == activeVideoId,
                        isPlaying = isPlaying,
                        badge = track.duration,
                        hPad = 16.dp,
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
                    .padding(horizontal = 8.dp, vertical = 8.dp),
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

