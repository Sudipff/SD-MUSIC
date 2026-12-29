package com.sdmusic.app.ui.screens

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
import com.sdmusic.app.core.error.ErrorCategory
import com.sdmusic.app.data.auth.AuthUser
import com.sdmusic.app.data.library.DeviceAudioScanner
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.library.toHomeSearchItem
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.data.update.AppUpdateUiState
import com.sdmusic.app.ui.components.ArtistMetadataCard
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ErrorBannerCard
import com.sdmusic.app.ui.components.activePlaylistHighlight
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.components.HomeUpdateNotificationBanner
import com.sdmusic.app.ui.components.ShimmerArtistsRail
import com.sdmusic.app.ui.components.ShimmerHomeInitialFeedSkeleton
import com.sdmusic.app.ui.components.ShimmerSquareShelf
import com.sdmusic.app.ui.components.ShimmerTrackRow
import com.sdmusic.app.ui.components.TrackMetadataCard
import com.sdmusic.app.ui.components.rememberSdShimmerBrush
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.BlurredAlbumBackdrop
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

private val HOME_SKY_PILL = Color(0xFF8FD3FE)
private val HOME_SKY_TEXT = Color(0xFF0A1622)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeDiscoverScreen(
    uiState: MusicBrowserUiState,
    libraryState: UserLibraryState,
    authUser: AuthUser?,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean,
    activeTrackMetadata: MusicTrackMetadataResponse?,
    activeTrackMetadataLoading: Boolean,
    prefs: MusicUserPreferences,
    onSelectMood: (String) -> Unit,
    onRefreshPrepend: () -> Unit,
    onRetryDiscovery: () -> Unit,
    onLoadMore: () -> Unit,
    onLoadMoreSpotlight: () -> Unit,
    onItemClick: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onPlayAllMixes: () -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onOpenTrackMenu: (QueueTrack) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenListenTogether: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetrySpotlightMetadata: () -> Unit,
    onUpdateHomeScroll: (Int, Int) -> Unit = { _, _ -> },
    updateState: AppUpdateUiState = AppUpdateUiState(),
    onInstallReadyUpdate: () -> Unit = {},
    onOpenUpdateProgress: () -> Unit = {},
    onDismissUpdateBanner: () -> Unit = {},
    onRefreshDeviceAudio: () -> Unit = {},
    onRequestDeviceAudioPermission: () -> Unit = {},
    onOfflineItemClick: (MusicSearchItem, List<MusicSearchItem>) -> Unit = onItemClick,
    resolveLocalArtworkUri: (String) -> String? = { null }
) {
    val isDark = isSdDarkTheme()
    val hasActiveTrack = activeVideoId != null
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val headerBackdropBlurState = rememberBackdropBlurState()
    val screenBackgroundColor = MaterialTheme.colorScheme.background
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = uiState.homeScrollIndex,
        initialFirstVisibleItemScrollOffset = uiState.homeScrollOffset
    )
    LaunchedEffect(listState) {
        snapshotFlow {
            if (listState.isScrollInProgress) {
                null
            } else {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (index, offset) ->
                onUpdateHomeScroll(index, offset)
            }
    }
    val pullRefreshState = rememberPullToRefreshState()

    var moodRailExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.selectedMood) {
        moodRailExpanded = false
    }

    val hiddenFailedIds = remember(uiState.failedVideoIds, libraryState.offlineIds) {
        uiState.failedVideoIds - libraryState.offlineIds
    }
    val excludedIds = remember(libraryState.dislikedIds, hiddenFailedIds) {
        libraryState.dislikedIds + hiddenFailedIds
    }
    val filteredSongMixes = remember(uiState.songMixes, excludedIds) {
        uiState.songMixes.filter { it.videoId == null || it.videoId !in excludedIds }
    }
    val filteredSections = remember(uiState.homeSections, excludedIds) {
        uiState.homeSections.map { shelf ->
            shelf.copy(items = shelf.items.filter { it.videoId == null || it.videoId !in excludedIds })
        }.filter { it.items.isNotEmpty() }
    }
    val spotlightTrackList = remember(uiState.spotlightTracks, filteredSections, filteredSongMixes, excludedIds) {
        if (uiState.spotlightTracks.isNotEmpty()) {
            uiState.spotlightTracks.filter { it.videoId == null || it.videoId !in excludedIds }
        } else {
            filteredSections.getOrNull(0)?.items?.take(8) ?: filteredSongMixes.drop(8).take(8)
        }
    }
    val offlineDownloadItems = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.map { offline ->
            val base = offline.toHomeSearchItem()
            val localArt = resolveLocalArtworkUri(offline.track.videoId)
            if (!localArt.isNullOrBlank()) base.copy(thumbnail = localArt) else base
        }
    }
    val offlineDeviceItems = remember(uiState.deviceAudioTracks, libraryState.offlineIds) {
        uiState.deviceAudioTracks
            .filter { it.track.videoId !in libraryState.offlineIds }
            .map { it.toHomeSearchItem() }
    }
    val combinedOfflineItems = remember(offlineDownloadItems, offlineDeviceItems) {
        offlineDownloadItems + offlineDeviceItems
    }

    val effectiveMetadata = activeTrackMetadata ?: uiState.spotlightMetadata
    val effectiveMetadataLoading = if (activeTrackMetadata != null) {
        activeTrackMetadataLoading
    } else {
        uiState.spotlightMetadataLoading
    }
    val spotlightContextLabel = if (activeTrackMetadata != null) "NOW PLAYING" else "SPOTLIGHT TRACK"

    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(screenBackgroundColor)
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val isCompactLandscapeHeader = responsive.isLandscape
        val effectiveHeaderTopPad = maxOf(
            measuredHeaderTopPad,
            if (isCompactLandscapeHeader) {
                statusTopPad + 52.dp
            } else {
                statusTopPad + 56.dp
            }
        )
        val hPad = responsive.horizontalMargin
        val cardPad = if (responsive.isNarrow) 8.dp else 10.dp
        val sectionGap = if (responsive.isNarrow || (responsive.isLandscape && responsive.isShortScreen)) 10.dp else 13.dp
        val useNavRail = LocalUseNavigationRail.current
        val feedBottomPad = navBottomPad + if (useNavRail) {
            if (hasActiveTrack) 84.dp else 16.dp
        } else if (hasActiveTrack) {
            if (responsive.isLandscapeCompactPhone) 86.dp else 148.dp
        } else {
            86.dp
        }
        val artistCircleSize = responsive.artistCircleSize
        val artistColWidth = responsive.artistColumnWidth
        val shelfCardSize = responsive.shelfCardSize
        val sectionTitleSize = when {
            responsive.isNarrow -> 20.sp
            responsive.isExpanded -> 24.sp
            else -> 23.sp
        }

        PullToRefreshBox(
            isRefreshing = if (uiState.isOffline) uiState.deviceAudioLoading else uiState.isPullRefreshing,
            onRefresh = if (uiState.isOffline) onRefreshDeviceAudio else onRefreshPrepend,
            state = pullRefreshState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullRefreshState,
                    isRefreshing = if (uiState.isOffline) uiState.deviceAudioLoading else uiState.isPullRefreshing,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = effectiveHeaderTopPad + 4.dp)
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .backdropBlurSource(
                    state = headerBackdropBlurState,
                    backgroundColor = screenBackgroundColor
                )
        ) {
            @SuppressLint("UnusedContentLambdaTargetStateParameter")
            AnimatedContent(
                targetState = uiState.isOffline to uiState.selectedMood,
                transitionSpec = {
                    (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(260, easing = FastOutSlowInEasing)) { 24 } +
                        scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.99f)) togetherWith
                        fadeOut(tween(150, easing = FastOutSlowInEasing))
                },
                contentAlignment = Alignment.TopCenter,
                label = "home_mood_feed_transition",
                modifier = Modifier.fillMaxSize()
            ) { _ ->
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .widthIn(max = responsive.contentMaxWidth)
                        .fillMaxSize()
                        .testTag("home_discover_lazy_column"),
                    contentPadding = PaddingValues(
                        top = effectiveHeaderTopPad + if (isCompactLandscapeHeader) 0.dp else 3.dp,
                        bottom = feedBottomPad
                    ),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)
                ) {
                // In-app update notification / background download progress banner
                val showHomeUpdateBanner = (updateState.status is AppUpdateStatus.ReadyToInstall && updateState.showHomeInstallBanner) ||
                    (updateState.status is AppUpdateStatus.Downloading && updateState.isDownloadingInBackground)
                if (showHomeUpdateBanner) {
                    item(key = "home_update_notification_banner") {
                        Box(modifier = Modifier.padding(horizontal = hPad)) {
                            HomeUpdateNotificationBanner(
                                updateState = updateState,
                                onInstallNow = onInstallReadyUpdate,
                                onOpenProgress = onOpenUpdateProgress,
                                onDismiss = onDismissUpdateBanner
                            )
                        }
                    }
                }

                if (uiState.isOffline) {
                    val offlineGridColumns = if (responsive.trackColumns >= 2) 2 else 1

                    if (offlineDownloadItems.isNotEmpty()) {
                        item(key = "offline_downloads_header") {
                            Text(
                                text = stringResource(R.string.offline_downloads_section_title),
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = sectionTitleSize),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(horizontal = hPad)
                                    .testTag("home_offline_downloads_header")
                            )
                        }
                        item(key = "offline_downloads_list") {
                            HomeTrackRowsGrid(
                                items = offlineDownloadItems,
                                columns = offlineGridColumns,
                                activeVideoId = activeVideoId,
                                isPlaying = isPlaying,
                                isOffline = true,
                                hPad = hPad,
                                onTrackClick = { item -> onOfflineItemClick(item, combinedOfflineItems) },
                                onMoreClick = { item -> item.toQueueTrack()?.let(onOpenTrackMenu) }
                            )
                        }
                    }

                    if (!uiState.deviceAudioPermissionGranted) {
                        item(key = "offline_audio_permission_card") {
                            OutlinedCard(
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad)
                                    .testTag("home_offline_permission_card")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LibraryMusic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = stringResource(R.string.offline_audio_permission_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        text = if (uiState.deviceAudioPermissionDenied) {
                                            stringResource(R.string.offline_audio_permission_denied_body)
                                        } else {
                                            stringResource(R.string.offline_audio_permission_body)
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Button(
                                        onClick = onRequestDeviceAudioPermission,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("offline_grant_audio_permission_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.offline_audio_permission_action),
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    } else if (uiState.deviceAudioLoading && offlineDeviceItems.isEmpty()) {
                        item(key = "offline_device_loading") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 1.8.dp
                                    )
                                    Text(
                                        text = stringResource(R.string.offline_scanning_audio),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val shimmerBrush = rememberSdShimmerBrush()
                                repeat(4) {
                                    ShimmerTrackRow(brush = shimmerBrush, hPad = hPad)
                                }
                            }
                        }
                    } else if (offlineDeviceItems.isNotEmpty()) {
                        item(key = "offline_device_audio_header") {
                            Text(
                                text = stringResource(R.string.offline_device_audio_section_title),
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier
                                    .padding(horizontal = hPad)
                                    .testTag("home_offline_device_header")
                            )
                        }
                        item(key = "offline_device_audio_list") {
                            HomeTrackRowsGrid(
                                items = offlineDeviceItems,
                                columns = offlineGridColumns,
                                activeVideoId = activeVideoId,
                                isPlaying = isPlaying,
                                isOffline = true,
                                hPad = hPad,
                                onTrackClick = { item -> onOfflineItemClick(item, combinedOfflineItems) },
                                onMoreClick = { item -> item.toQueueTrack()?.let(onOpenTrackMenu) }
                            )
                        }
                    }

                    if (offlineDownloadItems.isEmpty() &&
                        offlineDeviceItems.isEmpty() &&
                        uiState.deviceAudioPermissionGranted &&
                        !uiState.deviceAudioLoading
                    ) {
                        item(key = "offline_empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad, vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = stringResource(R.string.offline_no_audio_found),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = onRefreshDeviceAudio,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("offline_rescan_audio_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.offline_rescan_action),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                } else {
                // Error banner (suppress offline indicator below header)
                if (uiState.recError != null && uiState.recError.category != ErrorCategory.OFFLINE) {
                    item(key = "home_rec_error") {
                        Box(modifier = Modifier.padding(horizontal = hPad)) {
                            ErrorBannerCard(
                                error = uiState.recError,
                                onRetry = if (uiState.recError.isRetryable) onRetryDiscovery else null
                            )
                        }
                    }
                }

                // Initial shimmer loading skeleton
                if (uiState.recLoadingInitial && filteredSongMixes.isEmpty() && filteredSections.isEmpty()) {
                    item(key = "home_initial_loading") {
                        val shimmerBrush = rememberSdShimmerBrush()
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad)
                                    .padding(top = 4.dp, bottom = 2.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.6.dp
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = uiState.loadingNextSectionLabel ?: "Personalizing your music feed...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("home_loading_status_text")
                                )
                            }
                            ShimmerHomeInitialFeedSkeleton(
                                hPad = hPad,
                                brush = shimmerBrush
                            )
                        }
                    }
                } else if (filteredSongMixes.isEmpty() && filteredSections.isEmpty() && uiState.recError == null) {
                    item(key = "home_online_empty_state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad, vertical = 48.dp)
                                .testTag("home_empty_state"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "Nothing to show right now",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Refresh to load trending tracks and personalized shelves.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(
                                onClick = onRetryDiscovery,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("home_empty_refresh_button")
                            ) {
                                Text("Refresh Feed", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // 1. Song mixes vertical track list (limited to 6 songs; 2 columns on landscape & tablets)
                if (filteredSongMixes.isNotEmpty()) {
                    val topMixes = filteredSongMixes.take(6)
                    val gridColumns = if (responsive.trackColumns >= 2) 2 else 1
                    item(key = "home_song_mixes_list") {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (gridColumns == 2) {
                                topMixes.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = hPad),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        pair.forEach { item ->
                                            Box(modifier = Modifier.weight(1f)) {
                                                HomeSongMixRow(
                                                    item = item,
                                                    isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                                    isPlaying = isPlaying,
                                                    isOffline = uiState.isOffline,
                                                    hPad = 4.dp,
                                                    onClick = { onItemClick(item, filteredSongMixes) },
                                                    onMoreClick = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                                                )
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                topMixes.forEach { item ->
                                    HomeSongMixRow(
                                        item = item,
                                        isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                        isPlaying = isPlaying,
                                        isOffline = uiState.isOffline,
                                        hPad = hPad,
                                        onClick = { onItemClick(item, filteredSongMixes) },
                                        onMoreClick = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Artists to explore (circular avatar rail with name & subscriber/Artist subtitle)
                if (uiState.featuredArtists.isNotEmpty()) {
                    item(key = "home_artists_to_explore") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Artists to explore",
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = sectionTitleSize),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                itemsIndexed(
                                    items = uiState.featuredArtists,
                                    key = { idx, artist -> "art_${artist.browseId ?: artist.title}_$idx" }
                                ) { _, artist ->
                                    val artistKey = artist.browseId?.takeIf(String::isNotBlank)?.let(ActiveSourceKeys::artist)
                                    val isArtistActive = activeParentId != null && artistKey == activeParentId
                                    Column(
                                        modifier = Modifier
                                            .width(artistColWidth)
                                            .activePlaylistHighlight(isArtistActive, RoundedCornerShape(16.dp))
                                            .clickable {
                                                artist.browseId?.let { onOpenArtist(it, artist.title) }
                                            }
                                            .then(
                                                if (isArtistActive && artistKey != null) {
                                                    Modifier.testTag("active_parent_card_$artistKey")
                                                } else Modifier
                                            ),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        ArtworkImage(
                                            url = artist.thumbnail,
                                            contentDescription = artist.title,
                                            modifier = Modifier.size(artistCircleSize),
                                            shape = ArtworkShape.CIRCLE,
                                            decodeSizePx = 240,
                                            isOffline = uiState.isOffline
                                        )
                                        Text(
                                            text = artist.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isArtistActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text(
                                            text = artist.subtitle.takeIf { it.isNotBlank() } ?: "Artist",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isArtistActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Horizontal Square Shelves (Speed dial, Listen together, Covers and remixes, From the community, etc.)
                itemsIndexed(filteredSections, key = { idx, shelf -> "shelf_${shelf.id.id}_$idx" }) { _, shelf ->
                    val shelfRows = remember(shelf.id, shelf.items) {
                        if (shelf.id == MusicHomeShelfId.FROM_COMMUNITY) {
                            splitIntoBalancedRows(shelf.items, targetRowCount = 3)
                        } else {
                            listOf(shelf.items)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = shelf.title,
                            style = MaterialTheme.typography.headlineSmall.copy(fontSize = sectionTitleSize),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = hPad)
                        )
                        shelfRows.forEachIndexed { rowIdx, rowItems ->
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = if (shelf.id == MusicHomeShelfId.FROM_COMMUNITY) {
                                    Modifier.testTag("home_community_row_$rowIdx")
                                } else {
                                    Modifier.testTag("home_shelf_row_${shelf.id.id}")
                                }
                            ) {
                                itemsIndexed(
                                    items = rowItems,
                                    key = { idx, item ->
                                        "sh_${shelf.id.id}_r${rowIdx}_${item.videoId ?: item.browseId ?: item.title}_$idx"
                                    }
                                ) { _, item ->
                                    val isParentActive = activeParentId != null &&
                                        ActiveSourceKeys.forSearchItem(item) == activeParentId
                                    SquareHomeCard(
                                        item = item,
                                        cardSize = shelfCardSize,
                                        isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                        isParentActive = isParentActive,
                                        isPlaying = isPlaying,
                                        isOffline = uiState.isOffline,
                                        onClick = { onItemClick(item, shelf.items) },
                                        onLongPress = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Progressive shimmer loading indicator
                if (!uiState.loadingNextSectionLabel.isNullOrBlank() && (filteredSongMixes.isNotEmpty() || filteredSections.isNotEmpty())) {
                    item(key = "home_progressive_loader") {
                        val shimmerBrush = rememberSdShimmerBrush()
                        val label = uiState.loadingNextSectionLabel
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad, vertical = 2.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (label.contains("artist", ignoreCase = true)) {
                                ShimmerArtistsRail(brush = shimmerBrush, hPad = hPad)
                            } else {
                                ShimmerSquareShelf(brush = shimmerBrush, hPad = hPad)
                            }
                        }
                    }
                }

                // Additional loaded recommendation batches
                itemsIndexed(uiState.recBatches, key = { idx, batch -> "batch_${batch.page}_$idx" }) { _, batch ->
                    val batchItems = remember(batch.items, excludedIds) {
                        batch.items.filter { it.videoId == null || it.videoId !in excludedIds }
                    }
                    if (batchItems.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = batch.label,
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = sectionTitleSize),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = hPad)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = hPad),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(
                                    items = batchItems,
                                    key = { idx, item -> "b_${batch.page}_${item.videoId ?: item.title}_$idx" }
                                ) { _, item ->
                                    val isParentActive = activeParentId != null &&
                                        ActiveSourceKeys.forSearchItem(item) == activeParentId
                                    SquareHomeCard(
                                        item = item,
                                        cardSize = shelfCardSize,
                                        isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                        isParentActive = isParentActive,
                                        isPlaying = isPlaying,
                                        isOffline = uiState.isOffline,
                                        onClick = { onItemClick(item, batchItems) },
                                        onLongPress = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Centered "See More Mixes" button
                if (uiState.recHasMore && !uiState.recLoadingInitial) {
                    item(key = "home_load_more") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (uiState.recLoadingMore) {
                                ShimmerSquareShelf(
                                    brush = rememberSdShimmerBrush(),
                                    hPad = hPad
                                )
                            }
                            OutlinedButton(
                                onClick = onLoadMore,
                                enabled = !uiState.recLoadingMore,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .padding(horizontal = hPad)
                                    .testTag("home_load_more_button")
                            ) {
                                if (uiState.recLoadingMore) {
                                    Text("Loading more...", fontWeight = FontWeight.SemiBold)
                                } else {
                                    Text("See More Mixes", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // 5.5 Spotlight curated track list & See More button (right above Featured Spotlight)
                if (spotlightTrackList.isNotEmpty()) {
                    item(key = "home_spotlight_track_list_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Spotlight curated tracks",
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    item(key = "home_spotlight_track_list") {
                        val spotlightGridCols = if (responsive.trackColumns >= 2) 2 else 1
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (spotlightGridCols == 2) {
                                spotlightTrackList.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = hPad),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        pair.forEach { item ->
                                            Box(modifier = Modifier.weight(1f)) {
                                                HomeSongMixRow(
                                                    item = item,
                                                    isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                                    isPlaying = isPlaying,
                                                    isOffline = uiState.isOffline,
                                                    hPad = 4.dp,
                                                    onClick = { onItemClick(item, spotlightTrackList) },
                                                    onMoreClick = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                                                )
                                            }
                                        }
                                        if (pair.size == 1) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                spotlightTrackList.forEach { item ->
                                    HomeSongMixRow(
                                        item = item,
                                        isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                        isPlaying = isPlaying,
                                        isOffline = uiState.isOffline,
                                        hPad = hPad,
                                        onClick = { onItemClick(item, spotlightTrackList) },
                                        onMoreClick = { item.toQueueTrack()?.let(onOpenTrackMenu) }
                                    )
                                }
                            }
                        }
                    }
                    if (uiState.spotlightLoadMoreError != null) {
                        item(key = "home_spotlight_see_more_error") {
                            Box(modifier = Modifier.padding(horizontal = hPad)) {
                                ErrorBannerCard(
                                    error = uiState.spotlightLoadMoreError,
                                    onRetry = if (uiState.spotlightLoadMoreError.isRetryable) onLoadMoreSpotlight else null
                                )
                            }
                        }
                    }
                    if (uiState.spotlightHasMore && !uiState.recLoadingInitial) {
                        item(key = "home_spotlight_see_more") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (uiState.spotlightLoadingMore) {
                                    val shimmerBrush = rememberSdShimmerBrush()
                                    repeat(3) {
                                        ShimmerTrackRow(brush = shimmerBrush, hPad = hPad)
                                    }
                                }
                                OutlinedButton(
                                    onClick = onLoadMoreSpotlight,
                                    enabled = !uiState.spotlightLoadingMore,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .padding(horizontal = hPad)
                                        .testTag("home_spotlight_see_more_button")
                                ) {
                                    if (uiState.spotlightLoadingMore) {
                                        Text("Loading more...", fontWeight = FontWeight.SemiBold)
                                    } else {
                                        Text("See More", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }

                // 6. Featured Spotlight Hero Card
                val spotlight = uiState.discoverSpotlight?.takeIf { it.track.videoId !in excludedIds }
                if (spotlight != null) {
                    item(key = "home_featured_spotlight") {
                        Column(
                            modifier = Modifier.padding(horizontal = hPad),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Featured Spotlight",
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            FeaturedSpotlightCard(
                                spotlight = spotlight,
                                cardPadding = cardPad,
                                isOffline = uiState.isOffline,
                                onPlaySpotlight = {
                                    onItemClick(
                                        spotlight.track,
                                        filteredSongMixes.ifEmpty { listOf(spotlight.track) }
                                    )
                                },
                                onPlayNext = { onAddToQueue(spotlight.track) }
                            )
                        }
                    }
                }

                // 7 & 8. Artist Information + Track Metadata Cards (side-by-side on Expanded tablets)
                val showArtistCard = effectiveMetadata?.artist != null || effectiveMetadataLoading
                val showTrackMetadataCard = effectiveMetadata != null &&
                    (effectiveMetadata.track.videoId !in excludedIds || effectiveMetadata.track.videoId == activeVideoId)
                if (responsive.isExpanded && showArtistCard && (showTrackMetadataCard || effectiveMetadataLoading)) {
                    item(key = "home_expanded_metadata_pair") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Artist Information",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                ArtistMetadataCard(
                                    metadata = effectiveMetadata,
                                    loading = effectiveMetadataLoading,
                                    activeVideoId = activeVideoId,
                                    onPlayTrack = onItemClick,
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum,
                                    glassStyle = false,
                                    excludedVideoIds = excludedIds
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Track Details",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                TrackMetadataCard(
                                    metadata = effectiveMetadata,
                                    loading = effectiveMetadataLoading,
                                    contextLabel = spotlightContextLabel,
                                    activeVideoId = activeVideoId,
                                    isPlaying = isPlaying,
                                    streamQualityLabel = null,
                                    onPlayTrack = onItemClick,
                                    onQueueTrack = onAddToQueue,
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum,
                                    glassStyle = false,
                                    excludedVideoIds = excludedIds
                                )
                            }
                        }
                    }
                } else {
                    if (showArtistCard) {
                        item(key = "home_artist_information") {
                            Column(
                                modifier = Modifier.padding(horizontal = hPad),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Artist Information",
                                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                ArtistMetadataCard(
                                    metadata = effectiveMetadata,
                                    loading = effectiveMetadataLoading,
                                    activeVideoId = activeVideoId,
                                    onPlayTrack = onItemClick,
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum,
                                    glassStyle = false,
                                    excludedVideoIds = excludedIds
                                )
                            }
                        }
                    }

                    if (showTrackMetadataCard || effectiveMetadataLoading) {
                        item(key = "home_spotlight_track_card") {
                            Box(modifier = Modifier.padding(horizontal = hPad)) {
                                TrackMetadataCard(
                                    metadata = effectiveMetadata,
                                    loading = effectiveMetadataLoading,
                                    contextLabel = spotlightContextLabel,
                                    activeVideoId = activeVideoId,
                                    isPlaying = isPlaying,
                                    streamQualityLabel = null,
                                    onPlayTrack = onItemClick,
                                    onQueueTrack = onAddToQueue,
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum,
                                    glassStyle = false,
                                    excludedVideoIds = excludedIds
                                )
                            }
                        }
                    }
                }
                if (!showTrackMetadataCard && !effectiveMetadataLoading && uiState.spotlightMetadataError != null) {
                    item(key = "home_spotlight_metadata_retry") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Spotlight track info unavailable",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRetrySpotlightMetadata) {
                                Text("Retry", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                } // end online Home feed
            }
            }
        }

        // Scroll-aware Liquid Glass Top Header: blends seamlessly at top, frosts on scroll
        val headerScrollFraction = rememberHeaderScrollFraction(listState)
        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBackdropBlurState,
            fallbackBackgroundColor = screenBackgroundColor,
            blurRadius = 18.dp,
            scrollFraction = headerScrollFraction,
            compactLandscapeTopPadding = isCompactLandscapeHeader,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .testTag("home_header_gradient_overlay")
        ) {
            HomeFloatingLiquidHeader(
                authUser = authUser,
                selectedMood = uiState.selectedMood,
                moodRailExpanded = moodRailExpanded,
                activeParentId = activeParentId,
                isDark = isDark,
                isCompactLandscape = isCompactLandscapeHeader,
                backdropBlurState = headerBackdropBlurState,
                onToggleMoodRail = {
                    moodRailExpanded = !moodRailExpanded
                },
                onSelectAll = {
                    moodRailExpanded = false
                    onSelectMood("all")
                },
                onSelectMood = { moodId ->
                    moodRailExpanded = false
                    onSelectMood(moodId)
                },
                onOpenAccount = onOpenAccount,
                onOpenListenTogether = onOpenListenTogether,
                onOpenSettings = onOpenSettings,
                modifier = Modifier
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .widthIn(max = responsive.contentMaxWidth)
                    .fillMaxWidth()
                    .padding(
                        start = hPad,
                        end = hPad,
                        top = if (isCompactLandscapeHeader) 1.dp else 8.dp,
                        bottom = if (isCompactLandscapeHeader) 1.dp else 8.dp
                    )
            )
        }
    }
}

@Composable
private fun HomeFloatingLiquidHeader(
    authUser: AuthUser?,
    selectedMood: String,
    moodRailExpanded: Boolean,
    activeParentId: String? = null,
    isDark: Boolean,
    isCompactLandscape: Boolean = false,
    backdropBlurState: BackdropBlurState? = null,
    onToggleMoodRail: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectMood: (String) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenListenTogether: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val moodOptions = remember { HOME_MOOD_CHIPS.filter { it.id != "all" } }
    val allSelected = selectedMood == "all" && !moodRailExpanded
    val moodListState = rememberLazyListState()

    LaunchedEffect(selectedMood, moodRailExpanded) {
        if (moodRailExpanded && selectedMood != "all") {
            val idx = moodOptions.indexOfFirst { it.id == selectedMood }
            if (idx >= 0) {
                moodListState.animateScrollToItem((idx + 1).coerceAtLeast(0))
            }
        }
    }

    val allPillBg by animateColorAsState(
        targetValue = if (allSelected) {
            HOME_SKY_PILL.copy(alpha = if (isDark) 0.22f else 0.28f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "home_all_pill_bg"
    )
    val allPillBorder by animateColorAsState(
        targetValue = if (allSelected) {
            HOME_SKY_PILL.copy(alpha = if (isDark) 0.78f else 0.92f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "home_all_pill_border"
    )
    val allPillTextColor by animateColorAsState(
        targetValue = when {
            allSelected && isDark -> HOME_SKY_PILL
            allSelected -> HOME_SKY_TEXT
            isDark -> Color.White
            else -> Color(0xFF0F172A)
        },
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "home_all_pill_text"
    )
    val pillHeight = if (isCompactLandscape) 31.dp else 35.dp
    val avatarSize = if (isCompactLandscape) 38.dp else 46.dp
    val moodChipHeight = if (isCompactLandscape) 25.dp else 29.dp
    val headerGap = if (isCompactLandscape) 7.dp else 10.dp
    val chipTextStyle = MaterialTheme.typography.labelMedium

    Row(
        modifier = modifier.testTag("home_liquid_top_header"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left circular User Avatar (matches screenshot 46.dp circle)
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(avatarSize)
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = if (isDark) 0.28f else 0.65f), CircleShape)
                .background(if (isDark) Color(0xFF1E2430) else Color(0xFFE2E8F0))
                .clickable(onClick = onOpenAccount)
                .testTag("home_avatar_button"),
            contentAlignment = Alignment.Center
        ) {
            if (!authUser?.avatarUrl.isNullOrBlank()) {
                ArtworkImage(
                    url = authUser?.avatarUrl,
                    contentDescription = "Account",
                    modifier = Modifier.fillMaxSize(),
                    shape = ArtworkShape.CIRCLE,
                    decodeSizePx = 160
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = "Account",
                    tint = if (isDark) Color(0xFFE2E8F0) else Color(0xFF334155),
                    modifier = Modifier.size(if (isCompactLandscape) 21.dp else 25.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(headerGap))

        // "All" filter pill with translucent tinted fill and crisp border when selected
        GlossyGlassSurface(
            modifier = Modifier
                .height(pillHeight)
                .testTag("home_pill_all"),
            shape = CircleShape,
            shadowElevation = if (allSelected) 3.dp else 6.dp,
            frostedAlpha = if (allSelected) (if (isDark) 0.10f else 0.18f) else if (isDark) 0.14f else 0.24f,
            specularStrength = if (allSelected) 0.45f else 1.15f,
            backdropBlurState = backdropBlurState,
            blurRadius = 18.dp
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(allPillBg)
                    .border(
                        width = if (allSelected) 1.2.dp else 0.dp,
                        color = allPillBorder,
                        shape = CircleShape
                    )
                    .clickable(onClick = onSelectAll)
                    .padding(horizontal = if (isCompactLandscape) 11.dp else 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "All",
                    style = chipTextStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = allPillTextColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(modifier = Modifier.width(headerGap))

        // Smooth animated switch between compact category pill ("Mood" or selected category) and expanded Liquid Glass Mood Rail
        // across the full header space while the right action capsule (+ and Settings) hides with animation.
        AnimatedContent(
            targetState = moodRailExpanded,
            transitionSpec = {
                if (targetState) {
                    (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(spring(dampingRatio = 0.82f, stiffness = 420f)) { it / 4 }) togetherWith
                        (fadeOut(tween(150)) + slideOutHorizontally(tween(180)) { -it / 5 }) using
                        SizeTransform(clip = false)
                } else {
                    (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                        slideInHorizontally(spring(dampingRatio = 0.82f, stiffness = 420f)) { -it / 4 }) togetherWith
                        (fadeOut(tween(150)) + slideOutHorizontally(tween(180)) { it / 5 }) using
                        SizeTransform(clip = false)
                }
            },
            label = "home_mood_rail_expand",
            modifier = Modifier.weight(1f)
        ) { expanded ->
            if (!expanded) {
                val hasCategorySelected = selectedMood != "all"
                val selectedCategoryLabel = remember(selectedMood) {
                    moodOptions.firstOrNull { it.id == selectedMood }?.label ?: "Mood"
                }
                val moodPillBg by animateColorAsState(
                    targetValue = if (hasCategorySelected) {
                        HOME_SKY_PILL.copy(alpha = if (isDark) 0.22f else 0.28f)
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    label = "home_mood_pill_bg"
                )
                val moodPillBorder by animateColorAsState(
                    targetValue = if (hasCategorySelected) {
                        HOME_SKY_PILL.copy(alpha = if (isDark) 0.78f else 0.92f)
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    label = "home_mood_pill_border"
                )
                val moodPillTextColor by animateColorAsState(
                    targetValue = when {
                        hasCategorySelected && isDark -> HOME_SKY_PILL
                        hasCategorySelected -> HOME_SKY_TEXT
                        isDark -> Color.White
                        else -> Color(0xFF0F172A)
                    },
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                    label = "home_mood_pill_text"
                )
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart
                ) {
                    GlossyGlassSurface(
                        modifier = Modifier
                            .height(pillHeight)
                            .widthIn(max = 148.dp)
                            .animateContentSize(animationSpec = spring(dampingRatio = 0.80f, stiffness = 440f))
                            .testTag("home_pill_mood"),
                        shape = CircleShape,
                        shadowElevation = if (hasCategorySelected) 3.dp else 6.dp,
                        frostedAlpha = if (hasCategorySelected) (if (isDark) 0.10f else 0.18f) else if (isDark) 0.14f else 0.24f,
                        specularStrength = if (hasCategorySelected) 0.45f else 1.15f,
                        backdropBlurState = backdropBlurState,
                        blurRadius = 18.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(moodPillBg)
                                .border(
                                    width = if (hasCategorySelected) 1.2.dp else 0.dp,
                                    color = moodPillBorder,
                                    shape = CircleShape
                                )
                                .clickable(onClick = onToggleMoodRail)
                                .padding(horizontal = if (isCompactLandscape) 11.dp else 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = selectedCategoryLabel,
                                transitionSpec = {
                                    fadeIn(tween(180, easing = FastOutSlowInEasing)) togetherWith
                                        fadeOut(tween(130, easing = FastOutSlowInEasing))
                                },
                                label = "home_mood_pill_label"
                            ) { label ->
                                Text(
                                    text = label,
                                    style = chipTextStyle,
                                    fontWeight = FontWeight.SemiBold,
                                    color = moodPillTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            } else {
                // Expanded horizontal Liquid Glass Mood Rail fills full remaining width while right actions are hidden
                GlossyGlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(pillHeight)
                        .testTag("home_expanded_mood_rail"),
                    shape = CircleShape,
                    shadowElevation = 6.dp,
                    frostedAlpha = if (isDark) 0.14f else 0.24f,
                    specularStrength = 1.15f,
                    backdropBlurState = backdropBlurState,
                    blurRadius = 18.dp
                ) {
                    LazyRow(
                        state = moodListState,
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        contentPadding = PaddingValues(horizontal = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item(key = "mood_toggle_chip") {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .height(moodChipHeight)
                                    .clip(CircleShape)
                                    .background(HOME_SKY_PILL.copy(alpha = if (isDark) 0.22f else 0.28f))
                                    .border(
                                        width = 1.dp,
                                        color = HOME_SKY_PILL.copy(alpha = if (isDark) 0.78f else 0.92f),
                                        shape = CircleShape
                                    )
                                    .clickable(onClick = onToggleMoodRail)
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Mood",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDark) HOME_SKY_PILL else HOME_SKY_TEXT
                                )
                            }
                        }
                        items(moodOptions, key = { it.id }) { mood ->
                            val active = selectedMood == mood.id
                            val isPlayingMood = activeParentId == ActiveSourceKeys.mix(mood.id)
                            val chipBg by animateColorAsState(
                                targetValue = when {
                                    isPlayingMood -> MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.26f else 0.20f)
                                    active -> HOME_SKY_PILL.copy(alpha = if (isDark) 0.22f else 0.28f)
                                    else -> Color.Transparent
                                },
                                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                                label = "mood_chip_bg"
                            )
                            val chipBorder by animateColorAsState(
                                targetValue = when {
                                    isPlayingMood -> MaterialTheme.colorScheme.primary
                                    active -> HOME_SKY_PILL.copy(alpha = if (isDark) 0.78f else 0.92f)
                                    else -> Color.Transparent
                                },
                                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                                label = "mood_chip_border"
                            )
                            val chipText by animateColorAsState(
                                targetValue = when {
                                    isPlayingMood -> MaterialTheme.colorScheme.primary
                                    active && isDark -> HOME_SKY_PILL
                                    active -> HOME_SKY_TEXT
                                    isDark -> Color.White
                                    else -> Color(0xFF0F172A)
                                },
                                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                label = "mood_chip_text"
                            )
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .height(moodChipHeight)
                                    .clip(CircleShape)
                                    .background(chipBg)
                                    .border(1.dp, chipBorder, CircleShape)
                                    .clickable { onSelectMood(mood.id) }
                                    .padding(horizontal = 10.dp)
                                    .testTag("home_mood_chip_${mood.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (isPlayingMood) "● ${mood.label}" else mood.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = chipText,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // Right unified Liquid Glass Capsule (+ and Settings gear) - hides with animation when mood rail expands
        // and animates back in once a mood category is selected or the rail collapses.
        AnimatedVisibility(
            visible = !moodRailExpanded,
            enter = fadeIn(tween(durationMillis = 220, delayMillis = 40, easing = FastOutSlowInEasing)) +
                expandHorizontally(
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 430f),
                    expandFrom = Alignment.End
                ) +
                slideInHorizontally(
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 430f)
                ) { it / 2 },
            exit = fadeOut(tween(durationMillis = 160, easing = FastOutSlowInEasing)) +
                shrinkHorizontally(
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                    shrinkTowards = Alignment.End
                ) +
                slideOutHorizontally(
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                ) { it / 2 },
            label = "home_right_actions_visibility"
        ) {
            val actionCapsuleHeight = if (isCompactLandscape) 38.dp else 48.dp
            val actionButtonSize = if (isCompactLandscape) 36.dp else 44.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(modifier = Modifier.width(headerGap))
                GlossyGlassSurface(
                    modifier = Modifier
                        .height(actionCapsuleHeight)
                        .testTag("home_right_actions_pill"),
                    shape = CircleShape,
                    shadowElevation = 6.dp,
                    frostedAlpha = if (isDark) 0.14f else 0.24f,
                    specularStrength = 1.15f,
                    backdropBlurState = backdropBlurState,
                    blurRadius = 18.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(actionButtonSize)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClick = onOpenListenTogether
                                )
                                .testTag("home_header_add_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Listen Together",
                                tint = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A),
                                modifier = Modifier.size(if (isCompactLandscape) 21.dp else 24.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(actionButtonSize)
                                .clip(CircleShape)
                                .clickable(
                                    role = Role.Button,
                                    onClick = onOpenSettings
                                )
                                .testTag("home_header_settings_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                tint = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A),
                                modifier = Modifier.size(if (isCompactLandscape) 20.dp else 23.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeTrackRowsGrid(
    items: List<MusicSearchItem>,
    columns: Int,
    activeVideoId: String?,
    isPlaying: Boolean,
    isOffline: Boolean,
    hPad: Dp,
    onTrackClick: (MusicSearchItem) -> Unit,
    onMoreClick: (MusicSearchItem) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (columns == 2) {
            items.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { item ->
                        Box(modifier = Modifier.weight(1f)) {
                            HomeSongMixRow(
                                item = item,
                                isCurrent = item.videoId != null && item.videoId == activeVideoId,
                                isPlaying = isPlaying,
                                isOffline = isOffline,
                                hPad = 4.dp,
                                onClick = { onTrackClick(item) },
                                onMoreClick = { onMoreClick(item) }
                            )
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            items.forEach { item ->
                HomeSongMixRow(
                    item = item,
                    isCurrent = item.videoId != null && item.videoId == activeVideoId,
                    isPlaying = isPlaying,
                    isOffline = isOffline,
                    hPad = hPad,
                    onClick = { onTrackClick(item) },
                    onMoreClick = { onMoreClick(item) }
                )
            }
        }
    }
}

@Composable
private fun HomeSongMixRow(
    item: MusicSearchItem,
    isCurrent: Boolean,
    isPlaying: Boolean = false,
    isOffline: Boolean = false,
    hPad: Dp,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val artistText = remember(item) {
        val artist = item.artists.displayNames(item.subtitle)
        val dur = item.duration?.takeIf { it.isNotBlank() }
        if (dur != null && artist.isNotBlank()) "$artist · $dur" else artist.ifBlank { dur.orEmpty() }
    }
    val fallbackPosterUrl = remember(item.videoId) {
        item.videoId
            ?.takeIf { it.isNotBlank() && !DeviceAudioScanner.isDeviceAudioId(it) }
            ?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .activeTrackHighlight(isCurrent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(
                start = hPad,
                end = 4.dp,
                top = 4.dp,
                bottom = 4.dp
            )
            .testTag(if (isCurrent) "active_track_row_${item.videoId}" else "home_track_row_${item.videoId ?: item.title}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box {
            ArtworkImage(
                url = item.thumbnail,
                contentDescription = item.title,
                modifier = Modifier.size(50.dp),
                shape = ArtworkShape.ROUNDED,
                decodeSizePx = 180,
                fallbackUrl = fallbackPosterUrl,
                isOffline = isOffline
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                fontWeight = FontWeight.Bold,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (artistText.isNotBlank()) {
                Text(
                    text = artistText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(
            onClick = onMoreClick
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Track options",
                tint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SquareHomeCard(
    item: MusicSearchItem,
    cardSize: Dp,
    isCurrent: Boolean,
    isParentActive: Boolean = false,
    isPlaying: Boolean = false,
    isOffline: Boolean = false,
    onClick: () -> Unit,
    onLongPress: () -> Unit
) {
    val subLabel = remember(item) {
        item.artists.displayNames(item.subtitle).ifBlank { item.subtitle }
    }
    val fallbackPosterUrl = remember(item.videoId) {
        item.videoId?.takeIf { it.isNotBlank() }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
    }
    val isHighlighted = isCurrent || isParentActive
    Column(
        modifier = Modifier
            .width(cardSize)
            .then(
                if (isParentActive) {
                    Modifier.activePlaylistHighlight(true, RoundedCornerShape(16.dp))
                } else {
                    Modifier.activeTrackHighlight(isCurrent, RoundedCornerShape(16.dp))
                }
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongPress
            )
            .testTag(
                when {
                    isCurrent -> "active_track_card_${item.videoId ?: item.title}"
                    isParentActive -> "active_parent_card_${item.playlistId ?: item.browseId ?: item.title}"
                    else -> "home_card_${item.videoId ?: item.browseId ?: item.title}"
                }
            ),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ArtworkImage(
            url = item.thumbnail,
            contentDescription = item.title,
            modifier = Modifier.size(cardSize),
            shape = ArtworkShape.ROUNDED,
            decodeSizePx = 360,
            fallbackUrl = fallbackPosterUrl,
            isOffline = isOffline
        )
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subLabel,
            style = MaterialTheme.typography.bodySmall,
            color = if (isHighlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FeaturedSpotlightCard(
    spotlight: MusicDiscoverSpotlight,
    cardPadding: Dp = 10.dp,
    isOffline: Boolean = false,
    onPlaySpotlight: () -> Unit,
    onPlayNext: () -> Unit
) {
    val artistLabel = remember(spotlight) {
        spotlight.track.artists.displayNames(spotlight.track.subtitle)
    }
    val fallbackPosterUrl = remember(spotlight.track.videoId) {
        spotlight.track.videoId?.takeIf { it.isNotBlank() }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
    }
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .testTag("home_featured_spotlight_card")
    ) {
        BlurredAlbumBackdrop(
            artworkUrl = spotlight.track.thumbnail,
            blurRadius = 38.dp,
            scrimAlphaMultiplier = 0.62f,
            useAmbientHalo = false,
            forceImmersiveDark = true,
            modifier = Modifier.matchParentSize()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x6619142A),
                        0.6f to Color(0x88141022),
                        1.0f to Color(0xB80E0B1A)
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(cardPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = spotlight.eyebrow.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.0.sp,
                        fontSize = 11.sp
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val dur = spotlight.track.duration
                if (!dur.isNullOrBlank()) {
                    Text(
                        text = dur,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ArtworkImage(
                    url = spotlight.track.thumbnail,
                    contentDescription = spotlight.headline,
                    modifier = Modifier.size(80.dp),
                    shape = ArtworkShape.ROUNDED,
                    decodeSizePx = 280,
                    fallbackUrl = fallbackPosterUrl,
                    isOffline = isOffline
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = spotlight.headline,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (artistLabel.isNotBlank()) {
                        Text(
                            text = artistLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (spotlight.description.isNotBlank()) {
                Text(
                    text = spotlight.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPlaySpotlight,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0F172A)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("home_play_spotlight_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Play Spotlight",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onPlayNext,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.30f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White.copy(alpha = 0.12f),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("home_spotlight_play_next_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Play next",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

internal fun splitIntoBalancedRows(
    items: List<MusicSearchItem>,
    targetRowCount: Int = 3
): List<List<MusicSearchItem>> {
    if (items.isEmpty()) return emptyList()
    if (targetRowCount <= 1) return listOf(items)
    val rowCount = minOf(targetRowCount, items.size)
    val baseSize = items.size / rowCount
    val remainder = items.size % rowCount
    val rows = ArrayList<List<MusicSearchItem>>(rowCount)
    var start = 0
    for (rowIdx in 0 until rowCount) {
        val count = baseSize + if (rowIdx < remainder) 1 else 0
        rows.add(items.subList(start, start + count))
        start += count
    }
    return rows
}
