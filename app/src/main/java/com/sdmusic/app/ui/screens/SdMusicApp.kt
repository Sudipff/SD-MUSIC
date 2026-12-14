package com.sdmusic.app.ui.screens

import android.content.Intent
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.model.toQueueTrack
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.components.OfflineStatusBanner
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.viewmodel.MusicScreen
import com.sdmusic.app.ui.viewmodel.MusicViewModel
import kotlinx.coroutines.CancellationException

@Immutable
private data class NavTransitionState(
    val depth: Int,
    val screen: MusicScreen
)

@Composable
fun SdMusicApp(viewModel: MusicViewModel) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val uiState by viewModel.uiState.collectAsState()
    val playerState by viewModel.playerState.collectAsState()
    val prefs by viewModel.preferences.collectAsState()
    val authState by viewModel.authState.collectAsState()
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }

    val canNavigateBack = uiState.navStack.size > 1 ||
        uiState.submittedQuery.isNotBlank() ||
        uiState.isHeaderSearchOpen

    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var predictiveBackEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val animatedBackProgress by animateFloatAsState(
        targetValue = predictiveBackProgress,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 900f),
        label = "predictive_back_progress"
    )

    PredictiveBackHandler(enabled = canNavigateBack) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                predictiveBackProgress = backEvent.progress.coerceIn(0f, 1f)
                predictiveBackEdge = backEvent.swipeEdge
            }
            predictiveBackProgress = 0f
            viewModel.navigateBack()
        } catch (e: CancellationException) {
            predictiveBackProgress = 0f
            throw e
        }
    }

    val currentScreen = uiState.currentScreen
    val showMiniPlayer = playerState.activeTrack != null && currentScreen !is MusicScreen.NowPlaying
    val navTransitionState = remember(uiState.navStack.size, currentScreen) {
        NavTransitionState(depth = uiState.navStack.size, screen = currentScreen)
    }

    val offlineRetryAction: (() -> Unit)? = when (currentScreen) {
        is MusicScreen.Home -> {
            if (uiState.submittedQuery.isNotBlank()) {
                { viewModel.submitSearch(uiState.submittedQuery) }
            } else {
                { viewModel.loadInitialDiscovery(bypassCache = true) }
            }
        }
        is MusicScreen.NowPlaying -> viewModel.playerController::retryCurrentTrack
        is MusicScreen.Album -> {
            { viewModel.openAlbum(currentScreen.browseId, currentScreen.titleHint) }
        }
        is MusicScreen.Artist -> {
            { viewModel.openArtist(currentScreen.browseId, currentScreen.nameHint) }
        }
        is MusicScreen.Playlist -> {
            { viewModel.openPlaylist(currentScreen.playlistId, currentScreen.titleHint) }
        }
        is MusicScreen.Settings, is MusicScreen.Login -> null
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            val backTranslationPx = with(density) { 32.dp.toPx() }
            val backCornerPx = with(density) { 24.dp.toPx() }

            AnimatedContent(
                targetState = navTransitionState,
                contentKey = { it.screen },
                transitionSpec = {
                    val enteringPlayer =
                        targetState.screen is MusicScreen.NowPlaying &&
                            initialState.screen !is MusicScreen.NowPlaying
                    val exitingPlayer =
                        initialState.screen is MusicScreen.NowPlaying &&
                            targetState.screen !is MusicScreen.NowPlaying

                    when {
                        enteringPlayer -> SdMotion.modalPlayerEnterTransition(reducedMotion)
                        exitingPlayer -> SdMotion.modalPlayerExitTransition(reducedMotion)
                        targetState.depth > initialState.depth -> SdMotion.screenPushTransition(reducedMotion)
                        targetState.depth < initialState.depth -> SdMotion.screenPopTransition(reducedMotion)
                        else -> SdMotion.contentCrossfade(reducedMotion)
                    }
                },
                label = "sd_music_screen_router",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = animatedBackProgress
                        if (p > 0.002f && !reducedMotion) {
                            val scale = 1f - (0.055f * p)
                            scaleX = scale
                            scaleY = scale
                            if (currentScreen is MusicScreen.NowPlaying) {
                                translationY = backTranslationPx * 1.4f * p
                            } else {
                                val edgeDir = if (predictiveBackEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                                translationX = edgeDir * backTranslationPx * p
                            }
                            shape = RoundedCornerShape(backCornerPx * p)
                            clip = true
                        }
                    }
            ) { state ->
                when (val screen = state.screen) {
                    is MusicScreen.Home -> {
                        HomeDiscoverScreen(
                            uiState = uiState,
                            playerState = playerState,
                            prefs = prefs,
                            onOpenSearch = viewModel::openHeaderSearch,
                            onCloseSearch = viewModel::closeSearch,
                            onSearchQueryChange = viewModel::onSearchQueryChanged,
                            onSubmitSearch = viewModel::submitSearch,
                            onSelectSearchFilter = viewModel::onSearchFilterSelected,
                            onSelectMood = viewModel::selectMood,
                            onRefreshPrepend = viewModel::pullToRefreshPrepend,
                            onRetryDiscovery = { viewModel.loadInitialDiscovery(bypassCache = true) },
                            onLoadMore = viewModel::loadMoreRecommendations,
                            onItemClick = { item, queue -> viewModel.handleItemClick(item, queue) },
                            onPlayAllMixes = {
                                val tracks = uiState.songMixes.mapNotNull { it.toQueueTrack() }
                                viewModel.playTracksQueue(tracks, 0, openPlayer = true)
                            },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist,
                            onOpenAlbum = viewModel::openAlbum,
                            onOpenNowPlaying = viewModel::openNowPlaying,
                            onOpenSettings = viewModel::openSettings,
                            onRetrySpotlightMetadata = viewModel::retrySpotlightMetadata
                        )
                    }

                    is MusicScreen.NowPlaying -> {
                        NowPlayingScreen(
                            playerState = playerState,
                            progressStateFlow = viewModel.progressState,
                            onBack = { viewModel.navigateBack() },
                            onSeek = viewModel.playerController::seekTo,
                            onTogglePlayPause = viewModel.playerController::togglePlayPause,
                            onNext = { viewModel.playerController.playNextTrack() },
                            onPrevious = viewModel.playerController::playPreviousTrack,
                            onToggleShuffle = viewModel.playerController::toggleShuffle,
                            onCycleRepeat = viewModel.playerController::cycleRepeatMode,
                            onSetVolume = viewModel.playerController::setVolume,
                            onVolumeChangeFinished = viewModel.playerController::onVolumeChangeFinished,
                            onToggleMute = viewModel.playerController::toggleMute,
                            onSelectStreamIdx = viewModel.playerController::selectStreamIndex,
                            onRetry = viewModel.playerController::retryCurrentTrack,
                            onDismissError = viewModel.playerController::clearPlaybackError,
                            onRetryLyrics = viewModel.playerController::retryLyrics,
                            onRetryMetadata = viewModel.playerController::retryMetadata,
                            onPlayQueueIndex = viewModel.playerController::playQueueIndex,
                            onPlayMetadataTrack = { item, queue ->
                                viewModel.handleItemClick(item, queue, openPlayerOnPlay = false)
                            },
                            onQueueMetadataTrack = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist,
                            onOpenAlbum = viewModel::openAlbum
                        )
                    }

                    is MusicScreen.Album -> {
                        AlbumDetailScreen(
                            titleHint = screen.titleHint,
                            albumDetails = uiState.albumDetails,
                            isLoading = uiState.albumLoading,
                            error = uiState.albumError,
                            playerState = playerState,
                            onBack = { viewModel.navigateBack() },
                            onRetry = { viewModel.openAlbum(screen.browseId, screen.titleHint) },
                            onPlayTracks = { tracks, idx -> viewModel.playTracksQueue(tracks, idx) },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist
                        )
                    }

                    is MusicScreen.Artist -> {
                        ArtistDetailScreen(
                            nameHint = screen.nameHint,
                            artistDetails = uiState.artistDetails,
                            isLoading = uiState.artistLoading,
                            error = uiState.artistError,
                            playerState = playerState,
                            onBack = { viewModel.navigateBack() },
                            onRetry = { viewModel.openArtist(screen.browseId, screen.nameHint) },
                            onItemClick = { item, queue -> viewModel.handleItemClick(item, queue) },
                            onPlayTopSongs = { tracks -> viewModel.playTracksQueue(tracks, 0) },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenAlbum = viewModel::openAlbum,
                            onOpenArtist = viewModel::openArtist
                        )
                    }

                    is MusicScreen.Playlist -> {
                        PlaylistDetailScreen(
                            titleHint = screen.titleHint,
                            playlistDetails = uiState.playlistDetails,
                            isLoading = uiState.playlistLoading,
                            isPullRefreshing = uiState.isPullRefreshing,
                            error = uiState.playlistError,
                            playerState = playerState,
                            onBack = { viewModel.navigateBack() },
                            onRetry = { viewModel.openPlaylist(screen.playlistId, screen.titleHint) },
                            onRefreshPrepend = viewModel::pullToRefreshPrepend,
                            onPlayTracks = { tracks, idx -> viewModel.playTracksQueue(tracks, idx) },
                            onPlayNext = viewModel::playNext,
                            onAddToQueue = viewModel::addToQueue,
                            onOpenArtist = viewModel::openArtist
                        )
                    }

                    is MusicScreen.Settings -> {
                        SettingsScreen(
                            prefs = prefs,
                            authState = authState,
                            hasMiniPlayer = showMiniPlayer,
                            onBack = { viewModel.navigateBack() },
                            onOpenAccount = viewModel::openLogin,
                            onSignOut = viewModel::signOut,
                            onUpdateDisplayName = viewModel::updateDisplayName,
                            onSelectSearchSource = viewModel::setSearchSource,
                            onToggleLanguage = viewModel::toggleLanguage,
                            onResetLanguages = viewModel::resetLanguages,
                            onSelectAudioQuality = viewModel::setPreferredAudioQuality,
                            onSelectThemeMode = viewModel::setThemeMode,
                            onNotify = viewModel::showNotice,
                            onRefreshFeed = {
                                viewModel.loadInitialDiscovery(bypassCache = true)
                                viewModel.showNotice("Discovery cache refreshed")
                            },
                            onNotifyError = viewModel::showErrorNotice
                        )
                    }

                    is MusicScreen.Login -> {
                        LoginScreen(
                            authState = authState,
                            hasMiniPlayer = showMiniPlayer,
                            onBack = { viewModel.navigateBack() },
                            onGoogleSignIn = {
                                val intent = Intent(Intent.ACTION_VIEW, viewModel.getGoogleOAuthUri())
                                runCatching { context.startActivity(intent) }
                                    .onFailure { viewModel.reportAuthLaunchFailure(it) }
                            },
                            onSignOut = viewModel::signOut,
                            onDismissError = viewModel::clearAuthMessages
                        )
                    }
                }
            }

            // Bottom Overlay: Offline Status Banner + Persistent Mini-Player Bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                        )
                    )
                    .animateContentSize(animationSpec = SdMotion.intSizeSpring()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(
                    visible = uiState.isOffline,
                    enter = slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeIn(tween(200, easing = SdMotion.EmphasizedDecelerate)),
                    exit = slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeOut(tween(150, easing = SdMotion.EmphasizedAccelerate))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        OfflineStatusBanner(
                            onRetry = offlineRetryAction,
                            modifier = Modifier.widthIn(max = 720.dp)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = showMiniPlayer,
                    enter = slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeIn(tween(220, easing = SdMotion.EmphasizedDecelerate)) +
                        scaleIn(tween(260, easing = SdMotion.EmphasizedDecelerate), initialScale = 0.96f),
                    exit = slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeOut(tween(170, easing = SdMotion.EmphasizedAccelerate))
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        MiniPlayerBar(
                            playerState = playerState,
                            progressStateFlow = viewModel.progressState,
                            onOpenNowPlaying = viewModel::openNowPlaying,
                            onTogglePlayPause = viewModel.playerController::togglePlayPause,
                            onNext = { viewModel.playerController.playNextTrack() },
                            onDismiss = viewModel.playerController::stopAndDismissPlayer,
                            modifier = Modifier.widthIn(max = 720.dp)
                        )
                    }
                }
            }

            // Floating feedback toast/notice pill
            AnimatedVisibility(
                visible = !uiState.noticeMessage.isNullOrBlank(),
                enter = fadeIn(tween(190, easing = SdMotion.EmphasizedDecelerate)) +
                    slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { -it / 2 } +
                    scaleIn(tween(220, easing = SdMotion.EmphasizedDecelerate), initialScale = 0.92f),
                exit = fadeOut(tween(150, easing = SdMotion.EmphasizedAccelerate)) +
                    slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { -it / 2 } +
                    scaleOut(tween(150, easing = SdMotion.EmphasizedAccelerate), targetScale = 0.94f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        )
                    )
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
            ) {
                val isErrorNotice = uiState.noticeIsError
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isErrorNotice) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.inverseSurface,
                    contentColor = if (isErrorNotice) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .testTag("floating_notice_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isErrorNotice) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Error",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = uiState.noticeMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(vertical = 6.dp)
                        )
                        IconButton(
                            onClick = viewModel::dismissNotice,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("floating_notice_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss notification",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
