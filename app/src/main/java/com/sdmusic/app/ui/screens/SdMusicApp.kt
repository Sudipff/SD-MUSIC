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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.data.update.AppUpdateStatus
import com.sdmusic.app.ui.components.AddToPlaylistBottomSheet
import com.sdmusic.app.ui.components.AppUpdatePromptHost
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.CreatePlaylistDialog
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.LiquidNavigationRail
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.components.TrackOptionsBottomSheet
import com.sdmusic.app.ui.components.UpdateRestartBanner
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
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
                        st.currentScreen !is MusicScreen.Home ||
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
                    currentScreen !is MusicScreen.Home ||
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

    val isPlayingFlow = remember(viewModel) {
        viewModel.playerState
            .map { it.isPlaying }
            .distinctUntilChanged()
    }
    val isPlaying by isPlayingFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.isPlaying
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

    val lifecycleOwner = LocalLifecycleOwner.current
    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var predictiveBackEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val animatedBackProgress by animateFloatAsState(
        targetValue = predictiveBackProgress,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 900f),
        label = "predictive_back_progress"
    )

    LaunchedEffect(navSlice.canNavigateBack) {
        if (!navSlice.canNavigateBack) {
            predictiveBackProgress = 0f
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                predictiveBackProgress = 0f
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    PredictiveBackHandler(enabled = navSlice.canNavigateBack) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                predictiveBackProgress = backEvent.progress.coerceIn(0f, 1f)
                predictiveBackEdge = backEvent.swipeEdge
            }
            predictiveBackProgress = 0f
            if (!viewModel.navigateBack()) {
                viewModel.openHomeTab()
            }
        } catch (e: CancellationException) {
            predictiveBackProgress = 0f
            throw e
        }
    }

    val currentScreen = navSlice.currentScreen
    LaunchedEffect(currentScreen, hasActiveTrack) {
        if (currentScreen is MusicScreen.NowPlaying && !hasActiveTrack) {
            if (!viewModel.navigateBack()) {
                viewModel.openHomeTab()
            }
        }
    }
    val showBottomChrome = currentScreen !is MusicScreen.NowPlaying &&
        currentScreen !is MusicScreen.ListenTogether
    val showMiniPlayer = hasActiveTrack && showBottomChrome
    val appBackdropBlurState = rememberBackdropBlurState()
    val appBackgroundColor = MaterialTheme.colorScheme.background
    val navTransitionState = remember(navSlice.navDepth, currentScreen) {
        NavTransitionState(depth = navSlice.navDepth, screen = currentScreen)
    }

    var isBottomNavHiddenByScroll by remember { mutableStateOf(false) }
    LaunchedEffect(currentScreen, isPlaying) {
        if (!isPlaying) {
            isBottomNavHiddenByScroll = false
        }
    }

    val hideThresholdPx = with(density) { 26.dp.toPx() }
    val showThresholdPx = with(density) { 18.dp.toPx() }
    val bottomChromeScrollConnection = remember(showBottomChrome, isPlaying, hideThresholdPx, showThresholdPx) {
        var accumulatedDy = 0f
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!showBottomChrome || !isPlaying) return Offset.Zero
                val dy = consumed.y
                val validInput = source == NestedScrollSource.UserInput ||
                    (source == NestedScrollSource.SideEffect && abs(dy) > 2.5f)
                if (!validInput) return Offset.Zero

                if (dy < -0.5f) {
                    accumulatedDy = if (accumulatedDy > 0f) dy else accumulatedDy + dy
                    if (accumulatedDy < -hideThresholdPx) {
                        isBottomNavHiddenByScroll = true
                        accumulatedDy = 0f
                    }
                } else if (dy > 0.5f || (source == NestedScrollSource.UserInput && available.y > 6f)) {
                    val delta = if (dy > 0.5f) dy else available.y
                    accumulatedDy = if (accumulatedDy < 0f) delta else accumulatedDy + delta
                    if (accumulatedDy > showThresholdPx) {
                        isBottomNavHiddenByScroll = false
                        accumulatedDy = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = appBackgroundColor
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().clipToBounds()) {
            val responsive = remember(maxWidth, maxHeight) {
                calculateResponsiveSpec(maxWidth, maxHeight)
            }
            val isLandscapeCompact = responsive.isLandscapeCompactPhone
            val useNavRail = responsive.useNavigationRail && showBottomChrome
            val activeBottomTab = when (currentScreen) {
                is MusicScreen.Mix -> BottomNavTab.MIX
                is MusicScreen.Library -> BottomNavTab.LIBRARY
                is MusicScreen.Search -> BottomNavTab.SEARCH
                else -> BottomNavTab.HOME
            }
            val backTranslationPx = with(density) { 32.dp.toPx() }
            val backCornerPx = with(density) { 24.dp.toPx() }

            CompositionLocalProvider(LocalUseNavigationRail provides useNavRail) {
                Row(modifier = Modifier.fillMaxSize()) {
                    AnimatedVisibility(
                        visible = useNavRail,
                        enter = fadeIn(tween(200)) + slideInHorizontally(tween(240, easing = SdMotion.EmphasizedDecelerate)) { -it / 2 },
                        exit = fadeOut(tween(150)) + slideOutHorizontally(tween(180, easing = SdMotion.EmphasizedAccelerate)) { -it / 2 }
                    ) {
                        LiquidNavigationRail(
                            activeTab = activeBottomTab,
                            onSelectHome = viewModel::openHomeTab,
                            onSelectMix = viewModel::openMixTab,
                            onSelectLibrary = viewModel::openLibraryTab,
                            onSelectSearch = viewModel::openSearchScreen
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (useNavRail) {
                                    Modifier.consumeWindowInsets(
                                        WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clipToBounds()
                    ) {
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

                                fun tabOrder(screen: MusicScreen): Int? = when (screen) {
                                    is MusicScreen.Home -> 0
                                    is MusicScreen.Mix -> 1
                                    is MusicScreen.Library -> 2
                                    is MusicScreen.Search -> 3
                                    else -> null
                                }
                                val fromTab = tabOrder(initialState.screen)
                                val toTab = tabOrder(targetState.screen)
                                val isTabSwitch = fromTab != null && toTab != null && fromTab != toTab

                                when {
                                    enteringPlayer -> SdMotion.modalPlayerEnterTransition(reducedMotion)
                                    exitingPlayer -> SdMotion.modalPlayerExitTransition(reducedMotion)
                                    isTabSwitch && !reducedMotion -> {
                                        val dir = if (toTab!! > fromTab!!) 1 else -1
                                        (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                                            slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { w -> (w * 0.08f * dir).toInt() } +
                                            scaleIn(tween(260, easing = FastOutSlowInEasing), initialScale = 0.985f)) togetherWith
                                            (fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                                slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { w -> (-w * 0.06f * dir).toInt() } +
                                                scaleOut(tween(200, easing = FastOutSlowInEasing), targetScale = 0.985f))
                                    }
                                    targetState.depth > initialState.depth -> SdMotion.screenPushTransition(reducedMotion)
                                    targetState.depth < initialState.depth -> SdMotion.screenPopTransition(reducedMotion)
                                    else -> SdMotion.contentCrossfade(reducedMotion)
                                }
                            },
                            label = "sd_music_screen_router",
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(bottomChromeScrollConnection)
                                .then(
                                    if (showBottomChrome) {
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
                                is MusicScreen.Mix -> MixScreenRoute(viewModel = viewModel)
                                is MusicScreen.Library -> LibraryScreenRoute(viewModel = viewModel)
                                is MusicScreen.Search -> SearchScreenRoute(viewModel = viewModel)
                                is MusicScreen.NowPlaying -> NowPlayingScreenRoute(viewModel = viewModel)
                                is MusicScreen.Album -> AlbumScreenRoute(screen = screen, viewModel = viewModel)
                                is MusicScreen.Artist -> ArtistScreenRoute(screen = screen, viewModel = viewModel)
                                is MusicScreen.Playlist -> PlaylistScreenRoute(screen = screen, viewModel = viewModel)
                                is MusicScreen.Settings -> SettingsScreenRoute(showMiniPlayer = showMiniPlayer, viewModel = viewModel)
                                is MusicScreen.Login -> LoginScreenRoute(showMiniPlayer = showMiniPlayer, viewModel = viewModel)
                                is MusicScreen.ListenTogether -> ListenTogetherScreenRoute(viewModel = viewModel)
                            }
                        }

                        // Bottom Overlay: Update/Offline Banners + Floating Liquid Glass Mini-Player (+ Bottom Nav when rail is hidden)
                        BottomOverlayHost(
                            viewModel = viewModel,
                            currentScreen = currentScreen,
                            hasActiveTrack = hasActiveTrack,
                            showBottomChrome = showBottomChrome,
                            isBottomNavHiddenByScroll = isBottomNavHiddenByScroll,
                            isLandscapeCompact = isLandscapeCompact,
                            useNavRail = useNavRail,
                            appBackdropBlurState = appBackdropBlurState,
                            triggerRestartApp = triggerRestartApp,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )

                        // Floating feedback toast/notice pill
                        NoticeOverlayHost(
                            viewModel = viewModel,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                }
            }

            // Global 14-option Track Action Sheet, Add-to-Playlist Picker, and Create Playlist Dialog
            TrackOverlaysHost(viewModel = viewModel)

            UpdatePromptOverlayHost(
                viewModel = viewModel,
                context = context,
                triggerRestartApp = triggerRestartApp
            )

            ListenTogetherGuestLockDialogHost(viewModel = viewModel)
        }
    }
}

@Immutable
private data class HomePlayerSlice(
    val activeVideoId: String?,
    val isPlaying: Boolean,
    val trackMetadata: com.sdmusic.app.data.model.MusicTrackMetadataResponse?,
    val metadataLoading: Boolean
)

@Composable
private fun HomeScreenRoute(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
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

    val context = LocalContext.current
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.checkForAppUpdateOnHome()
    }

    val onRetryDiscovery = remember(viewModel) { { viewModel.loadInitialDiscovery(bypassCache = true) } }
    val onItemClick = remember(viewModel) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(item, queue)
        }
    }
    HomeDiscoverScreen(
        uiState = uiState,
        libraryState = libraryState,
        authUser = authState.user,
        activeVideoId = homePlayer.activeVideoId,
        isPlaying = homePlayer.isPlaying,
        activeTrackMetadata = homePlayer.trackMetadata,
        activeTrackMetadataLoading = homePlayer.metadataLoading,
        prefs = prefs,
        onSelectMood = viewModel::selectMood,
        onRefreshPrepend = viewModel::pullToRefreshPrepend,
        onRetryDiscovery = onRetryDiscovery,
        onLoadMore = viewModel::loadMoreRecommendations,
        onLoadMoreSpotlight = viewModel::loadMoreSpotlightTracks,
        onItemClick = onItemClick,
        onPlayAllMixes = viewModel::playAllSongMixes,
        onAddToQueue = viewModel::addToQueue,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onOpenArtist = viewModel::openArtist,
        onOpenAlbum = viewModel::openAlbum,
        onOpenAccount = viewModel::openLogin,
        onOpenListenTogether = viewModel::openListenTogether,
        onOpenSettings = viewModel::openSettings,
        onRetrySpotlightMetadata = viewModel::retrySpotlightMetadata,
        onUpdateHomeScroll = viewModel::updateHomeScroll,
        updateState = updateState,
        onInstallReadyUpdate = { viewModel.installReadyAppUpdate(context) },
        onOpenUpdateProgress = viewModel::openAppUpdateDownloadProgress,
        onDismissUpdateBanner = viewModel::dismissHomeInstallBanner
    )
}

@Composable
private fun MixScreenRoute(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val activeVideoFlow = remember(viewModel) {
        viewModel.playerState.map { it.activeTrack?.videoId }.distinctUntilChanged()
    }
    val activeVideoId by activeVideoFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack?.videoId
    )
    val onItemClick = remember(viewModel) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(item, queue)
        }
    }
    val onCreatePlaylist = remember(viewModel) { { viewModel.setCreatePlaylistDialogOpen(true) } }

    MixScreen(
        uiState = uiState,
        libraryState = libraryState,
        activeVideoId = activeVideoId,
        hasActiveTrack = activeVideoId != null,
        onSelectMoodMix = { moodId ->
            viewModel.selectMood(moodId)
            viewModel.openHomeTab()
        },
        onPlayAllMixes = viewModel::playAllSongMixes,
        onItemClick = onItemClick,
        onStartRadio = viewModel::startRadioFromTrack,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onCreatePlaylist = onCreatePlaylist,
        onOpenSettings = viewModel::openSettings
    )
}

@Composable
private fun LibraryScreenRoute(viewModel: MusicViewModel) {
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val failedVideoIdsFlow = remember(viewModel) {
        viewModel.uiState.map { it.failedVideoIds }.distinctUntilChanged()
    }
    val failedVideoIds by failedVideoIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.uiState.value.failedVideoIds
    )
    val activeVideoFlow = remember(viewModel) {
        viewModel.playerState.map { it.activeTrack?.videoId }.distinctUntilChanged()
    }
    val activeVideoId by activeVideoFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack?.videoId
    )
    val onPlayTracks = remember(viewModel) {
        { tracks: List<QueueTrack>, idx: Int -> viewModel.playTracksQueue(tracks, idx) }
    }
    val onCreatePlaylist = remember(viewModel) {
        { name: String -> viewModel.createPlaylist(name, null) }
    }

    LibraryScreen(
        libraryState = libraryState,
        downloadProgress = downloadProgress,
        authState = authState,
        activeVideoId = activeVideoId,
        hasActiveTrack = activeVideoId != null,
        failedVideoIds = failedVideoIds,
        onPlayTracks = onPlayTracks,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onCreatePlaylist = onCreatePlaylist,
        onRenamePlaylist = viewModel::renamePlaylist,
        onDeletePlaylist = viewModel::deletePlaylist,
        onRemoveFromPlaylist = viewModel::removeTrackFromPlaylist,
        onDeleteDownload = viewModel::downloadOrDeleteTrack,
        onUndoDislike = viewModel::toggleDislikeTrack,
        onClearHistory = viewModel::clearHistory,
        onSyncNow = viewModel::syncLibraryWithCloud,
        onOpenSettings = viewModel::openSettings
    )
}

@Composable
private fun SearchScreenRoute(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val activeVideoFlow = remember(viewModel) {
        viewModel.playerState.map { it.activeTrack?.videoId }.distinctUntilChanged()
    }
    val activeVideoId by activeVideoFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack?.videoId
    )
    val onBack = remember(viewModel) {
        {
            if (!viewModel.navigateBack()) {
                viewModel.openHomeTab()
            }
        }
    }
    val onItemClick = remember(viewModel) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(item, queue)
        }
    }

    SearchScreen(
        uiState = uiState,
        prefs = prefs,
        activeVideoId = activeVideoId,
        hasActiveTrack = activeVideoId != null,
        onBack = onBack,
        onQueryChange = viewModel::onSearchQueryChanged,
        onSubmitSearch = viewModel::submitSearch,
        onSelectFilter = viewModel::onSearchFilterSelected,
        onLoadMore = viewModel::loadMoreSearchResults,
        onItemClick = onItemClick,
        onOpenTrackMenu = viewModel::openTrackMenu
    )
}

@Composable
private fun NowPlayingScreenRoute(viewModel: MusicViewModel) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val likedIdsFlow = remember(viewModel) {
        viewModel.libraryState.map { it.likedIds }.distinctUntilChanged()
    }
    val likedIds by likedIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.libraryState.value.likedIds
    )
    val offlineIdsFlow = remember(viewModel) {
        viewModel.libraryState.map { it.offlineIds }.distinctUntilChanged()
    }
    val offlineIds by offlineIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.libraryState.value.offlineIds
    )
    val failedIdsFlow = remember(viewModel) {
        viewModel.uiState.map { it.failedVideoIds }.distinctUntilChanged()
    }
    val failedIds by failedIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.uiState.value.failedVideoIds
    )
    val excludedVideoIds = remember(failedIds, offlineIds) { failedIds - offlineIds }
    val activeVideoId = playerState.activeTrack?.videoId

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
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(item, queue, openPlayerOnPlay = false)
        }
    }

    NowPlayingScreen(
        playerState = playerState,
        progressStateFlow = viewModel.progressState,
        prefs = prefs,
        isLiked = activeVideoId != null && activeVideoId in likedIds,
        excludedVideoIds = excludedVideoIds,
        onToggleLike = viewModel::toggleLikeTrack,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onOpenAddToPlaylist = viewModel::openPlaylistPicker,
        onBack = onBack,
        onSeek = viewModel.playerController::seekTo,
        onTogglePlayPause = viewModel.playerController::togglePlayPause,
        onNext = onNext,
        onPrevious = viewModel.playerController::playPreviousTrack,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeat = onCycleRepeat,
        onToggleEndlessQueue = viewModel::setEndlessQueue,
        onSetVolume = viewModel.playerController::setVolume,
        onVolumeChangeFinished = viewModel.playerController::onVolumeChangeFinished,
        onToggleMute = viewModel.playerController::toggleMute,
        onRetry = viewModel.playerController::retryCurrentTrack,
        onDismissError = viewModel.playerController::clearPlaybackError,
        onRetryLyrics = viewModel::retryLyricsForCurrentTrack,
        onRetryMetadata = viewModel.playerController::retryMetadata,
        onAdjustLyricsOffset = viewModel.playerController::adjustLyricsOffsetMs,
        onResetLyricsOffset = viewModel.playerController::resetLyricsOffset,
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
    val offlineIdsFlow = remember(viewModel) {
        viewModel.libraryState.map { it.offlineIds }.distinctUntilChanged()
    }
    val offlineIds by offlineIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.libraryState.value.offlineIds
    )
    val excludedVideoIds = remember(uiState.failedVideoIds, offlineIds) {
        uiState.failedVideoIds - offlineIds
    }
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
        { viewModel.openAlbum(screen.browseId, screen.titleHint, forceRefresh = true) }
    }
    val onPlayTracks = remember(viewModel) {
        { tracks: List<QueueTrack>, idx: Int -> viewModel.playTracksQueue(tracks, idx) }
    }

    AlbumDetailScreen(
        titleHint = screen.titleHint,
        albumDetails = uiState.albumDetails,
        isLoading = uiState.albumLoading,
        error = uiState.albumError,
        activeVideoId = playerSlice.activeVideoId,
        isPlaying = playerSlice.isPlaying,
        excludedVideoIds = excludedVideoIds,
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
    val offlineIdsFlow = remember(viewModel) {
        viewModel.libraryState.map { it.offlineIds }.distinctUntilChanged()
    }
    val offlineIds by offlineIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.libraryState.value.offlineIds
    )
    val excludedVideoIds = remember(uiState.failedVideoIds, offlineIds) {
        uiState.failedVideoIds - offlineIds
    }
    val activeVideoFlow = remember(viewModel) {
        viewModel.playerState.map { it.activeTrack?.videoId }.distinctUntilChanged()
    }
    val activeVideoId by activeVideoFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack?.videoId
    )
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.browseId, screen.nameHint) {
        { viewModel.openArtist(screen.browseId, screen.nameHint, forceRefresh = true) }
    }
    val onItemClick = remember(viewModel) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(item, queue)
        }
    }
    val onPlayTopSongs = remember(viewModel) {
        { tracks: List<QueueTrack> -> viewModel.playTracksQueue(tracks, 0) }
    }

    ArtistDetailScreen(
        nameHint = screen.nameHint,
        artistDetails = uiState.artistDetails,
        isLoading = uiState.artistLoading,
        error = uiState.artistError,
        activeVideoId = activeVideoId,
        excludedVideoIds = excludedVideoIds,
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
    val offlineIdsFlow = remember(viewModel) {
        viewModel.libraryState.map { it.offlineIds }.distinctUntilChanged()
    }
    val offlineIds by offlineIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.libraryState.value.offlineIds
    )
    val excludedVideoIds = remember(uiState.failedVideoIds, offlineIds) {
        uiState.failedVideoIds - offlineIds
    }
    val activeVideoFlow = remember(viewModel) {
        viewModel.playerState.map { it.activeTrack?.videoId }.distinctUntilChanged()
    }
    val activeVideoId by activeVideoFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.playerState.value.activeTrack?.videoId
    )
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.playlistId, screen.titleHint) {
        { viewModel.openPlaylist(screen.playlistId, screen.titleHint, forceRefresh = true) }
    }
    val onPlayTracks = remember(viewModel) {
        { tracks: List<QueueTrack>, idx: Int -> viewModel.playTracksQueue(tracks, idx) }
    }

    PlaylistDetailScreen(
        titleHint = screen.titleHint,
        playlistDetails = uiState.playlistDetails,
        isLoading = uiState.playlistLoading,
        isPullRefreshing = uiState.isPullRefreshing,
        error = uiState.playlistError,
        activeVideoId = activeVideoId,
        excludedVideoIds = excludedVideoIds,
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
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val storageCacheState by viewModel.storageCacheState.collectAsStateWithLifecycle()
    val audioSessionId by remember(viewModel) {
        viewModel.playerState.map { it.audioSessionId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = 0)

    LaunchedEffect(Unit) {
        viewModel.refreshStorageCacheStats(context)
    }

    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onCheckForUpdates = remember(viewModel) {
        {
            when (viewModel.updateState.value.status) {
                is AppUpdateStatus.Available,
                is AppUpdateStatus.Downloading,
                is AppUpdateStatus.ReadyToInstall,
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
        libraryState = libraryState,
        updateState = updateState,
        storageCacheState = storageCacheState,
        hasMiniPlayer = showMiniPlayer,
        onBack = onBack,
        onOpenAccount = viewModel::openLogin,
        onSignOut = viewModel::signOut,
        onUpdateDisplayName = viewModel::updateDisplayName,
        onSyncLibraryNow = viewModel::syncLibraryWithCloud,
        onSelectSearchSource = viewModel::setSearchSource,
        onToggleLanguage = viewModel::toggleLanguage,
        onResetLanguages = viewModel::resetLanguages,
        onSelectThemeMode = viewModel::setThemeMode,
        onSetLiquidGlassIntensity = viewModel::setLiquidGlassIntensity,
        onSetLiquidGlassOpacity = viewModel::setLiquidGlassOpacity,
        onSelectNowPlayingStyle = viewModel::setNowPlayingStyle,
        onSelectAppIconStyle = viewModel::setAppIconStyle,
        onSelectLyricsStyle = viewModel::setLyricsStyle,
        onSetAnimatedLyricsBackground = viewModel::setAnimatedLyricsBackground,
        onSetPulseToTheBeat = viewModel::setPulseToTheBeat,
        onSetEndlessQueue = viewModel::setEndlessQueue,
        onSetKeepPlaybackWhenAppClosed = viewModel::setKeepPlaybackWhenAppClosed,
        onSetAutoSaveSongsEnabled = viewModel::setAutoSaveSongsEnabled,
        onSetAutoSaveSongsMode = viewModel::setAutoSaveSongsMode,
        onSelectAudioQuality = viewModel::setPreferredAudioQuality,
        onSelectLyricsProvider = viewModel::setMainLyricsProvider,
        onCheckForUpdates = onCheckForUpdates,
        onRefreshFeed = onRefreshFeed,
        onRefreshCacheStats = { viewModel.refreshStorageCacheStats(context) },
        onClearAudioCache = { viewModel.clearAudioCache(context) },
        onClearImageCache = { viewModel.clearImageCache(context) },
        onClearDiscoveryCache = { viewModel.clearDiscoveryCache(context) },
        onClearNetworkCache = { viewModel.clearNetworkCache(context) },
        onClearAllCaches = { viewModel.clearAllCaches(context) },
        audioSessionId = audioSessionId,
        onEqualizerUnavailable = viewModel::showErrorNotice
    )
}

@Composable
private fun LoginScreenRoute(showMiniPlayer: Boolean, viewModel: MusicViewModel) {
    val context = LocalContext.current
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onGoogleSignIn = remember(context, viewModel) {
        {
            viewModel.signInWithGoogle(context)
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
private fun ListenTogetherScreenRoute(viewModel: MusicViewModel) {
    val context = LocalContext.current
    val listenState by viewModel.listenTogetherState.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val progressState by viewModel.progressState.collectAsStateWithLifecycle()

    val onBack: () -> Unit = remember(viewModel) {
        {
            if (!viewModel.navigateBack()) {
                viewModel.openHomeTab()
            }
        }
    }
    val onBrowseMusic: () -> Unit = remember(viewModel) {
        {
            viewModel.openHomeTab()
        }
    }

    ListenTogetherScreen(
        uiState = listenState,
        authState = authState,
        playerState = playerState,
        progressState = progressState,
        hasMiniPlayer = false,
        onBack = onBack,
        onConnect = {
            if (authState.user != null && authState.user!!.id.isNotBlank()) {
                viewModel.openLogin()
            } else {
                viewModel.connectListenTogetherAccount(context)
            }
        },
        onDisplayNameChange = viewModel::updateListenTogetherDisplayName,
        onJoinCodeChange = viewModel::updateListenTogetherJoinCode,
        onCreateRoom = { viewModel.createListenTogetherRoom(context) },
        onJoinRoom = { viewModel.joinListenTogetherRoom(context) },
        onLeaveRoom = { viewModel.leaveListenTogetherRoom() },
        onOpenQrScanner = { viewModel.setQrScannerOpen(true) },
        onDismissQrScanner = { viewModel.setQrScannerOpen(false) },
        onQrCodeScanned = viewModel::onQrCodeScanned,
        onTogglePlayPause = viewModel.playerController::togglePlayPause,
        onNextTrack = { viewModel.playerController.playNextTrack() },
        onPreviousTrack = viewModel.playerController::playPreviousTrack,
        onSeekToSeconds = viewModel.playerController::seekTo,
        onResyncGuest = viewModel::resyncListenTogetherGuest,
        onPauseGuestSync = viewModel::pauseListenTogetherGuestSync,
        onResumeGuestSync = viewModel::resumeListenTogetherGuestSync,
        onRemoveParticipant = viewModel::removeListenTogetherParticipant,
        onOpenNowPlaying = viewModel::openNowPlaying,
        onBrowseMusic = onBrowseMusic,
        onCopyCodeNotice = viewModel::showNotice
    )
}

@Composable
private fun BottomOverlayHost(
    viewModel: MusicViewModel,
    currentScreen: MusicScreen,
    hasActiveTrack: Boolean,
    showBottomChrome: Boolean,
    isBottomNavHiddenByScroll: Boolean,
    isLandscapeCompact: Boolean,
    useNavRail: Boolean,
    appBackdropBlurState: BackdropBlurState,
    triggerRestartApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val hideForKeyboard = if (currentScreen is MusicScreen.Search) {
        WindowInsets.ime.getBottom(density) > 0
    } else {
        false
    }
    val showBottomNav = showBottomChrome && !hideForKeyboard && !useNavRail
    val showMiniPlayer = hasActiveTrack && showBottomChrome && !hideForKeyboard
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    val activeBottomTab = when (currentScreen) {
        is MusicScreen.Mix -> BottomNavTab.MIX
        is MusicScreen.Library -> BottomNavTab.LIBRARY
        is MusicScreen.Search -> BottomNavTab.SEARCH
        else -> BottomNavTab.HOME
    }

    var navBarHeightPx by remember { mutableFloatStateOf(with(density) { 78.dp.toPx() }) }
    val restingBottomAlignOffsetPx = with(density) { 7.dp.toPx() }
    val effectiveNavHiddenByScroll = isBottomNavHiddenByScroll && showBottomNav && !(isLandscapeCompact && showMiniPlayer)
    val navHideProgress by animateFloatAsState(
        targetValue = if (effectiveNavHiddenByScroll) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.86f,
            stiffness = 380f
        ),
        label = "bottom_nav_scroll_hide_progress"
    )
    val navReservedBottomDp = with(density) { navBarHeightPx.toDp() }
    val dockedEndPaddingDp = (76.dp * navHideProgress.coerceAtLeast(0f))
    val pendingRestart = updateState.status as? AppUpdateStatus.ReadyToRestart
    val showUpdateBanner = pendingRestart != null && !updateState.showRestartDialog && !hideForKeyboard

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    if (useNavRail) {
                        WindowInsetsSides.Bottom + WindowInsetsSides.End
                    } else {
                        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                    }
                )
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        if (useNavRail) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .animateContentSize(animationSpec = SdMotion.intSizeSpring()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(
                    visible = showUpdateBanner,
                    enter = slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeIn(tween(200, easing = SdMotion.EmphasizedDecelerate)),
                    exit = slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeOut(tween(150, easing = SdMotion.EmphasizedAccelerate))
                ) {
                    if (pendingRestart != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            UpdateRestartBanner(
                                versionName = pendingRestart.manifest.versionName,
                                onRestartApp = triggerRestartApp,
                                modifier = Modifier.widthIn(max = 580.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showMiniPlayer,
                    enter = slideInVertically(
                        animationSpec = tween(durationMillis = 320, easing = SdMotion.EmphasizedDecelerate)
                    ) { it / 2 } +
                        fadeIn(tween(durationMillis = 220, delayMillis = 50, easing = SdMotion.StandardEasing)) +
                        scaleIn(tween(durationMillis = 320, easing = SdMotion.EmphasizedDecelerate), initialScale = 0.94f),
                    exit = slideOutVertically(
                        animationSpec = tween(durationMillis = 220, easing = SdMotion.EmphasizedAccelerate)
                    ) { it / 2 } +
                        fadeOut(tween(durationMillis = 160, easing = SdMotion.EmphasizedAccelerate)) +
                        scaleOut(tween(durationMillis = 200, easing = SdMotion.EmphasizedAccelerate), targetScale = 0.95f)
                ) {
                    MiniPlayerOverlaySlot(
                        viewModel = viewModel,
                        appBackdropBlurState = appBackdropBlurState,
                        dockedEndPadding = 0.dp,
                        maxWidthDp = 580.dp
                    )
                }
            }
        } else if (isLandscapeCompact && showMiniPlayer && showBottomNav) {
            // Compact landscape phone dock: place MiniPlayer and LiquidBottomNavBar side-by-side in one row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = SdMotion.intSizeSpring()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(
                    visible = showUpdateBanner,
                    enter = slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeIn(tween(200, easing = SdMotion.EmphasizedDecelerate)),
                    exit = slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeOut(tween(150, easing = SdMotion.EmphasizedAccelerate))
                ) {
                    if (pendingRestart != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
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

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MiniPlayerOverlaySlot(
                        viewModel = viewModel,
                        appBackdropBlurState = appBackdropBlurState,
                        dockedEndPadding = 0.dp,
                        modifier = Modifier.weight(0.95f)
                    )
                    LiquidBottomNavBar(
                        activeTab = activeBottomTab,
                        onSelectHome = viewModel::openHomeTab,
                        onSelectMix = viewModel::openMixTab,
                        onSelectLibrary = viewModel::openLibraryTab,
                        onSelectSearch = viewModel::openSearchScreen,
                        backdropBlurState = appBackdropBlurState,
                        navPillHideProgress = 0f,
                        modifier = Modifier
                            .weight(1.05f)
                            .onSizeChanged {
                                if (it.height > 0) navBarHeightPx = it.height.toFloat()
                            }
                    )
                }
            }
        } else {
            // Bottom Layer: Liquid Bottom Nav Bar (only 3-tab pill hides on scroll; Search circle stays in place)
            AnimatedVisibility(
                visible = showBottomNav,
                enter = slideInVertically(
                    animationSpec = tween(durationMillis = 320, easing = SdMotion.EmphasizedDecelerate)
                ) { it / 2 } +
                    fadeIn(tween(durationMillis = 220, delayMillis = 40, easing = SdMotion.StandardEasing)),
                exit = slideOutVertically(
                    animationSpec = tween(durationMillis = 220, easing = SdMotion.EmphasizedAccelerate)
                ) { it / 2 } +
                    fadeOut(tween(durationMillis = 160, easing = SdMotion.EmphasizedAccelerate)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                LiquidBottomNavBar(
                    activeTab = activeBottomTab,
                    onSelectHome = viewModel::openHomeTab,
                    onSelectMix = viewModel::openMixTab,
                    onSelectLibrary = viewModel::openLibraryTab,
                    onSelectSearch = viewModel::openSearchScreen,
                    backdropBlurState = appBackdropBlurState,
                    navPillHideProgress = navHideProgress,
                    modifier = Modifier.onSizeChanged {
                        if (it.height > 0) navBarHeightPx = it.height.toFloat()
                    }
                )
            }

            // Upper Layer: Banners + MiniPlayer (glides & narrows smoothly into the 3-tab pill slot beside Search)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showBottomNav) navReservedBottomDp else 0.dp)
                    .graphicsLayer {
                        if (showBottomNav && navHideProgress > 0.001f) {
                            translationY = navHideProgress * (navBarHeightPx - restingBottomAlignOffsetPx).coerceAtLeast(0f)
                        }
                    }
                    .animateContentSize(animationSpec = SdMotion.intSizeSpring()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(
                    visible = showUpdateBanner,
                    enter = slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeIn(tween(200, easing = SdMotion.EmphasizedDecelerate)),
                    exit = slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { it } +
                        fadeOut(tween(150, easing = SdMotion.EmphasizedAccelerate))
                ) {
                    if (pendingRestart != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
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
                    visible = showMiniPlayer,
                    enter = slideInVertically(
                        animationSpec = tween(durationMillis = 340, easing = SdMotion.EmphasizedDecelerate)
                    ) { it / 2 } +
                        fadeIn(tween(durationMillis = 240, delayMillis = 60, easing = SdMotion.StandardEasing)) +
                        scaleIn(tween(durationMillis = 340, easing = SdMotion.EmphasizedDecelerate), initialScale = 0.93f),
                    exit = slideOutVertically(
                        animationSpec = tween(durationMillis = 230, easing = SdMotion.EmphasizedAccelerate)
                    ) { it / 2 } +
                        fadeOut(tween(durationMillis = 170, easing = SdMotion.EmphasizedAccelerate)) +
                        scaleOut(tween(durationMillis = 220, easing = SdMotion.EmphasizedAccelerate), targetScale = 0.94f)
                ) {
                    MiniPlayerOverlaySlot(
                        viewModel = viewModel,
                        appBackdropBlurState = appBackdropBlurState,
                        dockedEndPadding = if (showBottomNav) dockedEndPaddingDp else 0.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerOverlaySlot(
    viewModel: MusicViewModel,
    appBackdropBlurState: BackdropBlurState,
    dockedEndPadding: androidx.compose.ui.unit.Dp = 0.dp,
    maxWidthDp: androidx.compose.ui.unit.Dp = 720.dp,
    modifier: Modifier = Modifier
) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val likedIdsFlow = remember(viewModel) {
        viewModel.libraryState.map { it.likedIds }.distinctUntilChanged()
    }
    val likedIds by likedIdsFlow.collectAsStateWithLifecycle(
        initialValue = viewModel.libraryState.value.likedIds
    )
    val track = playerState.activeTrack
    val onNext = remember(viewModel) { { viewModel.playerController.playNextTrack() } }
    val onPrevious = remember(viewModel) { { viewModel.playerController.playPreviousTrack() } }
    val onDismiss = remember(viewModel) {
        {
            viewModel.runPlaybackControlOrWarn("stop playback") {
                viewModel.playerController.stopAndDismissPlayer(clearPersistedSession = true)
            }
            Unit
        }
    }
    val onToggleLike = remember(viewModel, track) {
        { if (track != null) viewModel.toggleLikeTrack(track) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        MiniPlayerBar(
            playerState = playerState,
            progressStateFlow = viewModel.progressState,
            isLiked = track != null && track.videoId in likedIds,
            onToggleLike = onToggleLike,
            onOpenNowPlaying = viewModel::openNowPlaying,
            onTogglePlayPause = viewModel.playerController::togglePlayPause,
            onNext = onNext,
            onPrevious = onPrevious,
            onDismiss = onDismiss,
            backdropBlurState = appBackdropBlurState,
            modifier = Modifier
                .widthIn(max = maxWidthDp)
                .fillMaxWidth()
                .padding(end = dockedEndPadding)
        )
    }
}

@Composable
private fun TrackOverlaysHost(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()

    val menuTrack = uiState.activeMenuTrack
    if (menuTrack != null) {
        TrackOptionsBottomSheet(
            track = menuTrack,
            isLiked = menuTrack.videoId in libraryState.likedIds,
            isDisliked = menuTrack.videoId in libraryState.dislikedIds,
            isDownloaded = menuTrack.videoId in libraryState.offlineIds,
            downloadProgress = downloadProgress[menuTrack.videoId],
            currentLyricsProvider = prefs.mainLyricsProvider,
            sleepTimerRemainingSec = playerState.sleepTimerRemainingSec,
            sleepTimerEndOfTrack = playerState.sleepTimerEndOfTrack,
            playbackSpeed = playerState.playbackSpeed,
            playbackPitch = playerState.playbackPitch,
            onDismiss = viewModel::closeTrackMenu,
            onToggleLike = { viewModel.toggleLikeTrack(menuTrack) },
            onToggleDislike = { viewModel.toggleDislikeTrack(menuTrack) },
            onDownloadOrRemove = { viewModel.downloadOrDeleteTrack(menuTrack) },
            onAddToPlaylist = { viewModel.openPlaylistPicker(menuTrack) },
            onPlayNext = { viewModel.playNextTrack(menuTrack) },
            onAddToQueue = { viewModel.addTrackToQueueDirect(menuTrack) },
            onOpenArtist = {
                val primaryArtist = menuTrack.artists.firstOrNull { !it.browseId.isNullOrBlank() }
                if (primaryArtist?.browseId != null) {
                    viewModel.openArtist(primaryArtist.browseId, primaryArtist.name)
                } else {
                    viewModel.openSearchScreen()
                    viewModel.submitSearch(menuTrack.artist)
                }
            },
            onOpenAlbum = {
                val album = menuTrack.album
                if (!album?.browseId.isNullOrBlank()) {
                    viewModel.openAlbum(album!!.browseId!!, album.name)
                } else {
                    viewModel.openSearchScreen()
                    viewModel.submitSearch(album?.name?.ifBlank { menuTrack.title } ?: menuTrack.title)
                }
            },
            onStartRadio = { viewModel.startRadioFromTrack(menuTrack) },
            onSelectLyricsProvider = viewModel::setMainLyricsProvider,
            onDeleteLyrics = { viewModel.deleteLyricsForTrack(menuTrack.videoId) },
            onSetSleepTimerMinutes = { mins ->
                viewModel.playerController.startSleepTimer(mins)
                viewModel.showNotice("Sleep timer set for $mins min")
            },
            onSetSleepTimerEndOfTrack = {
                viewModel.playerController.startSleepTimerEndOfTrack()
                viewModel.showNotice("Sleep timer: pause at end of track")
            },
            onCancelSleepTimer = {
                viewModel.playerController.cancelSleepTimer()
                viewModel.showNotice("Sleep timer turned off")
            },
            onSetSpeedPitch = { speed, pitch ->
                viewModel.playerController.setPlaybackSpeedAndPitch(speed, pitch)
            }
        )
    }

    val pickerTrack = uiState.playlistPickerTrack
    if (pickerTrack != null) {
        AddToPlaylistBottomSheet(
            track = pickerTrack,
            playlists = libraryState.playlists,
            onDismiss = viewModel::closePlaylistPicker,
            onSelectPlaylist = { pl ->
                viewModel.addTrackToPlaylist(pl.id, pl.name, pickerTrack)
            },
            onCreateNewPlaylist = { name ->
                viewModel.createPlaylist(name, pickerTrack)
            }
        )
    }

    if (uiState.showCreatePlaylistDialog) {
        CreatePlaylistDialog(
            onCreate = { name -> viewModel.createPlaylist(name, null) },
            onDismiss = { viewModel.setCreatePlaylistDialogOpen(false) }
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
        enter = fadeIn(tween(180, easing = SdMotion.EmphasizedDecelerate)) +
            slideInVertically(animationSpec = SdMotion.intOffsetSpring()) { -it / 2 } +
            scaleIn(tween(200, easing = SdMotion.EmphasizedDecelerate), initialScale = 0.90f),
        exit = fadeOut(tween(140, easing = SdMotion.EmphasizedAccelerate)) +
            slideOutVertically(animationSpec = SdMotion.intOffsetSpring()) { -it / 2 } +
            scaleOut(tween(140, easing = SdMotion.EmphasizedAccelerate), targetScale = 0.92f),
        modifier = modifier
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                )
            )
            .padding(top = 56.dp, start = 24.dp, end = 24.dp)
    ) {
        val isErrorNotice = notice.isError
        val accentColor = if (isErrorNotice) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        }
        val textColor = if (isErrorNotice) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurface
        }

        GlossyGlassSurface(
            shape = CircleShape,
            frostedAlpha = 0.90f,
            specularStrength = 0.75f,
            shadowElevation = 6.dp,
            accentTint = accentColor,
            contentColor = textColor,
            modifier = Modifier
                .widthIn(max = 310.dp)
                .border(
                    width = 0.8.dp,
                    color = accentColor.copy(alpha = if (isErrorNotice) 0.48f else 0.30f),
                    shape = CircleShape
                )
                .clip(CircleShape)
                .clickable(onClick = viewModel::dismissNotice)
                .testTag("floating_notice_pill")
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isErrorNotice) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                        contentDescription = if (isErrorNotice) "Error" else "Notification",
                        tint = accentColor,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = notice.message.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss notification",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier
                        .size(13.dp)
                        .testTag("floating_notice_dismiss_button")
                )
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
            val startedDownload = viewModel.startAppUpdateDownload(manifest)
            if (!startedDownload) {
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
    }

    AppUpdatePromptHost(
        updateState = updateState,
        onStartUpdate = onStartUpdate,
        onDismissUpdate = viewModel::dismissUpdateDialog,
        onMoveToBackground = viewModel::moveAppUpdateDownloadToBackground,
        onCancelDownload = viewModel::cancelAppUpdateDownload,
        onInstallReadyApk = { viewModel.installReadyAppUpdate(context) },
        onDismissReadyToInstall = viewModel::dismissReadyToInstallDialog,
        onRestartApp = triggerRestartApp,
        onDismissRestart = viewModel::dismissRestartDialog
    )
}

@Composable
private fun ListenTogetherGuestLockDialogHost(viewModel: MusicViewModel) {
    val pending by viewModel.pendingGuestControl.collectAsStateWithLifecycle()
    val currentPending = pending ?: return

    AlertDialog(
        onDismissRequest = viewModel::dismissPendingGuestControl,
        modifier = Modifier.testTag("listen_together_guest_lock_dialog"),
        title = {
            Text(
                text = stringResource(R.string.listen_together_guest_lock_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                text = stringResource(
                    R.string.listen_together_guest_lock_body,
                    currentPending.actionLabel
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = viewModel::confirmPendingGuestControlAndLeave,
                modifier = Modifier.testTag("listen_together_guest_lock_confirm")
            ) {
                Text(text = stringResource(R.string.listen_together_guest_lock_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = viewModel::dismissPendingGuestControl,
                modifier = Modifier.testTag("listen_together_guest_lock_cancel")
            ) {
                Text(text = stringResource(R.string.listen_together_guest_lock_cancel))
            }
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
