package com.sdmusic.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sdmusic.app.data.model.MusicTrackMetadataResponse
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.ui.components.AppUpdatePromptHost
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.components.OfflineStatusBanner
import com.sdmusic.app.ui.components.UpdateRestartBanner
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.viewmodel.MusicScreen
import com.sdmusic.app.ui.viewmodel.MusicViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Immutable
private data class NavTransitionState(
    val depth: Int,
    val screen: MusicScreen
)

@Immutable
private data class NavRouterSlice(
    val navDepth: Int,
    val currentScreen: MusicScreen,
    val canNavigateBack: Boolean
)

@Immutable
private data class HomePlayerSlice(
    val activeVideoId: String?,
    val isPlaying: Boolean,
    val trackMetadata: MusicTrackMetadataResponse?,
    val metadataLoading: Boolean
)

@Immutable
private data class DetailPlayerSlice(
    val activeVideoId: String?,
    val isPlaying: Boolean
)

@Immutable
private data class NoticeSlice(
    val message: String?,
    val isError: Boolean
)

@Composable
fun SdMusicApp(viewModel: MusicViewModel) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }

    val navFlow = remember(viewModel) {
        viewModel.uiState
            .map { st ->
                NavRouterSlice(
                    navDepth = st.navStack.size,
                    currentScreen = st.currentScreen,
                    canNavigateBack = st.navStack.size > 1 ||
                        st.submittedQuery.isNotBlank() ||
                        st.isHeaderSearchOpen
                )
            }
            .distinctUntilChanged()
    }
    val navSlice by navFlow.collectAsStateWithLifecycle(
        initialValue = with(viewModel.uiState.value) {
            NavRouterSlice(
                navDepth = navStack.size,
                currentScreen = currentScreen,
                canNavigateBack = navStack.size > 1 ||
                    submittedQuery.isNotBlank() ||
                    isHeaderSearchOpen
            )
        }
    )

    val hasActiveTrackFlow = remember(viewModel) {
        viewModel.playerState
            .map { it.activeTrack != null }
            .distinctUntilChanged()
    }
    val hasActiveTrack by hasActiveTrackFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack != null
    )

    val triggerRestartApp = remember(context, viewModel) {
        {
            val activity = context.findActivity()
            if (activity != null) {
                AppUpdateManager.restartApp(activity)
            } else {
                viewModel.showNotice("Please close and reopen SD MUSIC to apply the update.")
            }
        }
    }

    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var predictiveBackEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val animatedBackProgress by animateFloatAsState(
        targetValue = predictiveBackProgress,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 900f),
        label = "predictive_back_progress"
    )

    PredictiveBackHandler(enabled = navSlice.canNavigateBack) { progressFlow ->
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

    val currentScreen = navSlice.currentScreen
    val showMiniPlayer = hasActiveTrack && currentScreen !is MusicScreen.NowPlaying
    val appBackdropBlurState = rememberBackdropBlurState()
    val appBackgroundColor = MaterialTheme.colorScheme.background
    val navTransitionState = remember(navSlice.navDepth, currentScreen) {
        NavTransitionState(depth = navSlice.navDepth, screen = currentScreen)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = appBackgroundColor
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
                    .then(
                        if (showMiniPlayer) {
                            Modifier.backdropBlurSource(
                                state = appBackdropBlurState,
                                backgroundColor = appBackgroundColor
                            )
                        } else {
                            Modifier
                        }
                    )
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
                    is MusicScreen.Home -> HomeScreenRoute(viewModel = viewModel)
                    is MusicScreen.NowPlaying -> NowPlayingScreenRoute(viewModel = viewModel)
                    is MusicScreen.Album -> AlbumScreenRoute(screen = screen, viewModel = viewModel)
                    is MusicScreen.Artist -> ArtistScreenRoute(screen = screen, viewModel = viewModel)
                    is MusicScreen.Playlist -> PlaylistScreenRoute(screen = screen, viewModel = viewModel)
                    is MusicScreen.Settings -> SettingsScreenRoute(showMiniPlayer = showMiniPlayer, viewModel = viewModel)
                    is MusicScreen.Login -> LoginScreenRoute(showMiniPlayer = showMiniPlayer, viewModel = viewModel)
                }
            }

            // Bottom Overlay: Update Restart Banner + Offline Banner + Persistent Mini-Player Bar
            BottomOverlayHost(
                viewModel = viewModel,
                currentScreen = currentScreen,
                showMiniPlayer = showMiniPlayer,
                appBackdropBlurState = appBackdropBlurState,
                triggerRestartApp = triggerRestartApp,
                modifier = Modifier.align(Alignment.BottomCenter)
            )

            // Floating feedback toast/notice pill
            NoticeOverlayHost(
                viewModel = viewModel,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            UpdatePromptOverlayHost(
                viewModel = viewModel,
                context = context,
                triggerRestartApp = triggerRestartApp
            )
        }
    }
}

@Composable
private fun HomeScreenRoute(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val homePlayerFlow = remember(viewModel) {
        viewModel.playerState
            .map {
                HomePlayerSlice(
                    activeVideoId = it.activeTrack?.videoId,
                    isPlaying = it.isPlaying,
                    trackMetadata = it.trackMetadata,
                    metadataLoading = it.metadataLoading
                )
            }
            .distinctUntilChanged()
    }
    val homePlayer by homePlayerFlow.collectAsStateWithLifecycle(
        initialValue = with(viewModel.playerState.value) {
            HomePlayerSlice(
                activeVideoId = activeTrack?.videoId,
                isPlaying = isPlaying,
                trackMetadata = trackMetadata,
                metadataLoading = metadataLoading
            )
        }
    )

    val onRetryDiscovery = remember(viewModel) { { viewModel.loadInitialDiscovery(bypassCache = true) } }
    val onItemClick = remember(viewModel) {
        { item: com.sdmusic.app.data.model.MusicSearchItem, queue: List<com.sdmusic.app.data.model.MusicSearchItem> ->
            viewModel.handleItemClick(item, queue)
        }
    }

    HomeDiscoverScreen(
        uiState = uiState,
        activeVideoId = homePlayer.activeVideoId,
        isPlaying = homePlayer.isPlaying,
        activeTrackMetadata = homePlayer.trackMetadata,
        activeTrackMetadataLoading = homePlayer.metadataLoading,
        prefs = prefs,
        onOpenSearch = viewModel::openHeaderSearch,
        onCloseSearch = viewModel::closeSearch,
        onSearchQueryChange = viewModel::onSearchQueryChanged,
        onSubmitSearch = viewModel::submitSearch,
        onSelectSearchFilter = viewModel::onSearchFilterSelected,
        onSelectMood = viewModel::selectMood,
        onRefreshPrepend = viewModel::pullToRefreshPrepend,
        onRetryDiscovery = onRetryDiscovery,
        onLoadMore = viewModel::loadMoreRecommendations,
        onItemClick = onItemClick,
        onPlayAllMixes = viewModel::playAllSongMixes,
        onPlayNext = viewModel::playNext,
        onAddToQueue = viewModel::addToQueue,
        onOpenArtist = viewModel::openArtist,
        onOpenAlbum = viewModel::openAlbum,
        onOpenNowPlaying = viewModel::openNowPlaying,
        onOpenSettings = viewModel::openSettings,
        onRetrySpotlightMetadata = viewModel::retrySpotlightMetadata
    )
}

@Composable
private fun NowPlayingScreenRoute(viewModel: MusicViewModel) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val favoritesFlow = remember(viewModel) {
        viewModel.preferences.map { it.favoriteTrackIds }.distinctUntilChanged()
    }
    val favoriteIds by favoritesFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.preferences.value.favoriteTrackIds
    )
    val activeVideoId = playerState.activeTrack?.videoId

    val onToggleFavorite = remember(viewModel) {
        { vid: String, title: String -> viewModel.toggleFavoriteTrack(vid, title) }
    }
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onNext = remember(viewModel) { { viewModel.playerController.playNextTrack() } }
    val onToggleShuffle = remember(viewModel) {
        {
            val nextEnabled = !viewModel.playerState.value.shuffleEnabled
            viewModel.playerController.toggleShuffle()
            viewModel.showNotice(if (nextEnabled) "Shuffle On" else "Shuffle Off")
        }
    }
    val onCycleRepeat = remember(viewModel) {
        {
            val nextMode = when (viewModel.playerState.value.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            viewModel.playerController.cycleRepeatMode()
            viewModel.showNotice(
                when (nextMode) {
                    RepeatMode.OFF -> "Repeat: Off"
                    RepeatMode.ALL -> "Repeat: All"
                    RepeatMode.ONE -> "Repeat: One"
                }
            )
        }
    }
    val onPlayMetadataTrack = remember(viewModel) {
        { item: com.sdmusic.app.data.model.MusicSearchItem, queue: List<com.sdmusic.app.data.model.MusicSearchItem> ->
            viewModel.handleItemClick(item, queue, openPlayerOnPlay = false)
        }
    }

    NowPlayingScreen(
        playerState = playerState,
        progressStateFlow = viewModel.progressState,
        isFavorite = activeVideoId != null && activeVideoId in favoriteIds,
        onToggleFavorite = onToggleFavorite,
        onBack = onBack,
        onSeek = viewModel.playerController::seekTo,
        onTogglePlayPause = viewModel.playerController::togglePlayPause,
        onNext = onNext,
        onPrevious = viewModel.playerController::playPreviousTrack,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeat = onCycleRepeat,
        onSetVolume = viewModel.playerController::setVolume,
        onVolumeChangeFinished = viewModel.playerController::onVolumeChangeFinished,
        onToggleMute = viewModel.playerController::toggleMute,
        onRetry = viewModel.playerController::retryCurrentTrack,
        onDismissError = viewModel.playerController::clearPlaybackError,
        onRetryLyrics = viewModel.playerController::retryLyrics,
        onRetryMetadata = viewModel.playerController::retryMetadata,
        onPlayQueueIndex = viewModel.playerController::playQueueIndex,
        onPlayMetadataTrack = onPlayMetadataTrack,
        onQueueMetadataTrack = viewModel::addToQueue,
        onOpenArtist = viewModel::openArtist,
        onOpenAlbum = viewModel::openAlbum
    )
}

@Composable
private fun AlbumScreenRoute(screen: MusicScreen.Album, viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playerSliceFlow = remember(viewModel) {
        viewModel.playerState
            .map { DetailPlayerSlice(it.activeTrack?.videoId, it.isPlaying) }
            .distinctUntilChanged()
    }
    val playerSlice by playerSliceFlow.collectAsStateWithLifecycle(
        initialValue = DetailPlayerSlice(
            viewModel.playerState.value.activeTrack?.videoId,
            viewModel.playerState.value.isPlaying
        )
    )
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.browseId, screen.titleHint) {
        { viewModel.openAlbum(screen.browseId, screen.titleHint) }
    }
    val onPlayTracks = remember(viewModel) {
        { tracks: List<com.sdmusic.app.data.model.QueueTrack>, idx: Int ->
            viewModel.playTracksQueue(tracks, idx)
        }
    }

    AlbumDetailScreen(
        titleHint = screen.titleHint,
        albumDetails = uiState.albumDetails,
        isLoading = uiState.albumLoading,
        error = uiState.albumError,
        activeVideoId = playerSlice.activeVideoId,
        isPlaying = playerSlice.isPlaying,
        onBack = onBack,
        onRetry = onRetry,
        onPlayTracks = onPlayTracks,
        onPlayNext = viewModel::playNext,
        onAddToQueue = viewModel::addToQueue,
        onOpenArtist = viewModel::openArtist
    )
}

@Composable
private fun ArtistScreenRoute(screen: MusicScreen.Artist, viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeVideoFlow = remember(viewModel) {
        viewModel.playerState.map { it.activeTrack?.videoId }.distinctUntilChanged()
    }
    val activeVideoId by activeVideoFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack?.videoId
    )
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.browseId, screen.nameHint) {
        { viewModel.openArtist(screen.browseId, screen.nameHint) }
    }
    val onItemClick = remember(viewModel) {
        { item: com.sdmusic.app.data.model.MusicSearchItem, queue: List<com.sdmusic.app.data.model.MusicSearchItem> ->
            viewModel.handleItemClick(item, queue)
        }
    }
    val onPlayTopSongs = remember(viewModel) {
        { tracks: List<com.sdmusic.app.data.model.QueueTrack> -> viewModel.playTracksQueue(tracks, 0) }
    }

    ArtistDetailScreen(
        nameHint = screen.nameHint,
        artistDetails = uiState.artistDetails,
        isLoading = uiState.artistLoading,
        error = uiState.artistError,
        activeVideoId = activeVideoId,
        onBack = onBack,
        onRetry = onRetry,
        onItemClick = onItemClick,
        onPlayTopSongs = onPlayTopSongs,
        onPlayNext = viewModel::playNext,
        onAddToQueue = viewModel::addToQueue,
        onOpenAlbum = viewModel::openAlbum,
        onOpenArtist = viewModel::openArtist
    )
}

@Composable
private fun PlaylistScreenRoute(screen: MusicScreen.Playlist, viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeVideoFlow = remember(viewModel) {
        viewModel.playerState.map { it.activeTrack?.videoId }.distinctUntilChanged()
    }
    val activeVideoId by activeVideoFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack?.videoId
    )
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.playlistId, screen.titleHint) {
        { viewModel.openPlaylist(screen.playlistId, screen.titleHint) }
    }
    val onPlayTracks = remember(viewModel) {
        { tracks: List<com.sdmusic.app.data.model.QueueTrack>, idx: Int ->
            viewModel.playTracksQueue(tracks, idx)
        }
    }

    PlaylistDetailScreen(
        titleHint = screen.titleHint,
        playlistDetails = uiState.playlistDetails,
        isLoading = uiState.playlistLoading,
        isPullRefreshing = uiState.isPullRefreshing,
        error = uiState.playlistError,
        activeVideoId = activeVideoId,
        onBack = onBack,
        onRetry = onRetry,
        onRefreshPrepend = viewModel::pullToRefreshPrepend,
        onPlayTracks = onPlayTracks,
        onPlayNext = viewModel::playNext,
        onAddToQueue = viewModel::addToQueue,
        onOpenArtist = viewModel::openArtist
    )
}

@Composable
private fun SettingsScreenRoute(showMiniPlayer: Boolean, viewModel: MusicViewModel) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onCheckForUpdates = remember(viewModel) {
        {
            when (viewModel.updateState.value.status) {
                is AppUpdateStatus.Available,
                is AppUpdateStatus.ReadyToRestart -> viewModel.showPendingUpdatePrompt()
                else -> viewModel.checkForAppUpdate(isManual = true)
            }
        }
    }
    val onRefreshFeed = remember(viewModel) {
        {
            viewModel.loadInitialDiscovery(bypassCache = true)
            viewModel.showNotice("Discovery cache refreshed")
        }
    }

    SettingsScreen(
        prefs = prefs,
        authState = authState,
        updateState = updateState,
        hasMiniPlayer = showMiniPlayer,
        onBack = onBack,
        onOpenAccount = viewModel::openLogin,
        onSignOut = viewModel::signOut,
        onUpdateDisplayName = viewModel::updateDisplayName,
        onSelectSearchSource = viewModel::setSearchSource,
        onToggleLanguage = viewModel::toggleLanguage,
        onResetLanguages = viewModel::resetLanguages,
        onSelectThemeMode = viewModel::setThemeMode,
        onCheckForUpdates = onCheckForUpdates,
        onNotify = viewModel::showNotice,
        onRefreshFeed = onRefreshFeed,
        onNotifyError = viewModel::showErrorNotice
    )
}

@Composable
private fun LoginScreenRoute(showMiniPlayer: Boolean, viewModel: MusicViewModel) {
    val context = LocalContext.current
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onGoogleSignIn = remember(context, viewModel) {
        {
            val intent = Intent(Intent.ACTION_VIEW, viewModel.getGoogleOAuthUri())
            runCatching { context.startActivity(intent) }
                .onFailure { viewModel.reportAuthLaunchFailure(it) }
            Unit
        }
    }

    LoginScreen(
        authState = authState,
        hasMiniPlayer = showMiniPlayer,
        onBack = onBack,
        onGoogleSignIn = onGoogleSignIn,
        onSignOut = viewModel::signOut,
        onDismissError = viewModel::clearAuthMessages
    )
}

@Composable
private fun BottomOverlayHost(
    viewModel: MusicViewModel,
    currentScreen: MusicScreen,
    showMiniPlayer: Boolean,
    appBackdropBlurState: BackdropBlurState,
    triggerRestartApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val isOfflineFlow = remember(viewModel) {
        viewModel.uiState.map { it.isOffline }.distinctUntilChanged()
    }
    val isOffline by isOfflineFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.uiState.value.isOffline
    )

    val offlineRetryAction: (() -> Unit)? = remember(viewModel, currentScreen) {
        when (currentScreen) {
            is MusicScreen.Home -> {
                {
                    val q = viewModel.uiState.value.submittedQuery
                    if (q.isNotBlank()) viewModel.submitSearch(q)
                    else viewModel.loadInitialDiscovery(bypassCache = true)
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
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                )
            )
            .animateContentSize(animationSpec = SdMotion.intSizeSpring()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val pendingRestart = updateState.status as? AppUpdateStatus.ReadyToRestart
        AnimatedVisibility(
            visible = pendingRestart != null && !updateState.showRestartDialog,
            enter = slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                fadeIn(tween(200, easing = SdMotion.EmphasizedDecelerate)),
            exit = slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                fadeOut(tween(150, easing = SdMotion.EmphasizedAccelerate))
        ) {
            if (pendingRestart != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    UpdateRestartBanner(
                        versionName = pendingRestart.manifest.versionName,
                        onRestartApp = triggerRestartApp,
                        modifier = Modifier.widthIn(max = 720.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = isOffline,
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
            MiniPlayerOverlaySlot(
                viewModel = viewModel,
                appBackdropBlurState = appBackdropBlurState
            )
        }
    }
}

@Composable
private fun MiniPlayerOverlaySlot(
    viewModel: MusicViewModel,
    appBackdropBlurState: BackdropBlurState
) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val onNext = remember(viewModel) { { viewModel.playerController.playNextTrack() } }
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        MiniPlayerBar(
            playerState = playerState,
            progressStateFlow = viewModel.progressState,
            onOpenNowPlaying = viewModel::openNowPlaying,
            onTogglePlayPause = viewModel.playerController::togglePlayPause,
            onNext = onNext,
            onDismiss = viewModel.playerController::stopAndDismissPlayer,
            backdropBlurState = appBackdropBlurState,
            modifier = Modifier.widthIn(max = 720.dp)
        )
    }
}

@Composable
private fun NoticeOverlayHost(
    viewModel: MusicViewModel,
    modifier: Modifier = Modifier
) {
    val noticeFlow = remember(viewModel) {
        viewModel.uiState
            .map { NoticeSlice(it.noticeMessage, it.noticeIsError) }
            .distinctUntilChanged()
    }
    val notice by noticeFlow.collectAsStateWithLifecycle(
        initialValue = NoticeSlice(
            viewModel.uiState.value.noticeMessage,
            viewModel.uiState.value.noticeIsError
        )
    )

    AnimatedVisibility(
        visible = !notice.message.isNullOrBlank(),
        enter = fadeIn(tween(190, easing = SdMotion.EmphasizedDecelerate)) +
            slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { -it / 2 } +
            scaleIn(tween(220, easing = SdMotion.EmphasizedDecelerate), initialScale = 0.92f),
        exit = fadeOut(tween(150, easing = SdMotion.EmphasizedAccelerate)) +
            slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { -it / 2 } +
            scaleOut(tween(150, easing = SdMotion.EmphasizedAccelerate), targetScale = 0.94f),
        modifier = modifier
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                )
            )
            .padding(top = 64.dp, start = 16.dp, end = 16.dp)
    ) {
        val isErrorNotice = notice.isError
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
                    text = notice.message.orEmpty(),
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

@Composable
private fun UpdatePromptOverlayHost(
    viewModel: MusicViewModel,
    context: Context,
    triggerRestartApp: () -> Unit
) {
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val onStartUpdate = remember(context, viewModel) {
        { manifest: com.sdmusic.app.data.update.AppVersionManifest ->
            val safeUrl = manifest.updateUrl?.let { AppUpdateManager.validateSafeHttpsUrl(it) }
            if (safeUrl != null) {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                runCatching { context.startActivity(intent) }
                    .onFailure {
                        viewModel.showErrorNotice("No browser available to open the update link.")
                    }
            }
            viewModel.markAppUpdateApplied(manifest)
        }
    }

    AppUpdatePromptHost(
        updateState = updateState,
        onStartUpdate = onStartUpdate,
        onDismissUpdate = viewModel::dismissUpdateDialog,
        onRestartApp = triggerRestartApp,
        onDismissRestart = viewModel::dismissRestartDialog
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
