package com.sdmusic.app.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.sdmusic.app.R
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.library.DeviceAudioScanner
import com.sdmusic.app.data.model.ActiveSourceKeys
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.PlaylistRelevanceFilter
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.model.resolveBestContentLengthBytes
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
import com.sdmusic.app.ui.motion.LocalSdDialogPaneBounds
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.motion.SdDialogPaneBounds
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.BackdropBlurState
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberAppHapticFeedback
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.sdmusic.app.SdMusicApplication
import com.sdmusic.app.ui.viewmodel.AnalyticsViewModel
import com.sdmusic.app.ui.viewmodel.ConnectivityPromptMode
import com.sdmusic.app.ui.viewmodel.MusicScreen
import com.sdmusic.app.ui.viewmodel.MusicViewModel
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.produceState

@Immutable
private data class NavTransitionState(
    val depth: Int,
    val screen: MusicScreen
)

@Immutable
private data class NavRouterSlice(
    val navDepth: Int,
    val currentScreen: MusicScreen,
    val topNonPlayerScreen: MusicScreen,
    val topNonPlayerDepth: Int,
    val hasNowPlayingInStack: Boolean,
    val canNavigateBack: Boolean,
    val navStackKeys: Set<String>
)

@Immutable
private data class DetailPlayerSlice(
    val activeVideoId: String?,
    val activeParentId: String?,
    val isPlaying: Boolean
)

@Immutable
private data class NoticeSlice(
    val message: String?,
    val isError: Boolean
)

@SuppressLint("StateFlowValueCalledInComposition")
@Composable
private fun <T, R> StateFlow<T>.collectSliceWithLifecycle(
    selector: (T) -> R
): State<R> {
    val slice = remember(this) {
        selector(value) to map(selector).distinctUntilChanged()
    }
    return slice.second.collectAsStateWithLifecycle(initialValue = slice.first)
}

@Composable
fun SdMusicApp(
    viewModel: MusicViewModel,
    analyticsViewModel: AnalyticsViewModel? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }

    val navSlice by viewModel.uiState.collectSliceWithLifecycle { st ->
        val nonPlayerStack = st.navStack.filterNot { it is MusicScreen.NowPlaying }
        NavRouterSlice(
            navDepth = st.navStack.size,
            currentScreen = st.currentScreen,
            topNonPlayerScreen = nonPlayerStack.lastOrNull() ?: MusicScreen.Home,
            topNonPlayerDepth = nonPlayerStack.size.coerceAtLeast(1),
            hasNowPlayingInStack = st.navStack.any { it is MusicScreen.NowPlaying },
            canNavigateBack = st.navStack.size > 1 ||
                st.currentScreen !is MusicScreen.Home ||
                st.submittedQuery.isNotBlank() ||
                st.isHeaderSearchOpen,
            navStackKeys = st.navStack.mapTo(HashSet()) { it.toString() }
        )
    }

    val hasActiveTrack by viewModel.playerState.collectSliceWithLifecycle {
        it.activeTrack != null
    }

    val activeArtworkUrl by viewModel.playerState.collectSliceWithLifecycle {
        it.activeTrack?.thumbnail.orEmpty()
    }

    val isPlaying by viewModel.playerState.collectSliceWithLifecycle {
        it.isPlaying
    }
    val vibrationEnabled by viewModel.vibrationEnabled.collectAsStateWithLifecycle()
    val vibrationIntensity by viewModel.vibrationIntensity.collectAsStateWithLifecycle()
    val appHapticFeedback = rememberAppHapticFeedback(
        enabled = vibrationEnabled,
        intensity = vibrationIntensity
    )

    val triggerRestartApp = remember(context, viewModel) {
        {
            val activity = context.findActivity()
            if (activity != null) {
                AppUpdateManager.restartApp(activity)
            } else {
                viewModel.showNotice("Restart app to apply update")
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
            if (event == Lifecycle.Event.ON_STOP) {
                analyticsViewModel?.flushPendingDuration()
                viewModel.flushPendingPlayDuration()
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
    LaunchedEffect(navSlice.hasNowPlayingInStack, hasActiveTrack) {
        if (navSlice.hasNowPlayingInStack && !hasActiveTrack) {
            viewModel.closeNowPlaying()
        }
    }
    var isPlaylistSearchActive by remember { mutableStateOf(false) }
    var isReceiptOverlayActive by remember { mutableStateOf(false) }
    val isTopNowPlayingOpen = currentScreen is MusicScreen.NowPlaying && hasActiveTrack
    val lastContentScreen = navSlice.topNonPlayerScreen
    val lastContentDepth = navSlice.topNonPlayerDepth
    LaunchedEffect(lastContentScreen) {
        isPlaylistSearchActive = false
        if (lastContentScreen !is MusicScreen.Analytics) {
            isReceiptOverlayActive = false
        }
    }
    val isReceiptVisibleHere = isReceiptOverlayActive && lastContentScreen is MusicScreen.Analytics
    val showBottomChrome = lastContentScreen !is MusicScreen.ListenTogether &&
        !isPlaylistSearchActive
    val showBottomOverlay = showBottomChrome && !isReceiptVisibleHere
    val showMiniPlayer = hasActiveTrack && showBottomOverlay && !isTopNowPlayingOpen
    val appBackdropBlurState = rememberBackdropBlurState()
    val appBackgroundColor = MaterialTheme.colorScheme.background
    val navTransitionState = remember(lastContentDepth, lastContentScreen) {
        NavTransitionState(depth = lastContentDepth, screen = lastContentScreen)
    }
    val saveableStateHolder = rememberSaveableStateHolder()
    val retainedScreenKeys = remember { mutableSetOf<String>() }
    val persistentTabKeys = remember {
        setOf(
            MusicScreen.Home.toString(),
            MusicScreen.Mix.toString(),
            MusicScreen.Analytics.toString(),
            MusicScreen.Library.toString(),
            MusicScreen.Search.toString()
        )
    }
    LaunchedEffect(navSlice.navStackKeys) {
        val activeKeys = navSlice.navStackKeys + persistentTabKeys
        retainedScreenKeys.addAll(activeKeys)
        val staleKeys = retainedScreenKeys.filter { it !in activeKeys }
        if (staleKeys.isNotEmpty()) {
            delay(400L)
            staleKeys.forEach { key ->
                saveableStateHolder.removeState(key)
                retainedScreenKeys.remove(key)
            }
        }
    }

    val allowScrollDock = showBottomOverlay && !isTopNowPlayingOpen
    var isBottomNavHiddenByScroll by remember { mutableStateOf(false) }
    LaunchedEffect(lastContentScreen, allowScrollDock) {
        isBottomNavHiddenByScroll = false
    }

    val hideThresholdPx = with(density) { 10.dp.toPx() }
    val showThresholdPx = with(density) { 8.dp.toPx() }
    val bottomChromeScrollConnection = remember(lastContentScreen, allowScrollDock, hideThresholdPx, showThresholdPx) {
        var accumulatedDy = 0f
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!allowScrollDock || source != NestedScrollSource.UserInput) return Offset.Zero
                val dy = available.y
                if (dy < -0.5f) {
                    accumulatedDy = if (accumulatedDy > 0f) dy else accumulatedDy + dy
                    if (accumulatedDy < -hideThresholdPx) {
                        isBottomNavHiddenByScroll = true
                        accumulatedDy = 0f
                    }
                } else if (dy > 0.5f) {
                    accumulatedDy = if (accumulatedDy < 0f) dy else accumulatedDy + dy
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
            val isLandscapeDockedPlayer = responsive.isLandscape && responsive.maxWidth >= 560.dp
            val isDockedPlayerPersistent = isLandscapeDockedPlayer &&
                hasActiveTrack &&
                navSlice.hasNowPlayingInStack
            val isNowPlayingOpen = isTopNowPlayingOpen || isDockedPlayerPersistent
            val effectiveShowMiniPlayer = showMiniPlayer && !isNowPlayingOpen
            val dockedPlayerWidthFraction = when {
                maxWidth < 700.dp -> 0.42f
                maxWidth < 1000.dp -> 0.34f
                else -> 0.29f
            }
            val dockedPlayerWidth = (maxWidth * dockedPlayerWidthFraction).coerceAtLeast(264.dp)
            val dockedPanelWidthPx = with(density) { dockedPlayerWidth.toPx() }.coerceAtLeast(1f)
            val useNavRail = responsive.useNavigationRail &&
                (lastContentScreen !is MusicScreen.ListenTogether || responsive.isLandscape)
            val activeBottomTab = when (lastContentScreen) {
                is MusicScreen.Mix -> BottomNavTab.MIX
                is MusicScreen.Analytics -> BottomNavTab.ANALYTICS
                is MusicScreen.Library -> BottomNavTab.LIBRARY
                is MusicScreen.Search, is MusicScreen.SearchResults -> BottomNavTab.SEARCH
                else -> BottomNavTab.HOME
            }
            val backTranslationPx = with(density) { 32.dp.toPx() }
            val backCornerPx = with(density) { 24.dp.toPx() }
            val playerHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
            val playerExpandTopCornerPx = with(density) { 32.dp.toPx() }
            val playerExpandBottomCornerPx = with(density) { 24.dp.toPx() }
            val playerExpandProgress = remember { Animatable(if (isNowPlayingOpen) 1f else 0f) }
            LaunchedEffect(isNowPlayingOpen, hasActiveTrack) {
                val target = if (isNowPlayingOpen) 1f else 0f
                val skipAnimation = SdMotion.isReducedMotionEnabled(context) || !hasActiveTrack
                if (skipAnimation) {
                    playerExpandProgress.snapTo(target)
                } else {
                    val finished = withTimeoutOrNull(750L) {
                        playerExpandProgress.animateTo(
                            targetValue = target,
                            animationSpec = tween(
                                durationMillis = if (isNowPlayingOpen) 360 else 300,
                                easing = SdMotion.EmphasizedDecelerate
                            )
                        )
                        true
                    }
                    if (finished == null) {
                        playerExpandProgress.snapTo(target)
                    }
                }
            }
            val currentExpandProgress = playerExpandProgress.value
            val isPlayerOverlayVisible = hasActiveTrack && (isNowPlayingOpen || currentExpandProgress > 0.002f)

            val autoOpenPlayer = !responsive.isLandscape
            SideEffect {
                viewModel.autoOpenPlayerOnPlay = autoOpenPlayer
                viewModel.preserveNowPlayingInStack = isLandscapeDockedPlayer
            }

            val rootWidthPx = with(density) { maxWidth.toPx() }
            val rootHeightPx = with(density) { maxHeight.toPx() }

            CompositionLocalProvider(
                LocalUseNavigationRail provides useNavRail,
                LocalHapticFeedback provides appHapticFeedback
            ) {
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
                            onSelectSearch = viewModel::openSearchScreen,
                            onSelectAnalytics = viewModel::openAnalyticsTab,
                            backdropBlurState = appBackdropBlurState,
                            isLandscapeMode = responsive.isLandscape,
                            activeArtworkUrl = activeArtworkUrl
                        )
                    }

                    var middlePaneBounds by remember { mutableStateOf<SdDialogPaneBounds?>(null) }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                val sz = coords.size
                                if (sz.width > 0 && sz.height > 0) {
                                    val next = SdDialogPaneBounds(
                                        startInset = with(density) { pos.x.coerceAtLeast(0f).toDp() },
                                        endInset = with(density) { (rootWidthPx - (pos.x + sz.width)).coerceAtLeast(0f).toDp() },
                                        topInset = with(density) { pos.y.coerceAtLeast(0f).toDp() },
                                        bottomInset = with(density) { (rootHeightPx - (pos.y + sz.height)).coerceAtLeast(0f).toDp() }
                                    )
                                    if (middlePaneBounds != next) {
                                        middlePaneBounds = next
                                    }
                                }
                            }
                            .then(
                                if (useNavRail) {
                                    Modifier.consumeWindowInsets(
                                        WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .then(
                                if (isLandscapeDockedPlayer && isPlayerOverlayVisible) {
                                    Modifier.consumeWindowInsets(
                                        WindowInsets.safeDrawing.only(WindowInsetsSides.End)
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
                                    is MusicScreen.Analytics -> 2
                                    is MusicScreen.Library -> 3
                                    is MusicScreen.Search -> 4
                                    else -> null
                                }
                                val fromTab = tabOrder(initialState.screen)
                                val toTab = tabOrder(targetState.screen)
                                val isTabSwitch = fromTab != null && toTab != null && fromTab != toTab

                                when {
                                    enteringPlayer -> SdMotion.modalPlayerEnterTransition(reducedMotion)
                                    exitingPlayer -> SdMotion.modalPlayerExitTransition(reducedMotion)
                                    isTabSwitch && !reducedMotion -> {
                                        val dir = if ((toTab ?: 0) > (fromTab ?: 0)) 1 else -1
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
                                    if (showBottomOverlay && (!isNowPlayingOpen || isLandscapeDockedPlayer)) {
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
                                    if (!isNowPlayingOpen && p > 0.002f && !reducedMotion) {
                                        val scale = 1f - (0.055f * p)
                                        scaleX = scale
                                        scaleY = scale
                                        val edgeDir = if (predictiveBackEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                                        translationX = edgeDir * backTranslationPx * p
                                        shape = RoundedCornerShape(backCornerPx * p)
                                        clip = true
                                    }
                                }
                        ) { state ->
                            val screen = state.screen
                            saveableStateHolder.SaveableStateProvider(key = screen.toString()) {
                                when (screen) {
                                    is MusicScreen.Home -> HomeScreenRoute(viewModel = viewModel)
                                    is MusicScreen.Mix -> MixScreenRoute(viewModel = viewModel)
                                    is MusicScreen.Analytics -> AnalyticsScreenRoute(
                                        viewModel = viewModel,
                                        analyticsViewModel = analyticsViewModel,
                                        onReceiptOverlayChanged = { isReceiptOverlayActive = it }
                                    )
                                    is MusicScreen.Library -> LibraryScreenRoute(
                                        viewModel = viewModel,
                                        onSearchModeChanged = { isPlaylistSearchActive = it }
                                    )
                                    is MusicScreen.Search -> SearchScreenRoute(viewModel = viewModel)
                                    is MusicScreen.SearchResults -> SearchResultsScreenRoute(screen = screen, viewModel = viewModel)
                                    is MusicScreen.NowPlaying -> HomeScreenRoute(viewModel = viewModel)
                                    is MusicScreen.Album -> AlbumScreenRoute(screen = screen, viewModel = viewModel)
                                    is MusicScreen.Artist -> ArtistScreenRoute(screen = screen, viewModel = viewModel)
                                    is MusicScreen.Playlist -> PlaylistScreenRoute(
                                        screen = screen,
                                        viewModel = viewModel,
                                        onSearchModeChanged = { isPlaylistSearchActive = it }
                                    )
                                    is MusicScreen.Settings -> {
                                        val scopedBounds = if (isLandscapeDockedPlayer && isPlayerOverlayVisible) {
                                            middlePaneBounds
                                        } else {
                                            null
                                        }
                                        CompositionLocalProvider(LocalSdDialogPaneBounds provides scopedBounds) {
                                            SettingsScreenRoute(showMiniPlayer = effectiveShowMiniPlayer, viewModel = viewModel)
                                        }
                                    }
                                    is MusicScreen.ListenTogether -> ListenTogetherScreenRoute(viewModel = viewModel)
                                    is MusicScreen.Notifications -> NotificationScreenRoute(showMiniPlayer = effectiveShowMiniPlayer, viewModel = viewModel)
                                    is MusicScreen.Gaana -> HomeScreenRoute(viewModel = viewModel)
                                }
                            }
                        }

                        // Bottom Overlay: Update/Offline Banners + Floating Liquid Glass Mini-Player (+ Bottom Nav when rail is hidden)
                        BottomOverlayHost(
                            viewModel = viewModel,
                            currentScreen = lastContentScreen,
                            hasActiveTrack = hasActiveTrack,
                            showBottomChrome = showBottomOverlay && !isNowPlayingOpen,
                            isBottomNavHiddenByScroll = isBottomNavHiddenByScroll,
                            isLandscapeCompact = isLandscapeCompact,
                            useNavRail = useNavRail,
                            appBackdropBlurState = appBackdropBlurState,
                            triggerRestartApp = triggerRestartApp,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }

                    // Landscape right-docked Now Playing side pane (slides in cleanly beside browsing content)
                    if (isLandscapeDockedPlayer && isPlayerOverlayVisible) {
                        val dockedTapBlocker = remember { MutableInteractionSource() }
                        val animatedPanelWidth = (dockedPlayerWidth * currentExpandProgress.coerceIn(0f, 1f))
                            .coerceAtLeast(0.dp)
                        val dockedShape = remember {
                            RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
                        }
                        Box(
                            modifier = Modifier
                                .width(animatedPanelWidth)
                                .fillMaxHeight()
                                .clipToBounds()
                                .testTag("landscape_docked_player_pane")
                        ) {
                            Box(
                                modifier = Modifier
                                    .requiredWidth(dockedPlayerWidth)
                                    .fillMaxHeight()
                                    .graphicsLayer {
                                        val p = currentExpandProgress.coerceIn(0f, 1f)
                                        translationX = (1f - p) * dockedPanelWidthPx
                                        alpha = (p / 0.25f).coerceIn(0f, 1f)
                                    }
                                    .clip(dockedShape)
                                    .background(Color(0xFF141318))
                                    .drawWithContent {
                                        drawContent()
                                        // Subtle luminous glass rim along left seam separating browsing pane & player
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    Color.White.copy(alpha = 0.26f),
                                                    Color.White.copy(alpha = 0.08f),
                                                    Color.White.copy(alpha = 0.14f)
                                                )
                                            ),
                                            topLeft = Offset.Zero,
                                            size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height)
                                        )
                                    }
                                    .clickable(
                                        interactionSource = dockedTapBlocker,
                                        indication = null,
                                        onClick = {}
                                    )
                            ) {
                                NowPlayingScreenRoute(
                                    viewModel = viewModel,
                                    isDockedSidePane = true,
                                    isListenTogetherOpen = lastContentScreen is MusicScreen.ListenTogether
                                )
                            }
                        }
                    }
                }
            }

            // Smooth expanding/collapsing full-screen player overlay above persistent app chrome (portrait / narrow windows)
            if (isPlayerOverlayVisible && !isLandscapeDockedPlayer) {
                val isAndroid12Family = Build.VERSION.SDK_INT == Build.VERSION_CODES.S ||
                    Build.VERSION.SDK_INT == Build.VERSION_CODES.S_V2
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(9f)
                        .graphicsLayer {
                            alpha = (currentExpandProgress * 0.44f).coerceIn(0f, 0.44f)
                        }
                        .background(Color.Black)
                )

                val playerTapBlocker = remember { MutableInteractionSource() }
                val playerContainerModifier = if (isAndroid12Family) {
                    // Android 12 (API 31/32) HWUI can blank full-screen RenderNodes combining dynamic
                    // shape clipping, scaling, and alpha fades over a RenderEffect-blurred child.
                    // Pure layout offset keeps the portrait player solidly visible on every frame.
                    Modifier
                        .fillMaxSize()
                        .zIndex(10f)
                        .offset {
                            val p = currentExpandProgress.coerceIn(0f, 1f)
                            val backP = if (isNowPlayingOpen && !reducedMotion) animatedBackProgress else 0f
                            val y = (((1f - p) * playerHeightPx) + (backTranslationPx * 1.4f * backP)).roundToInt()
                            IntOffset(0, y)
                        }
                        .background(Color(0xFF141318))
                        .clickable(
                            interactionSource = playerTapBlocker,
                            indication = null,
                            onClick = {}
                        )
                        .testTag("portrait_now_playing_overlay")
                } else {
                    Modifier
                        .fillMaxSize()
                        .zIndex(10f)
                        .graphicsLayer {
                            val p = currentExpandProgress.coerceIn(0f, 1f)
                            val backP = if (isNowPlayingOpen && !reducedMotion) animatedBackProgress else 0f
                            val expandScale = 0.92f + (0.08f * p)
                            val backScale = 1f - (0.055f * backP)
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            scaleX = expandScale * backScale
                            scaleY = expandScale * backScale
                            translationY = ((1f - p) * playerHeightPx * 0.86f) + (backTranslationPx * 1.4f * backP)
                            alpha = if (isNowPlayingOpen) {
                                (0.28f + 0.72f * (p / 0.25f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                            } else {
                                (p / 0.16f).coerceIn(0f, 1f)
                            }
                            val topCorner = maxOf(playerExpandTopCornerPx * (1f - p), backCornerPx * backP)
                            val bottomCorner = playerExpandBottomCornerPx * (1f - p)
                            if (topCorner > 0.5f || bottomCorner > 0.5f) {
                                shape = RoundedCornerShape(
                                    topStart = topCorner,
                                    topEnd = topCorner,
                                    bottomStart = bottomCorner,
                                    bottomEnd = bottomCorner
                                )
                                clip = true
                            } else {
                                shape = RectangleShape
                                clip = false
                            }
                        }
                        .background(Color(0xFF141318))
                        .clickable(
                            interactionSource = playerTapBlocker,
                            indication = null,
                            onClick = {}
                        )
                        .testTag("portrait_now_playing_overlay")
                }
                Box(modifier = playerContainerModifier) {
                    NowPlayingScreenRoute(viewModel = viewModel)
                }
            }

            // Floating feedback toast/notice pill (always above player overlay)
            NoticeOverlayHost(
                viewModel = viewModel,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(20f)
            )

            // Global 14-option Track Action Sheet, Add-to-Playlist Picker, and Create Playlist Dialog
            TrackOverlaysHost(viewModel = viewModel)

            UpdatePromptOverlayHost(
                viewModel = viewModel,
                context = context,
                triggerRestartApp = triggerRestartApp
            )

            ListenTogetherGuestLockDialogHost(viewModel = viewModel)

            ConnectivityPromptDialogHost(viewModel = viewModel)
        }
    }
}

@Immutable
private data class HomePlayerSlice(
    val activeVideoId: String?,
    val activeParentId: String?,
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
    val homePlayer by viewModel.playerState.collectSliceWithLifecycle {
        HomePlayerSlice(
            activeVideoId = it.activeTrack?.videoId,
            activeParentId = it.activeParentId,
            isPlaying = it.isPlaying,
            trackMetadata = it.trackMetadata,
            metadataLoading = it.metadataLoading
        )
    }

    val context = LocalContext.current
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onAudioPermissionResult(granted)
    }
    LaunchedEffect(Unit) {
        viewModel.checkForAppUpdateOnHome()
    }
    LaunchedEffect(uiState.isOffline) {
        if (uiState.isOffline) {
            viewModel.refreshDeviceAudioTracks()
        }
    }

    val onRetryDiscovery = remember(viewModel) { { viewModel.loadInitialDiscovery(bypassCache = true) } }
    val onRefreshDeviceAudio = remember(viewModel) { { viewModel.refreshDeviceAudioTracks(force = true) } }
    val onRequestDeviceAudioPermission = remember(audioPermissionLauncher) {
        { audioPermissionLauncher.launch(DeviceAudioScanner.requiredAudioPermission()) }
    }
    val onOfflineItemClick = remember(viewModel) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(
                item = item,
                contextQueue = queue,
                parentId = ActiveSourceKeys.DOWNLOADS,
                parentTitle = "Offline"
            )
        }
    }
    val onItemClick = remember(viewModel, uiState.selectedMood) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            val parentId = if (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) {
                ActiveSourceKeys.mix(uiState.selectedMood)
            } else {
                ActiveSourceKeys.forSearchItem(item)
            }
            val parentTitle = if (item.type == MusicItemType.SONG || item.type == MusicItemType.VIDEO) {
                uiState.selectedMood
            } else {
                item.title
            }
            viewModel.handleItemClick(
                item = item,
                contextQueue = queue,
                parentId = parentId,
                parentTitle = parentTitle
            )
        }
    }
    val scrollToActiveTrackToken by viewModel.scrollToActiveTrackToken.collectAsStateWithLifecycle()
    val notificationState by viewModel.notificationState.collectAsStateWithLifecycle()
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()

    HomeDiscoverScreen(
        uiState = uiState,
        libraryState = libraryState,
        authUser = authState.user,
        activeVideoId = homePlayer.activeVideoId,
        activeParentId = homePlayer.activeParentId,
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
        onOpenAccount = { viewModel.signInWithGoogle(context) },
        onOpenListenTogether = viewModel::openListenTogether,
        onOpenSettings = viewModel::openSettings,
        onRetrySpotlightMetadata = viewModel::retrySpotlightMetadata,
        onUpdateHomeScroll = viewModel::updateHomeScroll,
        updateState = updateState,
        onInstallReadyUpdate = { viewModel.installReadyAppUpdate(context) },
        onOpenUpdateProgress = viewModel::openAppUpdateDownloadProgress,
        onDismissUpdateBanner = viewModel::dismissHomeInstallBanner,
        onRefreshDeviceAudio = onRefreshDeviceAudio,
        onRequestDeviceAudioPermission = onRequestDeviceAudioPermission,
        onOfflineItemClick = onOfflineItemClick,
        resolveLocalArtworkUri = viewModel::localArtworkUri,
        scrollToActiveTrackToken = scrollToActiveTrackToken,
        unreadNotificationCount = notificationState.unreadCount,
        onOpenNotifications = viewModel::openNotifications,
        onSignOut = viewModel::signOut,
        knownStreamSizesById = knownStreamSizesById
    )
}

@Composable
private fun NotificationScreenRoute(showMiniPlayer: Boolean, viewModel: MusicViewModel) {
    val context = LocalContext.current
    val notificationState by viewModel.notificationState.collectAsStateWithLifecycle()

    NotificationScreen(
        notificationState = notificationState,
        hasMiniPlayer = showMiniPlayer,
        onBack = { viewModel.navigateBack() },
        onRefresh = { viewModel.refreshNotifications(silent = false) },
        onMarkAllRead = viewModel::markAllNotificationsRead,
        onItemClick = { item ->
            viewModel.markNotificationRead(item.id)
        },
        onOpenItemAction = { item ->
            viewModel.handleNotificationAction(item) { safeUrl ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
                }
            }
        }
    )
}

@Composable
private fun MixScreenRoute(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val playerSlice by viewModel.playerState.collectSliceWithLifecycle {
        DetailPlayerSlice(it.activeTrack?.videoId, it.activeParentId, it.isPlaying)
    }
    val onItemClick = remember(viewModel, uiState.selectedMood) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(
                item = item,
                contextQueue = queue,
                parentId = ActiveSourceKeys.mix(uiState.selectedMood),
                parentTitle = uiState.selectedMood
            )
        }
    }
    val onCreatePlaylist = remember(viewModel) { { viewModel.setCreatePlaylistDialogOpen(true) } }

    MixScreen(
        uiState = uiState,
        libraryState = libraryState,
        activeVideoId = playerSlice.activeVideoId,
        hasActiveTrack = playerSlice.activeVideoId != null,
        activeParentId = playerSlice.activeParentId,
        isPlaying = playerSlice.isPlaying,
        onSelectMoodMix = { moodId ->
            viewModel.selectMood(moodId)
            viewModel.openHomeTab()
        },
        onPlayAllMixes = viewModel::playAllSongMixes,
        onItemClick = onItemClick,
        onStartRadio = viewModel::startRadioFromTrack,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onCreatePlaylist = onCreatePlaylist,
        onOpenSettings = viewModel::openSettings,
        onOpenMoodPlaylist = viewModel::openMoodActivityPlaylist,
        onPlayTracks = { tracks, startIndex ->
            viewModel.playTracksQueue(
                tracks = tracks,
                startIndex = startIndex,
                openPlayer = true
            )
        },
        onOpenAnalytics = viewModel::openAnalyticsTab,
        onOpenLiked = viewModel::openLibraryTab
    )
}

@Composable
private fun AnalyticsScreenRoute(
    viewModel: MusicViewModel,
    analyticsViewModel: AnalyticsViewModel? = null,
    onReceiptOverlayChanged: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val storeOwner = remember(context) { context.findActivity() as? ViewModelStoreOwner }
    val resolvedAnalyticsVm = analyticsViewModel ?: remember(context, storeOwner) {
        val app = context.applicationContext as? SdMusicApplication
        if (app != null && storeOwner != null) {
            ViewModelProvider(
                storeOwner,
                AnalyticsViewModel.Factory(
                    analyticsRepository = app.analyticsRepository,
                    userLibraryRepository = app.userLibraryRepository
                )
            )[AnalyticsViewModel::class.java]
        } else {
            null
        }
    }

    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()

    val snapshot by if (resolvedAnalyticsVm != null) {
        resolvedAnalyticsVm.snapshot.collectAsStateWithLifecycle()
    } else {
        val range by viewModel.analyticsRange.collectAsStateWithLifecycle()
        val periodOffset by viewModel.analyticsPeriodOffset.collectAsStateWithLifecycle()
        produceState(
            initialValue = ListeningAnalyticsEngine.compute(
                events = libraryState.listeningEvents,
                historyFallback = libraryState.history,
                range = range,
                periodOffset = periodOffset
            ),
            key1 = libraryState.listeningEvents,
            key2 = libraryState.history,
            key3 = Pair(range, periodOffset)
        ) {
            value = withContext(Dispatchers.Default) {
                ListeningAnalyticsEngine.compute(
                    events = libraryState.listeningEvents,
                    historyFallback = libraryState.history,
                    range = range,
                    periodOffset = periodOffset
                )
            }
        }
    }

    AnalyticsScreen(
        snapshot = snapshot,
        offlineIds = libraryState.offlineIds,
        userName = authState.user?.displayName.orEmpty(),
        onShowNotice = { msg, isError ->
            if (isError) viewModel.showErrorNotice(msg) else viewModel.showNotice(msg)
        },
        onReceiptOverlayChanged = onReceiptOverlayChanged,
        onBack = viewModel::openHomeTab,
        onSelectRange = resolvedAnalyticsVm?.let { vm -> vm::selectRange } ?: viewModel::setAnalyticsRange,
        onStepPeriod = resolvedAnalyticsVm?.let { vm -> vm::stepPeriod } ?: viewModel::stepAnalyticsPeriod,
        onPlayTrack = { track ->
            val queue = snapshot.topTracks.map { it.track }.ifEmpty { listOf(track) }
            val startIdx = queue.indexOfFirst { it.videoId == track.videoId }.takeIf { it >= 0 } ?: 0
            viewModel.playTracksQueue(
                tracks = if (queue.any { it.videoId == track.videoId }) queue else listOf(track),
                startIndex = startIdx
            )
        },
        onOpenTrackMenu = viewModel::openTrackMenu,
        onArtistClick = { artist ->
            if (!artist.browseId.isNullOrBlank()) {
                viewModel.openArtist(artist.browseId, artist.name)
            } else {
                viewModel.searchForQuery(artist.name)
            }
        },
        onAlbumClick = { album ->
            if (!album.browseId.isNullOrBlank()) {
                viewModel.openAlbum(album.browseId, album.name)
            } else {
                viewModel.searchForQuery(album.name)
            }
        }
    )
}

@Composable
private fun LibraryScreenRoute(
    viewModel: MusicViewModel,
    onSearchModeChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val youTubeState by viewModel.youTubeLibraryState.collectAsStateWithLifecycle()
    val failedVideoIds by viewModel.uiState.collectSliceWithLifecycle { it.failedVideoIds }
    val playerSlice by viewModel.playerState.collectSliceWithLifecycle {
        DetailPlayerSlice(it.activeTrack?.videoId, it.activeParentId, it.isPlaying)
    }
    val onPlayTracks = remember(viewModel) {
        { tracks: List<QueueTrack>, idx: Int -> viewModel.playTracksQueue(tracks, idx) }
    }
    val onPlayCollectionTracks = remember(viewModel) {
        { tracks: List<QueueTrack>, idx: Int, parentId: String?, parentTitle: String? ->
            viewModel.playTracksQueue(tracks, idx, parentId = parentId, parentTitle = parentTitle)
        }
    }
    val onCreatePlaylist = remember(viewModel) {
        { name: String -> viewModel.createPlaylist(name, null) }
    }
    val ytAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.handleYouTubeAuthResult(context, result.data)
        } else {
            viewModel.handleYouTubeAuthResult(context, null)
        }
    }
    val onConnectYouTube = remember(context, viewModel, ytAuthLauncher) {
        {
            viewModel.connectYouTubeLibrary(context) { intentSender ->
                ytAuthLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
        }
    }

    val openDownloadsToken by viewModel.openDownloadsToken.collectAsStateWithLifecycle()
    val libraryFocusTarget by viewModel.libraryFocusTarget.collectAsStateWithLifecycle()
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()
    val preferredBitrateKbps by viewModel.preferences.collectSliceWithLifecycle { it.preferredAudioQuality }

    LibraryScreen(
        libraryState = libraryState,
        downloadProgress = downloadProgress,
        authState = authState,
        activeVideoId = playerSlice.activeVideoId,
        hasActiveTrack = playerSlice.activeVideoId != null,
        activeParentId = playerSlice.activeParentId,
        isPlaying = playerSlice.isPlaying,
        failedVideoIds = failedVideoIds,
        youTubeState = youTubeState,
        onConnectYouTube = onConnectYouTube,
        onRefreshYouTube = viewModel::refreshYouTubeLibrary,
        onDisconnectYouTube = viewModel::disconnectYouTubeLibrary,
        onOpenYouTubePlaylist = viewModel::openYouTubePlaylist,
        onCloseYouTubePlaylist = viewModel::closeYouTubePlaylist,
        onPlayTracks = onPlayTracks,
        onPlayCollectionTracks = onPlayCollectionTracks,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onCreatePlaylist = onCreatePlaylist,
        onRenamePlaylist = viewModel::renamePlaylist,
        onDeletePlaylist = viewModel::deletePlaylist,
        onRemoveFromPlaylist = viewModel::removeTrackFromPlaylist,
        onDeleteDownload = viewModel::downloadOrDeleteTrack,
        onDeleteDownloads = viewModel::deleteDownloads,
        downloadTasks = downloadTasks,
        onPauseDownload = viewModel::pauseDownload,
        onResumeDownload = viewModel::resumeDownload,
        onCancelDownload = viewModel::cancelDownload,
        onPauseAllDownloads = viewModel::pauseAllDownloads,
        onResumeAllDownloads = viewModel::resumeAllDownloads,
        onCancelAllDownloads = viewModel::cancelAllDownloads,
        onUndoDislike = viewModel::toggleDislikeTrack,
        onClearHistory = viewModel::clearHistory,
        onSyncNow = viewModel::syncLibraryWithCloud,
        onOpenSettings = viewModel::openSettings,
        openDownloadsToken = openDownloadsToken,
        libraryFocusTarget = libraryFocusTarget,
        onSearchModeChanged = onSearchModeChanged,
        knownStreamSizesById = knownStreamSizesById,
        preferredBitrateKbps = preferredBitrateKbps
    )
}

@Composable
private fun SearchScreenRoute(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val offlineIds = libraryState.offlineIds
    val offlineSizesById = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.associate { it.track.videoId to it.sizeBytes }
    }
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()
    val playerSlice by viewModel.playerState.collectSliceWithLifecycle {
        DetailPlayerSlice(it.activeTrack?.videoId, it.activeParentId, it.isPlaying)
    }
    val onBack = remember(viewModel) {
        {
            if (!viewModel.navigateBack()) {
                viewModel.openHomeTab()
            }
        }
    }
    val onItemClick = remember(viewModel) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(
                item = item,
                contextQueue = queue,
                parentId = ActiveSourceKeys.forSearchItem(item),
                parentTitle = item.title
            )
        }
    }

    SearchScreen(
        uiState = uiState,
        prefs = prefs,
        activeVideoId = playerSlice.activeVideoId,
        hasActiveTrack = playerSlice.activeVideoId != null,
        offlineIds = offlineIds,
        activeParentId = playerSlice.activeParentId,
        isPlaying = playerSlice.isPlaying,
        isAutocompleteOnly = true,
        isResultsPage = false,
        onBack = onBack,
        onQueryChange = viewModel::onSearchQueryChanged,
        onSubmitSearch = viewModel::submitSearch,
        onSelectFilter = viewModel::onSearchFilterSelected,
        onLoadMore = viewModel::loadMoreSearchResults,
        onItemClick = onItemClick,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onRemoveSearchHistoryItem = viewModel::removeSearchHistoryItem,
        onClearSearchHistory = viewModel::clearSearchHistory,
        offlineSizesById = offlineSizesById,
        knownStreamSizesById = knownStreamSizesById
    )
}

@Composable
private fun SearchResultsScreenRoute(
    screen: MusicScreen.SearchResults,
    viewModel: MusicViewModel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val offlineIds = libraryState.offlineIds
    val offlineSizesById = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.associate { it.track.videoId to it.sizeBytes }
    }
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()
    val playerSlice by viewModel.playerState.collectSliceWithLifecycle {
        DetailPlayerSlice(it.activeTrack?.videoId, it.activeParentId, it.isPlaying)
    }
    val onBack = remember(viewModel) {
        {
            if (!viewModel.navigateBack()) {
                viewModel.openHomeTab()
            }
        }
    }
    val onItemClick = remember(viewModel) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(
                item = item,
                contextQueue = queue,
                parentId = ActiveSourceKeys.forSearchItem(item),
                parentTitle = item.title
            )
        }
    }

    SearchScreen(
        uiState = uiState,
        prefs = prefs,
        activeVideoId = playerSlice.activeVideoId,
        hasActiveTrack = playerSlice.activeVideoId != null,
        offlineIds = offlineIds,
        activeParentId = playerSlice.activeParentId,
        isPlaying = playerSlice.isPlaying,
        isAutocompleteOnly = false,
        isResultsPage = true,
        onBack = onBack,
        onQueryChange = viewModel::onSearchQueryChanged,
        onSubmitSearch = viewModel::submitSearch,
        onSelectFilter = viewModel::onSearchFilterSelected,
        onLoadMore = viewModel::loadMoreSearchResults,
        onItemClick = onItemClick,
        onOpenTrackMenu = viewModel::openTrackMenu,
        onRemoveSearchHistoryItem = viewModel::removeSearchHistoryItem,
        onClearSearchHistory = viewModel::clearSearchHistory,
        offlineSizesById = offlineSizesById,
        knownStreamSizesById = knownStreamSizesById
    )
}

@Composable
private fun NowPlayingScreenRoute(
    viewModel: MusicViewModel,
    isDockedSidePane: Boolean = false,
    isListenTogetherOpen: Boolean = false
) {
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val likedIds by viewModel.libraryState.collectSliceWithLifecycle { it.likedIds }
    val offlineIds by viewModel.libraryState.collectSliceWithLifecycle { it.offlineIds }
    val failedIds by viewModel.uiState.collectSliceWithLifecycle { it.failedVideoIds }
    val excludedVideoIds = remember(failedIds, offlineIds) { failedIds - offlineIds }
    val activeVideoId = playerState.activeTrack?.videoId

    val onBack: () -> Unit = remember(viewModel) { { viewModel.closeNowPlaying() } }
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
    val onCyclePlaybackOrderMode = remember(viewModel) {
        {
            val nextMode = viewModel.playerController.cyclePlaybackOrderMode()
            viewModel.showNotice(nextMode.label())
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
        onOpenAlbum = viewModel::openAlbum,
        onOpenListenTogether = viewModel::openListenTogether,
        onCyclePlaybackOrderMode = onCyclePlaybackOrderMode,
        onOpenSourcePlaylist = viewModel::openPlayingTrackSourcePlaylist,
        isDockedSidePane = isDockedSidePane,
        isListenTogetherOpen = isListenTogetherOpen
    )
}

@Composable
private fun AlbumScreenRoute(screen: MusicScreen.Album, viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val offlineIds = libraryState.offlineIds
    val offlineSizesById = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.associate { it.track.videoId to it.sizeBytes }
    }
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()
    val preferredBitrateKbps by viewModel.preferences.collectSliceWithLifecycle { it.preferredAudioQuality }
    val excludedVideoIds = remember(uiState.failedVideoIds, offlineIds) {
        uiState.failedVideoIds - offlineIds
    }
    val playerSlice by viewModel.playerState.collectSliceWithLifecycle {
        DetailPlayerSlice(it.activeTrack?.videoId, it.activeParentId, it.isPlaying)
    }
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.browseId, screen.titleHint) {
        { viewModel.openAlbum(screen.browseId, screen.titleHint, forceRefresh = true) }
    }
    val albumParentId = remember(screen.browseId) { ActiveSourceKeys.album(screen.browseId) }
    val albumParentTitle = uiState.albumDetails?.title ?: screen.titleHint
    val onPlayTracks = remember(viewModel, albumParentId, albumParentTitle) {
        { tracks: List<QueueTrack>, idx: Int ->
            viewModel.playTracksQueue(
                tracks = tracks,
                startIndex = idx,
                parentId = albumParentId,
                parentTitle = albumParentTitle
            )
        }
    }

    val scrollToActiveTrackToken by viewModel.scrollToActiveTrackToken.collectAsStateWithLifecycle()

    AlbumDetailScreen(
        titleHint = screen.titleHint,
        albumDetails = uiState.albumDetails,
        isLoading = uiState.albumLoading,
        error = uiState.albumError,
        activeVideoId = playerSlice.activeVideoId,
        activeParentId = playerSlice.activeParentId,
        isPlaying = playerSlice.isPlaying,
        excludedVideoIds = excludedVideoIds,
        onBack = onBack,
        onRetry = onRetry,
        onPlayTracks = onPlayTracks,
        onPlayNext = viewModel::playNext,
        onAddToQueue = viewModel::addToQueue,
        onOpenArtist = viewModel::openArtist,
        onAddToPlaylist = viewModel::openPlaylistPicker,
        scrollToActiveTrackToken = scrollToActiveTrackToken,
        offlineSizesById = offlineSizesById,
        knownStreamSizesById = knownStreamSizesById,
        preferredBitrateKbps = preferredBitrateKbps
    )
}

@Composable
private fun ArtistScreenRoute(screen: MusicScreen.Artist, viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val offlineIds = libraryState.offlineIds
    val offlineSizesById = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.associate { it.track.videoId to it.sizeBytes }
    }
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()
    val preferredBitrateKbps by viewModel.preferences.collectSliceWithLifecycle { it.preferredAudioQuality }
    val excludedVideoIds = remember(uiState.failedVideoIds, offlineIds) {
        uiState.failedVideoIds - offlineIds
    }
    val playerSlice by viewModel.playerState.collectSliceWithLifecycle {
        DetailPlayerSlice(it.activeTrack?.videoId, it.activeParentId, it.isPlaying)
    }
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.browseId, screen.nameHint) {
        { viewModel.openArtist(screen.browseId, screen.nameHint, forceRefresh = true) }
    }
    val artistParentId = remember(screen.browseId) { ActiveSourceKeys.artist(screen.browseId) }
    val artistParentTitle = uiState.artistDetails?.name ?: screen.nameHint
    val onItemClick = remember(viewModel, artistParentId, artistParentTitle) {
        { item: MusicSearchItem, queue: List<MusicSearchItem> ->
            viewModel.handleItemClick(
                item = item,
                contextQueue = queue,
                parentId = artistParentId,
                parentTitle = artistParentTitle
            )
        }
    }
    val onPlayTopSongs = remember(viewModel, artistParentId, artistParentTitle) {
        { tracks: List<QueueTrack> ->
            viewModel.playTracksQueue(
                tracks = tracks,
                startIndex = 0,
                parentId = artistParentId,
                parentTitle = artistParentTitle
            )
        }
    }

    val scrollToActiveTrackToken by viewModel.scrollToActiveTrackToken.collectAsStateWithLifecycle()

    ArtistDetailScreen(
        nameHint = screen.nameHint,
        artistDetails = uiState.artistDetails,
        isLoading = uiState.artistLoading,
        error = uiState.artistError,
        activeVideoId = playerSlice.activeVideoId,
        activeParentId = playerSlice.activeParentId,
        isPlaying = playerSlice.isPlaying,
        excludedVideoIds = excludedVideoIds,
        onBack = onBack,
        onRetry = onRetry,
        onItemClick = onItemClick,
        onPlayTopSongs = onPlayTopSongs,
        onPlayNext = viewModel::playNext,
        onAddToQueue = viewModel::addToQueue,
        onOpenAlbum = viewModel::openAlbum,
        onOpenArtist = viewModel::openArtist,
        onAddToPlaylist = viewModel::openPlaylistPicker,
        scrollToActiveTrackToken = scrollToActiveTrackToken,
        offlineSizesById = offlineSizesById,
        knownStreamSizesById = knownStreamSizesById,
        preferredBitrateKbps = preferredBitrateKbps
    )
}

@Composable
private fun PlaylistScreenRoute(
    screen: MusicScreen.Playlist,
    viewModel: MusicViewModel,
    onSearchModeChanged: (Boolean) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strictPlaylistMatch by viewModel.preferences.collectSliceWithLifecycle { it.strictPlaylistMatch }
    val preferredBitrateKbps by viewModel.preferences.collectSliceWithLifecycle { it.preferredAudioQuality }
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val offlineIds = libraryState.offlineIds
    val offlineSizesById = remember(libraryState.offlineTracks) {
        libraryState.offlineTracks.associate { it.track.videoId to it.sizeBytes }
    }
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()
    val savedPlaylistNames = remember(libraryState.playlists) {
        libraryState.playlists.map { it.name.trim().lowercase() }.toSet()
    }
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val excludedVideoIds = remember(uiState.failedVideoIds, offlineIds) {
        uiState.failedVideoIds - offlineIds
    }
    val playerSlice by viewModel.playerState.collectSliceWithLifecycle {
        DetailPlayerSlice(it.activeTrack?.videoId, it.activeParentId, it.isPlaying)
    }
    val onBack: () -> Unit = remember(viewModel) { { viewModel.navigateBack() } }
    val onRetry = remember(viewModel, screen.playlistId, screen.titleHint) {
        { viewModel.openPlaylist(screen.playlistId, screen.titleHint, forceRefresh = true) }
    }
    val playlistContext = remember(uiState.playlistDetails, screen.titleHint) {
        val details = uiState.playlistDetails
        val title = details?.title ?: screen.titleHint.orEmpty()
        if (title.isBlank()) null
        else PlaylistRelevanceFilter.detectIntent(
            title = title,
            author = details?.author,
            description = details?.description
        ).takeIf { it.hasConstraints }
    }
    val playlistParentId = remember(screen.playlistId) { ActiveSourceKeys.playlist(screen.playlistId) }
    val playlistParentTitle = uiState.playlistDetails?.title ?: screen.titleHint
    val onPlayTracks = remember(viewModel, playlistContext, playlistParentId, playlistParentTitle) {
        { tracks: List<QueueTrack>, idx: Int ->
            viewModel.playTracksQueue(
                tracks = tracks,
                startIndex = idx,
                playlistContext = playlistContext,
                parentId = playlistParentId,
                parentTitle = playlistParentTitle
            )
        }
    }

    val isPlaylistSaved = remember(uiState.playlistDetails?.title, screen.titleHint, savedPlaylistNames) {
        val t = (uiState.playlistDetails?.title ?: screen.titleHint).orEmpty().trim().lowercase()
        t.isNotBlank() && t in savedPlaylistNames
    }

    val scrollToActiveTrackToken by viewModel.scrollToActiveTrackToken.collectAsStateWithLifecycle()

    PlaylistDetailScreen(
        titleHint = screen.titleHint,
        playlistDetails = uiState.playlistDetails,
        isLoading = uiState.playlistLoading,
        isPullRefreshing = uiState.isPullRefreshing,
        error = uiState.playlistError,
        activeVideoId = playerSlice.activeVideoId,
        activeParentId = playerSlice.activeParentId,
        isPlaying = playerSlice.isPlaying,
        excludedVideoIds = excludedVideoIds,
        strictPlaylistMatch = strictPlaylistMatch,
        offlineIds = offlineIds,
        downloadProgress = downloadProgress,
        downloadTasks = downloadTasks,
        isSaved = isPlaylistSaved,
        onBack = onBack,
        onRetry = onRetry,
        onRefreshPrepend = viewModel::pullToRefreshPrepend,
        onPlayTracks = onPlayTracks,
        onPlayNext = viewModel::playNext,
        onAddToQueue = viewModel::addToQueue,
        onOpenArtist = viewModel::openArtist,
        onSavePlaylist = { details, tracks ->
            viewModel.savePlaylistToLibrary(
                title = details.title.ifBlank { screen.titleHint ?: "Saved Playlist" },
                tracks = tracks
            )
        },
        onAddToPlaylist = viewModel::openPlaylistPicker,
        onOpenTrackMenu = viewModel::openTrackMenu,
        scrollToActiveTrackToken = scrollToActiveTrackToken,
        onSearchModeChanged = onSearchModeChanged,
        offlineSizesById = offlineSizesById,
        knownStreamSizesById = knownStreamSizesById,
        preferredBitrateKbps = preferredBitrateKbps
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
                is AppUpdateStatus.Checking -> Unit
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
            viewModel.showNotice("Feed refreshed")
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
        onOpenAccount = { viewModel.signInWithGoogle(context) },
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
        onSetVibrationEnabled = viewModel::setVibrationEnabled,
        onSetVibrationIntensity = viewModel::setVibrationIntensity,
        onSetEndlessQueue = viewModel::setEndlessQueue,
        onSetSkipSilenceEnabled = viewModel::setSkipSilenceEnabled,
        onSetStrictPlaylistMatch = viewModel::setStrictPlaylistMatch,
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
            val currentUser = authState.user
            if (currentUser != null && currentUser.id.isNotBlank()) {
                viewModel.showNotice("Signed in as ${currentUser.displayName}")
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
        onPromoteToHost = viewModel::transferListenTogetherHost,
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
    val hideForKeyboard = if (currentScreen is MusicScreen.Search || currentScreen is MusicScreen.SearchResults) {
        WindowInsets.ime.getBottom(density) > 0
    } else {
        false
    }
    val showBottomNav = showBottomChrome && !hideForKeyboard && !useNavRail
    val showMiniPlayer = hasActiveTrack && showBottomChrome && !hideForKeyboard
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    val activeBottomTab = when (currentScreen) {
        is MusicScreen.Mix -> BottomNavTab.MIX
        is MusicScreen.Analytics -> BottomNavTab.ANALYTICS
        is MusicScreen.Library -> BottomNavTab.LIBRARY
        is MusicScreen.Search, is MusicScreen.SearchResults -> BottomNavTab.SEARCH
        else -> BottomNavTab.HOME
    }

    var navBarHeightPx by remember { mutableFloatStateOf(with(density) { 78.dp.toPx() }) }
    val restingBottomAlignOffsetPx = with(density) { 11.dp.toPx() }
    val keepSearchOnScrollDock = currentScreen is MusicScreen.Home
    val effectiveNavHiddenByScroll = isBottomNavHiddenByScroll && showBottomNav
    val navHideProgress by animateFloatAsState(
        targetValue = if (effectiveNavHiddenByScroll) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.86f,
            stiffness = 380f
        ),
        label = "bottom_nav_scroll_hide_progress"
    )
    val navReservedBottomDp = with(density) { navBarHeightPx.toDp() }
    val navHideClamped = navHideProgress.coerceIn(0f, 1f)
    // Clear horizontally before descending beside the Search circle so MiniPlayer never overlaps it.
    val dockHorizontalProgress = (navHideClamped / 0.35f).coerceIn(0f, 1f)
    val dockVerticalProgress = ((navHideClamped - 0.20f) / 0.80f).coerceIn(0f, 1f)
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
                                modifier = Modifier.widthIn(max = 680.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showMiniPlayer && !isBottomNavHiddenByScroll,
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
                        maxWidthDp = 460.dp,
                        isLandscape = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentWidth(Alignment.CenterHorizontally)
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
                                modifier = Modifier.widthIn(max = 640.dp)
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
                        onSelectAnalytics = viewModel::openAnalyticsTab,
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
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter
            ) {
                val isNarrowBar = maxWidth < 360.dp
                // Matches LiquidBottomNavBar's docked circle + outer padding + gap (accounting for MiniPlayerBar's own outerHPad).
                val dockedTargetSidePadding = if (isNarrowBar) 60.dp else 66.dp
                val dockedStartPaddingDp = if (keepSearchOnScrollDock) 0.dp else dockedTargetSidePadding * dockHorizontalProgress
                val dockedEndPaddingDp = if (keepSearchOnScrollDock) dockedTargetSidePadding * dockHorizontalProgress else 0.dp

                // Bottom Layer: Liquid Bottom Nav Bar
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
                        onSelectAnalytics = viewModel::openAnalyticsTab,
                        backdropBlurState = appBackdropBlurState,
                        navPillHideProgress = navHideProgress,
                        keepSearchOnScrollDock = keepSearchOnScrollDock,
                        modifier = Modifier.onSizeChanged {
                            if (it.height > 0) navBarHeightPx = it.height.toFloat()
                        }
                    )
                }

                // Upper Layer: Banners + MiniPlayer (glides & narrows smoothly into the 4-tab pill slot beside Search)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .zIndex(2f)
                        .padding(bottom = if (showBottomNav) navReservedBottomDp else 0.dp)
                        .offset {
                            val y = if (showBottomNav && dockVerticalProgress > 0.001f) {
                                (dockVerticalProgress * (navBarHeightPx - restingBottomAlignOffsetPx).coerceAtLeast(0f)).roundToInt()
                            } else {
                                0
                            }
                            IntOffset(0, y)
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
                                    modifier = Modifier.widthIn(max = 640.dp)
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
                            dockedStartPadding = if (showBottomNav) dockedStartPaddingDp else 0.dp,
                            dockedEndPadding = if (showBottomNav) dockedEndPaddingDp else 0.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerOverlaySlot(
    viewModel: MusicViewModel,
    appBackdropBlurState: BackdropBlurState,
    dockedStartPadding: androidx.compose.ui.unit.Dp = 0.dp,
    dockedEndPadding: androidx.compose.ui.unit.Dp = 0.dp,
    maxWidthDp: androidx.compose.ui.unit.Dp = 640.dp,
    isLandscape: Boolean = false,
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
            onSeek = viewModel.playerController::seekTo,
            onDismiss = onDismiss,
            backdropBlurState = appBackdropBlurState,
            dockedStartPadding = dockedStartPadding,
            dockedEndPadding = dockedEndPadding,
            isLandscape = isLandscape,
            modifier = Modifier
                .widthIn(max = maxWidthDp)
                .fillMaxWidth()
        )
    }
}

@Composable
private fun TrackOverlaysHost(viewModel: MusicViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.downloadProgress.collectAsStateWithLifecycle()
    val downloadTasks by viewModel.downloadTasks.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val knownStreamSizesById by viewModel.knownStreamSizesById.collectAsStateWithLifecycle()

    val menuTrack = uiState.activeMenuTrack
    if (menuTrack != null) {
        val activeTask = downloadTasks[menuTrack.videoId]
        val offlineSizesById = remember(libraryState.offlineTracks, uiState.deviceAudioTracks) {
            buildMap {
                uiState.deviceAudioTracks.forEach { if (it.sizeBytes > 0L) put(it.track.videoId, it.sizeBytes) }
                libraryState.offlineTracks.forEach { if (it.sizeBytes > 0L) put(it.track.videoId, it.sizeBytes) }
            }
        }
        val exactTaskSize = activeTask?.totalBytes?.takeIf { it > 0L }
        val activeStreamSize = if (playerState.activeTrack?.videoId == menuTrack.videoId) {
            playerState.streamData?.resolveBestContentLengthBytes(prefs.preferredAudioQuality)
        } else null
        val menuSizeLabel = when {
            exactTaskSize != null -> com.sdmusic.app.data.model.formatAudioFileSize(exactTaskSize, isEstimate = false)
            activeStreamSize != null -> com.sdmusic.app.data.model.formatAudioFileSize(activeStreamSize, isEstimate = false)
            else -> com.sdmusic.app.data.model.resolveDisplayAudioSizeText(
                videoId = menuTrack.videoId,
                durationSeconds = menuTrack.durationSeconds,
                offlineSizesById = offlineSizesById,
                knownStreamSizesById = knownStreamSizesById,
                preferredBitrateKbps = prefs.preferredAudioQuality
            )
        }.takeIf { it.isNotBlank() }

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
                val albumBrowseId = album?.browseId?.takeIf { it.isNotBlank() }
                if (album != null && albumBrowseId != null) {
                    viewModel.openAlbum(albumBrowseId, album.name)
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
                viewModel.showNotice("Sleep timer: $mins min")
            },
            onSetSleepTimerEndOfTrack = {
                viewModel.playerController.startSleepTimerEndOfTrack()
                viewModel.showNotice("Stops after track")
            },
            onCancelSleepTimer = {
                viewModel.playerController.cancelSleepTimer()
                viewModel.showNotice("Sleep timer off")
            },
            onSetSpeedPitch = { speed, pitch ->
                viewModel.playerController.setPlaybackSpeedAndPitch(speed, pitch)
            },
            downloadTask = activeTask,
            trackSizeLabel = menuSizeLabel,
            onPauseDownload = { viewModel.pauseDownload(menuTrack.videoId) },
            onResumeDownload = { viewModel.resumeDownload(menuTrack.videoId) },
            onCancelDownload = { viewModel.cancelDownload(menuTrack.videoId) }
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
    val notice by viewModel.uiState.collectSliceWithLifecycle {
        NoticeSlice(it.noticeMessage, it.noticeIsError)
    }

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
            .padding(top = 56.dp, start = 16.dp, end = 16.dp)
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
            frostedAlpha = 0.86f,
            specularStrength = 1.12f,
            shadowElevation = 10.dp,
            accentTint = accentColor,
            contentColor = textColor,
            modifier = Modifier
                .widthIn(max = 360.dp)
                .border(
                    width = 0.9.dp,
                    color = accentColor.copy(alpha = if (isErrorNotice) 0.52f else 0.34f),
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
                            viewModel.showErrorNotice("No browser found")
                        }
                } else {
                    viewModel.showErrorNotice("Update file unavailable")
                }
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

    SdAnimatedAlertDialog(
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
            val requestDismiss = LocalSdDialogRequestDismiss.current
            Button(
                onClick = {
                    viewModel.confirmPendingGuestControlAndLeave()
                    requestDismiss?.invoke()
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("listen_together_guest_lock_confirm")
            ) {
                Text(text = stringResource(R.string.listen_together_guest_lock_confirm))
            }
        },
        dismissButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(
                onClick = { requestDismiss?.invoke() ?: viewModel.dismissPendingGuestControl() },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("listen_together_guest_lock_cancel")
            ) {
                Text(text = stringResource(R.string.listen_together_guest_lock_cancel))
            }
        }
    )
}

@Composable
private fun ConnectivityPromptDialogHost(viewModel: MusicViewModel) {
    val pendingPrompt by viewModel.uiState.collectSliceWithLifecycle { it.pendingConnectivityPrompt }
    val activeMode = pendingPrompt ?: return

    ConnectivitySwitchDialog(
        mode = activeMode,
        onConfirm = viewModel::confirmConnectivityPrompt,
        onDismiss = viewModel::dismissConnectivityPrompt
    )
}

@Composable
internal fun ConnectivitySwitchDialog(
    mode: ConnectivityPromptMode,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val isGoingOffline = mode == ConnectivityPromptMode.CONTINUE_OFFLINE
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        modifier = Modifier.testTag("connectivity_switch_dialog"),
        icon = {
            Icon(
                imageVector = if (isGoingOffline) Icons.Rounded.WifiOff else Icons.Rounded.Wifi,
                contentDescription = null,
                tint = if (isGoingOffline) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
        },
        title = {
            Text(
                text = stringResource(
                    if (isGoingOffline) {
                        R.string.connectivity_continue_offline_title
                    } else {
                        R.string.connectivity_continue_online_title
                    }
                ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                text = stringResource(
                    if (isGoingOffline) {
                        R.string.connectivity_continue_offline_body
                    } else {
                        R.string.connectivity_continue_online_body
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            Button(
                onClick = {
                    onConfirm()
                    requestDismiss?.invoke()
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("connectivity_switch_confirm")
            ) {
                Text(text = stringResource(R.string.connectivity_continue_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("connectivity_switch_cancel")
            ) {
                Text(text = stringResource(R.string.connectivity_cancel_action))
            }
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
