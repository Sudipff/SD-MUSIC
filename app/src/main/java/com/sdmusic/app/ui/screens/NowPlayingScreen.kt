package com.sdmusic.app.ui.screens

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.data.model.*
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.ArtistMetadataCard
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ErrorBannerCard
import com.sdmusic.app.ui.components.TrackMetadataCard
import com.sdmusic.app.ui.components.upgradeArtworkUrl
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.pressScale
import com.sdmusic.app.ui.theme.BlurredAlbumBackdrop
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.isSdDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class NowPlayingSheetTab(val label: String) {
    LYRICS("Lyrics"),
    CHAIN("Artist & Albums"),
    QUEUE("Up Next")
}

private fun resolveActiveAudioOutputLabel(context: Context): String {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val outputs = runCatching {
        audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
    }.getOrDefault(emptyArray())

    val externalOutput = outputs.firstOrNull { device ->
        val isBle = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            )
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            isBle ||
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_USB_DEVICE
    }
    val externalName = externalOutput?.productName?.toString()?.trim().orEmpty()
    if (externalName.isNotEmpty() && !externalName.equals(Build.MODEL, ignoreCase = true)) {
        return externalName
    }
    return Build.MODEL?.trim().orEmpty().ifEmpty { "Phone Speaker" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    isFavorite: Boolean = false,
    onToggleFavorite: (String, String) -> Unit = { _, _ -> },
    onBack: () -> Unit,
    onSeek: (Double) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetVolume: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit = {},
    onToggleMute: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit = {},
    onRetryLyrics: () -> Unit = {},
    onRetryMetadata: () -> Unit = {},
    onPlayQueueIndex: (Int) -> Unit,
    onPlayMetadataTrack: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onQueueMetadataTrack: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit
) {
    val track = playerState.activeTrack ?: return
    val context = LocalContext.current
    val reducedMotion = remember(context) { SdMotion.isReducedMotionEnabled(context) }
    var openSheetTab by remember { mutableStateOf<NowPlayingSheetTab?>(null) }

    val heroArtworkUrl = playerState.songDetails?.thumbnail ?: track.thumbnail
    val isDark = isSdDarkTheme()
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnBack by rememberUpdatedState(onBack)
    var outputDeviceName by remember(context) { mutableStateOf(resolveActiveAudioOutputLabel(context)) }
    DisposableEffect(context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                outputDeviceName = resolveActiveAudioOutputLabel(context)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                outputDeviceName = resolveActiveAudioOutputLabel(context)
            }
        }
        runCatching { am?.registerAudioDeviceCallback(callback, mainHandler) }
        onDispose {
            runCatching { am?.unregisterAudioDeviceCallback(callback) }
        }
    }

    val currentTrackSearchItem = remember(track, playerState.songDetails) {
        MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = track.videoId,
            title = playerState.songDetails?.title ?: track.title,
            subtitle = playerState.songDetails?.artists?.displayNames(track.artist) ?: track.artist,
            artists = playerState.songDetails?.artists?.takeIf { it.isNotEmpty() } ?: track.artists,
            album = playerState.songDetails?.album ?: track.album,
            duration = track.duration,
            thumbnail = playerState.songDetails?.thumbnail ?: track.thumbnail
        )
    }

    val openSystemOutputPanel: () -> Unit = {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        runCatching {
            am?.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_SAME,
                AudioManager.FLAG_SHOW_UI
            )
        }
    }

    val shareCurrentTrack: () -> Unit = {
        val shareTitle = playerState.songDetails?.title ?: track.title
        val shareArtist = playerState.songDetails?.artists?.displayNames(track.artist) ?: track.artist
        val shareText = "$shareTitle - $shareArtist\nhttps://music.youtube.com/watch?v=${track.videoId}"
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, shareTitle)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent, "Share track"))
        }
    }

    // Swipe-down-to-collapse state (smooth physical slide back to mini-player)
    val dragOffsetY = remember { Animatable(0f) }
    var hasTriggeredCollapse by remember { mutableStateOf(false) }
    val collapseThresholdPx = with(density) { 120.dp.toPx() }
    val collapseVisualRangePx = with(density) { 320.dp.toPx() }
    val collapseVelocityThresholdPx = with(density) { 850.dp.toPx() }
    val collapseCornerRadiusPx = with(density) { 28.dp.toPx() }

    fun finishCollapseDrag(velocityY: Float) {
        if (hasTriggeredCollapse) return
        val shouldCollapse = dragOffsetY.value >= collapseThresholdPx ||
            (dragOffsetY.value > collapseThresholdPx * 0.28f && velocityY >= collapseVelocityThresholdPx)
        if (shouldCollapse) {
            hasTriggeredCollapse = true
            currentOnBack()
        } else {
            coroutineScope.launch {
                dragOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = SdMotion.expressiveSpring()
                )
            }
        }
    }

    // Allows dragging down seamlessly from the top of the scrollable body when scroll == 0
    val nestedCollapseConnection = remember(openSheetTab, hasTriggeredCollapse) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (openSheetTab != null || hasTriggeredCollapse || source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                if (dragOffsetY.value > 0f && available.y < 0f) {
                    val newOffset = (dragOffsetY.value + available.y).coerceAtLeast(0f)
                    val consumedY = newOffset - dragOffsetY.value
                    coroutineScope.launch { dragOffsetY.snapTo(newOffset) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (openSheetTab != null || hasTriggeredCollapse || source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                if (available.y > 0f) {
                    val next = (dragOffsetY.value + available.y).coerceAtLeast(0f)
                    coroutineScope.launch { dragOffsetY.snapTo(next) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetY.value > 0f && openSheetTab == null) {
                    finishCollapseDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (dragOffsetY.value > 0f && openSheetTab == null) {
                    finishCollapseDrag(available.y)
                }
                return Velocity.Zero
            }
        }
    }

    val activeStreamBitrateKbps = remember(playerState.streamData, playerState.selectedStreamIdx) {
        val stream = playerState.streamData?.streams?.getOrNull(playerState.selectedStreamIdx)
            ?: playerState.streamData?.streams?.firstOrNull()
        val bps = stream?.bitrate ?: 0
        if (bps >= 1000) (bps / 1000) else bps
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(nestedCollapseConnection)
            .graphicsLayer {
                val offset = dragOffsetY.value.coerceAtLeast(0f)
                if (offset > 0.5f) {
                    val progress = (offset / collapseVisualRangePx).coerceIn(0f, 1f)
                    translationY = offset
                    if (!reducedMotion) {
                        val scale = 1f - (0.045f * progress)
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - (0.14f * progress)
                        shape = RoundedCornerShape(collapseCornerRadiusPx * progress)
                        clip = true
                    }
                }
            }
    ) {
        // 1. Full-screen dynamic blurred album art background (changes seamlessly with every song)
        BlurredAlbumBackdrop(
            artworkUrl = heroArtworkUrl,
            blurRadius = 48.dp,
            scrimAlphaMultiplier = 1f,
            useAmbientHalo = false,
            forceImmersiveDark = true,
            modifier = Modifier
                .fillMaxSize()
                .testTag("now_playing_blurred_backdrop")
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val responsive = remember(maxWidth, maxHeight) {
                calculateResponsiveSpec(maxWidth, maxHeight)
            }
            val isLandscapeWide = (maxWidth > maxHeight && maxWidth >= 560.dp) || maxWidth >= 840.dp
            val isShortViewport = maxHeight < 640.dp
            val hPad = when {
                responsive.isNarrow -> 12.dp
                responsive.isCompactOrNarrow -> 16.dp
                else -> 20.dp
            }

            if (isLandscapeWide) {
                // Two-pane Landscape / Tablet layout preserving dynamic blurred background & full-bleed blended artwork
                Row(
                    modifier = Modifier
                        .widthIn(max = 1100.dp)
                        .fillMaxSize()
                        .align(Alignment.Center)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = hPad, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.45f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(24.dp))
                            .pointerInput(openSheetTab, hasTriggeredCollapse) {
                                if (openSheetTab != null || hasTriggeredCollapse) return@pointerInput
                                val velocityTracker = VelocityTracker()
                                detectVerticalDragGestures(
                                    onDragStart = { velocityTracker.resetTracking() },
                                    onVerticalDrag = { change, dragAmount ->
                                        val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                        if (next > 0f || dragAmount > 0f) {
                                            change.consume()
                                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                                            coroutineScope.launch { dragOffsetY.snapTo(next) }
                                        }
                                    },
                                    onDragEnd = { finishCollapseDrag(velocityTracker.calculateVelocity().y) },
                                    onDragCancel = { finishCollapseDrag(0f) }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        FullBleedBlendedArtwork(
                            artworkUrl = heroArtworkUrl,
                            contentDescription = track.title,
                            reducedMotion = reducedMotion,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
                    ) {
                        NowPlayingMetadataRow(
                            playerState = playerState,
                            track = track,
                            heroArtworkUrl = heroArtworkUrl,
                            isFavorite = isFavorite,
                            onAddToQueue = { onQueueMetadataTrack(currentTrackSearchItem) },
                            onToggleFavorite = {
                                onToggleFavorite(track.videoId, playerState.songDetails?.title ?: track.title)
                            },
                            onOpenArtist = onOpenArtist,
                            onOpenAlbum = onOpenAlbum,
                            onOpenSheetTab = { openSheetTab = it },
                            onShare = shareCurrentTrack,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onCollapse = onBack
                        )
                        NowPlayingErrorBanner(
                            playerState = playerState,
                            onRetry = onRetry,
                            onNext = onNext,
                            onDismiss = onDismissError
                        )
                        NowPlayingControlsBlock(
                            playerState = playerState,
                            progressStateFlow = progressStateFlow,
                            bitrateKbps = activeStreamBitrateKbps,
                            outputDeviceName = outputDeviceName,
                            openSheetTab = openSheetTab,
                            onSeek = onSeek,
                            onTogglePlayPause = onTogglePlayPause,
                            onNext = onNext,
                            onPrevious = onPrevious,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onSetVolume = onSetVolume,
                            onVolumeChangeFinished = onVolumeChangeFinished,
                            onToggleMute = onToggleMute,
                            onSelectSheetTab = { openSheetTab = it },
                            onOpenAudioOutput = openSystemOutputPanel
                        )
                    }
                }
            } else {
                // Portrait Full-Bleed Layout fluidly adapted to every phone/split-screen height
                val heroRatio = if (isShortViewport) 0.44f else 0.54f
                val heroArtworkHeight = (maxHeight * heroRatio).coerceIn(190.dp, 500.dp)

                // 2. Full-bleed edge-to-edge sharp album art at top, melting smoothly into blurred song background
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroArtworkHeight)
                        .align(Alignment.TopCenter)
                        .testTag("now_playing_swipe_collapse_zone")
                        .pointerInput(openSheetTab, hasTriggeredCollapse) {
                            if (openSheetTab != null || hasTriggeredCollapse) return@pointerInput
                            val velocityTracker = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragStart = { velocityTracker.resetTracking() },
                                onVerticalDrag = { change, dragAmount ->
                                    val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                    if (next > 0f || dragAmount > 0f) {
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        coroutineScope.launch { dragOffsetY.snapTo(next) }
                                    }
                                },
                                onDragEnd = {
                                    val velocityY = velocityTracker.calculateVelocity().y
                                    finishCollapseDrag(velocityY)
                                },
                                onDragCancel = {
                                    finishCollapseDrag(0f)
                                }
                            )
                        }
                ) {
                    FullBleedBlendedArtwork(
                        artworkUrl = heroArtworkUrl,
                        contentDescription = track.title,
                        reducedMotion = reducedMotion,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Top subtle status-bar gradient + centered translucent swipe-down pill handle
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(92.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.34f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .sizeIn(minWidth = 64.dp, minHeight = 48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = onBack
                            )
                            .testTag("now_playing_drag_handle"),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .width(42.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.62f))
                        )
                    }
                }

                // 3. Lower Foreground Column: Title/Actions + Seek + Floating Transport + Volume + Glass Pill Bar
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                            )
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Transparent spacer over upper artwork (allows swipe-down directly on artwork)
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((heroArtworkHeight - if (isShortViewport) 62.dp else 72.dp).coerceAtLeast(120.dp))
                    )

                    Column(
                        modifier = Modifier
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = hPad, vertical = if (isShortViewport) 4.dp else 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AnimatedContent(
                                targetState = track,
                                contentKey = { it.videoId },
                                transitionSpec = { SdMotion.contentCrossfade(reducedMotion) },
                                label = "portrait_meta_switch"
                            ) { active ->
                                NowPlayingMetadataRow(
                                    playerState = playerState,
                                    track = active,
                                    heroArtworkUrl = heroArtworkUrl,
                                    isFavorite = isFavorite,
                                    onAddToQueue = { onQueueMetadataTrack(currentTrackSearchItem) },
                                    onToggleFavorite = {
                                        onToggleFavorite(
                                            active.videoId,
                                            if (active.videoId == track.videoId) {
                                                playerState.songDetails?.title ?: active.title
                                            } else {
                                                active.title
                                            }
                                        )
                                    },
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum,
                                    onOpenSheetTab = { openSheetTab = it },
                                    onShare = shareCurrentTrack,
                                    onToggleShuffle = onToggleShuffle,
                                    onCycleRepeat = onCycleRepeat,
                                    onCollapse = onBack
                                )
                            }

                            NowPlayingErrorBanner(
                                playerState = playerState,
                                onRetry = onRetry,
                                onNext = onNext,
                                onDismiss = onDismissError
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        NowPlayingControlsBlock(
                            playerState = playerState,
                            progressStateFlow = progressStateFlow,
                            bitrateKbps = activeStreamBitrateKbps,
                            outputDeviceName = outputDeviceName,
                            openSheetTab = openSheetTab,
                            onSeek = onSeek,
                            onTogglePlayPause = onTogglePlayPause,
                            onNext = onNext,
                            onPrevious = onPrevious,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onSetVolume = onSetVolume,
                            onVolumeChangeFinished = onVolumeChangeFinished,
                            onToggleMute = onToggleMute,
                            onSelectSheetTab = { openSheetTab = it },
                            onOpenAudioOutput = openSystemOutputPanel
                        )
                    }
                }
            }
        }
    }

    // Slide-Up Frosted Glassy Blur Bottom Sheet Panel (Lyrics, Artist & Albums, Up Next)
    val currentSheetTab = openSheetTab
    if (currentSheetTab != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ModalBottomSheet(
            onDismissRequest = { openSheetTab = null },
            sheetState = sheetState,
            shape = sheetShape,
            containerColor = Color.Transparent,
            scrimColor = Color.Black.copy(alpha = 0.46f),
            dragHandle = null,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.82f)
                    .clip(sheetShape)
            ) {
                BlurredAlbumBackdrop(
                    artworkUrl = heroArtworkUrl,
                    blurRadius = 56.dp,
                    scrimAlphaMultiplier = if (isDark) 0.62f else 0.52f,
                    useAmbientHalo = true,
                    forceImmersiveDark = false,
                    modifier = Modifier.matchParentSize()
                )
                GlossyGlassSurface(
                    shape = sheetShape,
                    shadowElevation = 0.dp,
                    frostedAlpha = if (isDark) 0.34f else 0.44f,
                    specularStrength = 1.45f,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(42.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isDark) Color.White.copy(alpha = 0.42f)
                                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                                    )
                            )
                        }

                        TabRow(
                            selectedTabIndex = currentSheetTab.ordinal,
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            divider = {
                                HorizontalDivider(
                                    color = if (isDark) Color.White.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.24f)
                                )
                            }
                        ) {
                            NowPlayingSheetTab.entries.forEach { tab ->
                                Tab(
                                    selected = currentSheetTab == tab,
                                    onClick = { openSheetTab = tab },
                                    text = {
                                        Text(
                                            text = if (tab == NowPlayingSheetTab.QUEUE) "Up Next (${playerState.queue.size})" else tab.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                )
                            }
                        }

                AnimatedContent(
                    targetState = currentSheetTab,
                    transitionSpec = {
                        SdMotion.directionalTabTransition(
                            forward = targetState.ordinal >= initialState.ordinal,
                            reducedMotion = reducedMotion
                        )
                    },
                    label = "now_playing_sheet_tab_switch",
                    modifier = Modifier.weight(1f)
                ) { activeTab ->
                    when (activeTab) {
                        NowPlayingSheetTab.LYRICS -> {
                        LyricsPanelContent(
                            lyricsData = playerState.lyricsData,
                            loading = playerState.lyricsLoading,
                            lyricsError = playerState.lyricsError,
                            progressStateFlow = progressStateFlow,
                            onSeekToLine = onSeek,
                            onRetryLyrics = onRetryLyrics
                        )
                    }

                    NowPlayingSheetTab.CHAIN -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (
                                playerState.trackMetadata == null &&
                                !playerState.metadataLoading &&
                                !playerState.songLoading &&
                                playerState.metadataError != null
                            ) {
                                item(key = "chain_meta_error", contentType = "error_banner") {
                                    ErrorBannerCard(
                                        error = playerState.metadataError,
                                        onRetry = onRetryMetadata
                                    )
                                }
                            }
                            item(key = "chain_track_meta", contentType = "metadata_card") {
                                TrackMetadataCard(
                                    metadata = playerState.trackMetadata,
                                    loading = playerState.metadataLoading || playerState.songLoading,
                                    contextLabel = "Now Playing · Track Info",
                                    activeVideoId = track.videoId,
                                    isPlaying = playerState.isPlaying,
                                    streamQualityLabel = null,
                                    onPlayTrack = { item, list ->
                                        openSheetTab = null
                                        onPlayMetadataTrack(item, list)
                                    },
                                    onQueueTrack = onQueueMetadataTrack,
                                    onOpenArtist = { id, name ->
                                        openSheetTab = null
                                        onOpenArtist(id, name)
                                    },
                                    onOpenAlbum = { id, title ->
                                        openSheetTab = null
                                        onOpenAlbum(id, title)
                                    },
                                    onOpenLyrics = { openSheetTab = NowPlayingSheetTab.LYRICS },
                                    glassStyle = true
                                )
                            }
                            item(key = "chain_artist_meta", contentType = "metadata_card") {
                                ArtistMetadataCard(
                                    metadata = playerState.trackMetadata,
                                    loading = playerState.metadataLoading,
                                    activeVideoId = track.videoId,
                                    onPlayTrack = { item, list ->
                                        openSheetTab = null
                                        onPlayMetadataTrack(item, list)
                                    },
                                    onOpenArtist = { id, name ->
                                        openSheetTab = null
                                        onOpenArtist(id, name)
                                    },
                                    onOpenAlbum = { id, title ->
                                        openSheetTab = null
                                        onOpenAlbum(id, title)
                                    },
                                    glassStyle = true
                                )
                            }
                            val similar = playerState.trackMetadata?.artist?.relatedArtists.orEmpty()
                            if (similar.isNotEmpty()) {
                                item(key = "chain_similar_artists", contentType = "artist_strip") {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = "SIMILAR ARTISTS",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            items(
                                                items = similar,
                                                key = { it.browseId ?: it.title },
                                                contentType = { "similar_artist" }
                                            ) { sim ->
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    modifier = Modifier
                                                        .width(86.dp)
                                                        .clickable(enabled = !sim.browseId.isNullOrBlank()) {
                                                            sim.browseId?.let {
                                                                openSheetTab = null
                                                                onOpenArtist(it, sim.title)
                                                            }
                                                        }
                                                ) {
                                                    ArtworkImage(
                                                        url = sim.thumbnail,
                                                        contentDescription = sim.title,
                                                        shape = ArtworkShape.CIRCLE,
                                                        decodeSizePx = 192,
                                                        modifier = Modifier.size(64.dp)
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        text = sim.title,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        textAlign = TextAlign.Center
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    NowPlayingSheetTab.QUEUE -> {
                        if (playerState.queue.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Queue is empty.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                itemsIndexed(
                                    items = playerState.queue,
                                    key = { idx, qTrack -> "q_${qTrack.videoId}_$idx" },
                                    contentType = { _, _ -> "queue_row" }
                                ) { idx, qTrack ->
                                    val isCurrent = idx == playerState.currentTrackIndex
                                    val rowShape = RoundedCornerShape(14.dp)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                            .clip(rowShape)
                                            .background(
                                                if (isCurrent) {
                                                    Brush.verticalGradient(
                                                        colors = listOf(
                                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.48f else 0.62f),
                                                            MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.28f else 0.42f)
                                                        )
                                                    )
                                                } else {
                                                    Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                                                }
                                            )
                                            .then(
                                                if (isCurrent) {
                                                    Modifier.border(
                                                        width = 1.dp,
                                                        color = Color.White.copy(alpha = if (isDark) 0.28f else 0.72f),
                                                        shape = rowShape
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable { onPlayQueueIndex(idx) }
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.width(22.dp),
                                            textAlign = TextAlign.Center
                                        )
                                        ArtworkImage(
                                            url = qTrack.thumbnail,
                                            contentDescription = qTrack.title,
                                            decodeSizePx = 144,
                                            modifier = Modifier.size(42.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = qTrack.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = qTrack.artist,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        qTrack.duration?.let {
                                            Text(
                                                text = it,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    HorizontalDivider(
                                        color = if (isDark) Color.White.copy(alpha = 0.10f)
                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }
                }
            }
        }
    }
}

@Composable
private fun FullBleedBlendedArtwork(
    artworkUrl: String?,
    contentDescription: String,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val fadeMaskBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.White.copy(alpha = 0.55f),
                0.10f to Color.White,
                0.70f to Color.White,
                0.86f to Color.White.copy(alpha = 0.48f),
                1.00f to Color.Transparent
            )
        )
    }

    AnimatedContent(
        targetState = artworkUrl.orEmpty(),
        transitionSpec = {
            if (reducedMotion) fadeIn(tween(150)) togetherWith fadeOut(tween(150))
            else fadeIn(tween(420)) togetherWith fadeOut(tween(420))
        },
        label = "full_bleed_hero_artwork",
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(brush = fadeMaskBrush, blendMode = BlendMode.DstIn)
            }
    ) { url ->
        if (url.isNotBlank()) {
            val request = remember(context, url) {
                val crispUrl = upgradeArtworkUrl(url, 1080)
                ImageRequest.Builder(context)
                    .data(crispUrl)
                    .diskCacheKey(crispUrl)
                    .memoryCacheKey("${crispUrl}_hero_full")
                    .allowRgb565(false)
                    .precision(Precision.EXACT)
                    .scale(Scale.FILL)
                    .size(1200)
                    .crossfade(180)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.5f),
                    modifier = Modifier.size(72.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingSeekSection(
    trackId: String,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    bitrateKbps: Int,
    isPlaying: Boolean,
    isPlayableReady: Boolean,
    streamLoading: Boolean,
    onSeek: (Double) -> Unit,
    onOpenTrackInfo: () -> Unit
) {
    val progress by progressStateFlow.collectAsStateWithLifecycle()
    var isScrubbing by remember(trackId) { mutableStateOf(false) }
    var scrubPositionSec by remember(trackId) { mutableDoubleStateOf(0.0) }
    var pendingSeekSec by remember(trackId) { mutableStateOf<Double?>(null) }

    LaunchedEffect(pendingSeekSec) {
        if (pendingSeekSec != null) {
            delay(1_200L)
            pendingSeekSec = null
        }
    }

    LaunchedEffect(progress.currentTimeSec, pendingSeekSec) {
        val pending = pendingSeekSec
        if (pending != null && abs(progress.currentTimeSec - pending) <= 1.5) {
            pendingSeekSec = null
        }
    }

    val targetSec = when {
        isScrubbing -> scrubPositionSec
        pendingSeekSec != null -> pendingSeekSec!!
        else -> progress.currentTimeSec
    }
    val smoothSec by animateFloatAsState(
        targetValue = targetSec.toFloat(),
        animationSpec = if (!isScrubbing && pendingSeekSec == null && isPlaying) {
            tween(durationMillis = 180, easing = LinearEasing)
        } else {
            snap()
        },
        label = "seek_position_120hz"
    )
    // Snap immediately when scrubbing, settling a seek, or jumping > 1.2s
    val displaySec = if (isScrubbing || pendingSeekSec != null || abs(targetSec - smoothSec) > 1.2) {
        targetSec
    } else {
        smoothSec.toDouble()
    }
    val maxDurFloat = maxOf(1f, progress.durationSec.toFloat())
    val displayPercent = if (progress.durationSec > 0.0) {
        ((displaySec / progress.durationSec).toFloat()).coerceIn(0f, 1f)
    } else 0f
    val bufferedPercent = maxOf(displayPercent, progress.bufferedPercent.coerceIn(0f, 1f))
    val canSeek = !streamLoading && progress.durationSec > 0.0 && (isPlayableReady || isPlaying || progress.bufferedPercent > 0f || progress.currentTimeSec > 0.0)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Slider(
            value = displaySec.toFloat().coerceIn(0f, maxDurFloat),
            onValueChange = { next ->
                isScrubbing = true
                scrubPositionSec = next.toDouble()
            },
            onValueChangeFinished = {
                val target = scrubPositionSec
                pendingSeekSec = target
                isScrubbing = false
                onSeek(target)
            },
            valueRange = 0f..maxDurFloat,
            enabled = canSeek,
            thumb = {
                Box(
                    modifier = Modifier
                        .size(if (isScrubbing) 14.dp else 8.dp)
                        .clip(CircleShape)
                        .background(
                            if (isScrubbing) Color.White else Color.Transparent
                        )
                )
            },
            track = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isScrubbing) 9.dp else 7.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.24f))
                ) {
                    if (bufferedPercent > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(bufferedPercent)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.36f))
                        )
                    }
                    if (displayPercent > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(displayPercent)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(Color.White)
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("now_playing_seek_slider")
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDurationSeconds(displaySec),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.78f)
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenTrackInfo)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("now_playing_audio_quality_badge"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Headphones,
                    contentDescription = "Track and audio info",
                    tint = Color.White.copy(alpha = 0.70f),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = if (bitrateKbps > 0) "$bitrateKbps kbps · 48 kHz" else "Source Audio · 48 kHz",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1
                )
            }
            Text(
                text = if (streamLoading && progress.durationSec <= 0.0) {
                    "--:--"
                } else {
                    formatDurationSeconds(progress.durationSec)
                },
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.78f)
            )
        }
    }
}

private fun findActiveLyricIndexBinary(lines: List<SyncedLyricLine>, currentSec: Double): Int {
    if (lines.isEmpty()) return -1
    val target = currentSec + 0.18
    var low = 0
    var high = lines.lastIndex
    var ans = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (lines[mid].timeSec <= target) {
            ans = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return ans
}

@Composable
private fun LyricsPanelContent(
    lyricsData: MusicLyricsResponse?,
    loading: Boolean,
    lyricsError: UiError?,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    onSeekToLine: (Double) -> Unit,
    onRetryLyrics: () -> Unit
) {
    val listState = rememberLazyListState()
    val progressState = progressStateFlow.collectAsStateWithLifecycle()
    val activeLyricIndex by remember(lyricsData) {
        derivedStateOf {
            if (lyricsData == null || !lyricsData.synced || lyricsData.lines.isEmpty()) -1
            else findActiveLyricIndexBinary(lyricsData.lines, progressState.value.currentTimeSec)
        }
    }

    LaunchedEffect(activeLyricIndex) {
        if (activeLyricIndex >= 0) {
            listState.animateScrollToItem(maxOf(0, activeLyricIndex - 2))
        }
    }

    when {
        loading -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator()
                    Text("Loading synced lyrics...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        lyricsData != null && lyricsData.synced && lyricsData.lines.isNotEmpty() -> {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "lyrics_hdr", contentType = "lyrics_header") {
                    Text(
                        text = "SYNCED LYRICS · TAP ANY LINE TO SEEK",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                itemsIndexed(
                    items = lyricsData.lines,
                    key = { idx, line -> "lyr_${line.timeMs}_$idx" },
                    contentType = { _, _ -> "lyric_line" }
                ) { idx, line ->
                    val isActive = idx == activeLyricIndex
                    val isDarkLyrics = isSdDarkTheme()
                    val lyricRowShape = RoundedCornerShape(14.dp)
                    val lineColor = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(lyricRowShape)
                            .background(
                                if (isActive) {
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDarkLyrics) 0.50f else 0.62f),
                                            MaterialTheme.colorScheme.surface.copy(alpha = if (isDarkLyrics) 0.28f else 0.44f)
                                        )
                                    )
                                } else {
                                    Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
                                }
                            )
                            .then(
                                if (isActive) {
                                    Modifier.border(
                                        width = 1.dp,
                                        color = Color.White.copy(alpha = if (isDarkLyrics) 0.28f else 0.72f),
                                        shape = lyricRowShape
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable { onSeekToLine(line.timeSec) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = formatDurationSeconds(line.timeSec),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(40.dp)
                        )
                        Text(
                            text = line.text,
                            style = if (isActive) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Medium,
                            color = lineColor
                        )
                    }
                }
            }
        }

        lyricsData != null && lyricsData.plainLyrics.isNotBlank() -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(18.dp)
            ) {
                item {
                    Text(
                        text = "LYRICS",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                    Text(
                        text = lyricsData.plainLyrics,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 24.sp
                    )
                }
            }
        }

        lyricsError != null -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                ErrorBannerCard(
                    error = lyricsError,
                    onRetry = onRetryLyrics
                )
            }
        }

        else -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "No lyrics available for this track",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Try another song or open the Artist & Albums tab to explore the discography.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingMetadataRow(
    playerState: MusicPlayerUiState,
    track: QueueTrack,
    heroArtworkUrl: String?,
    isFavorite: Boolean,
    onAddToQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
    onOpenSheetTab: (NowPlayingSheetTab) -> Unit,
    onShare: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onCollapse: () -> Unit
) {
    var moreMenuExpanded by remember { mutableStateOf(false) }
    val artistsList = playerState.songDetails?.artists?.takeIf { it.isNotEmpty() } ?: track.artists
    val primaryArtist = artistsList.firstOrNull { !it.browseId.isNullOrBlank() }
    val fallbackArtistId = playerState.trackMetadata?.artist?.browseId?.takeIf { it.isNotBlank() }
    val effectiveArtistId = primaryArtist?.browseId ?: fallbackArtistId
    val effectiveArtistName = primaryArtist?.name ?: playerState.trackMetadata?.artist?.name ?: track.artist
    val albumRef = playerState.songDetails?.album ?: track.album
    val effectiveAlbumId = albumRef?.browseId?.takeIf { it.isNotBlank() }
        ?: playerState.trackMetadata?.album?.browseId?.takeIf { it.isNotBlank() }
    val effectiveAlbumName = albumRef?.name ?: playerState.trackMetadata?.album?.title

    val navigateToArtist: () -> Unit = {
        if (effectiveArtistId != null) {
            onOpenArtist(effectiveArtistId, effectiveArtistName)
        } else {
            onOpenSheetTab(NowPlayingSheetTab.CHAIN)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (track.videoId == playerState.activeTrack?.videoId) {
                    playerState.songDetails?.title ?: track.title
                } else {
                    track.title
                },
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = artistsList.displayNames(track.artist),
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = Color.White.copy(alpha = 0.74f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .defaultMinSize(minHeight = 28.dp)
                    .clickable(onClick = navigateToArtist)
                    .testTag("now_playing_artist_name")
            )
        }

        // Functional (+) Add to Queue
        val addQueueInteraction = remember { MutableInteractionSource() }
        IconButton(
            onClick = onAddToQueue,
            interactionSource = addQueueInteraction,
            modifier = Modifier
                .size(48.dp)
                .pressScale(addQueueInteraction, pressedScale = 0.88f)
                .testTag("now_playing_add_queue_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.AddCircleOutline,
                contentDescription = "Add to queue",
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(23.dp)
            )
        }

        // Functional (Star) Persistent Favorite Toggle
        val favInteraction = remember { MutableInteractionSource() }
        IconButton(
            onClick = onToggleFavorite,
            interactionSource = favInteraction,
            modifier = Modifier
                .size(48.dp)
                .pressScale(favInteraction, pressedScale = 0.86f)
                .testTag("now_playing_favorite_button")
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                contentDescription = if (isFavorite) "Remove from favorites" else "Save to favorites",
                tint = if (isFavorite) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(24.dp)
            )
        }

        // Functional (More) Track Actions Menu
        Box {
            val moreInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = { moreMenuExpanded = true },
                interactionSource = moreInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(moreInteraction, pressedScale = 0.88f)
                    .testTag("now_playing_more_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "More track options",
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(23.dp)
                )
            }
            val menuShape = RoundedCornerShape(22.dp)
            val glassMenuItemColors = MenuDefaults.itemColors(
                textColor = Color.White,
                leadingIconColor = Color.White.copy(alpha = 0.88f)
            )
            DropdownMenu(
                expanded = moreMenuExpanded,
                onDismissRequest = { moreMenuExpanded = false },
                shape = menuShape,
                containerColor = Color.Transparent,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier
                    .widthIn(min = 224.dp)
                    .testTag("now_playing_more_glass_menu")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(menuShape)
                ) {
                    BlurredAlbumBackdrop(
                        artworkUrl = heroArtworkUrl,
                        blurRadius = 48.dp,
                        scrimAlphaMultiplier = 0.72f,
                        useAmbientHalo = true,
                        forceImmersiveDark = true,
                        modifier = Modifier.matchParentSize()
                    )
                    GlossyGlassSurface(
                        shape = menuShape,
                        shadowElevation = 0.dp,
                        frostedAlpha = 0.34f,
                        specularStrength = 1.50f,
                        forceDarkGlass = true,
                        contentColor = Color.White,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Go to artist", fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                colors = glassMenuItemColors,
                                onClick = {
                                    moreMenuExpanded = false
                                    navigateToArtist()
                                }
                            )
                            if (effectiveAlbumId != null) {
                                DropdownMenuItem(
                                    text = { Text("Go to album", fontWeight = FontWeight.Medium) },
                                    leadingIcon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                                    colors = glassMenuItemColors,
                                    onClick = {
                                        moreMenuExpanded = false
                                        onOpenAlbum(effectiveAlbumId, effectiveAlbumName)
                                    }
                                )
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                            DropdownMenuItem(
                                text = { Text("Lyrics", fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Rounded.Lyrics, contentDescription = null) },
                                colors = glassMenuItemColors,
                                onClick = {
                                    moreMenuExpanded = false
                                    onOpenSheetTab(NowPlayingSheetTab.LYRICS)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Up Next (${playerState.queue.size})", fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                                colors = glassMenuItemColors,
                                onClick = {
                                    moreMenuExpanded = false
                                    onOpenSheetTab(NowPlayingSheetTab.QUEUE)
                                }
                            )
                            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                            DropdownMenuItem(
                                text = { Text(if (playerState.shuffleEnabled) "Shuffle: On" else "Shuffle: Off", fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null) },
                                colors = glassMenuItemColors,
                                onClick = {
                                    moreMenuExpanded = false
                                    onToggleShuffle()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when (playerState.repeatMode) {
                                            RepeatMode.OFF -> "Repeat: Off"
                                            RepeatMode.ALL -> "Repeat: All"
                                            RepeatMode.ONE -> "Repeat: One"
                                        },
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (playerState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                        contentDescription = null
                                    )
                                },
                                colors = glassMenuItemColors,
                                onClick = {
                                    moreMenuExpanded = false
                                    onCycleRepeat()
                                }
                            )
                            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                            DropdownMenuItem(
                                text = { Text("Share song", fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                colors = glassMenuItemColors,
                                onClick = {
                                    moreMenuExpanded = false
                                    onShare()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Collapse to mini-player", fontWeight = FontWeight.Medium) },
                                leadingIcon = { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null) },
                                colors = glassMenuItemColors,
                                onClick = {
                                    moreMenuExpanded = false
                                    onCollapse()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingErrorBanner(
    playerState: MusicPlayerUiState,
    onRetry: () -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = playerState.playbackError != null,
        enter = SdMotion.expandVerticalSpring() + scaleIn(tween(200), initialScale = 0.96f),
        exit = SdMotion.shrinkVerticalSpring()
    ) {
    playerState.playbackError?.let { err ->
        val errIcon = when (err.code) {
            PlaybackErrorCode.NETWORK -> Icons.Rounded.WifiOff
            PlaybackErrorCode.TIMEOUT -> Icons.Rounded.Schedule
            else -> Icons.Rounded.ErrorOutline
        }
        Column {
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("now_playing_error_banner")
        ) {
            Column(
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(errIcon, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Text(
                        text = err.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("now_playing_error_dismiss_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss playback error",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (err.recoverable || playerState.queue.size > 1) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (err.recoverable) {
                            TextButton(
                                onClick = onRetry,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("now_playing_error_retry_button")
                            ) {
                                Text("Retry", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (playerState.queue.size > 1) {
                            TextButton(
                                onClick = onNext,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("now_playing_error_skip_button")
                            ) {
                                Text("Skip", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
        }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingControlsBlock(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    bitrateKbps: Int,
    outputDeviceName: String,
    openSheetTab: NowPlayingSheetTab?,
    onSeek: (Double) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSetVolume: (Float) -> Unit,
    onVolumeChangeFinished: () -> Unit,
    onToggleMute: () -> Unit,
    onSelectSheetTab: (NowPlayingSheetTab) -> Unit,
    onOpenAudioOutput: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_glass_controls_deck"),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Seek Slider + Elapsed / Bitrate / Duration row
        NowPlayingSeekSection(
            trackId = playerState.activeTrack?.videoId.orEmpty(),
            progressStateFlow = progressStateFlow,
            bitrateKbps = bitrateKbps,
            isPlaying = playerState.isPlaying,
            isPlayableReady = playerState.isPlayableReady,
            streamLoading = playerState.streamLoading,
            onSeek = onSeek,
            onOpenTrackInfo = { onSelectSheetTab(NowPlayingSheetTab.CHAIN) }
        )

        // 2. Minimalist Large Floating White Transport Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val prevInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onPrevious,
                interactionSource = prevInteraction,
                modifier = Modifier
                    .size(64.dp)
                    .pressScale(prevInteraction, pressedScale = 0.88f)
                    .testTag("now_playing_prev_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FastRewind,
                    contentDescription = "Previous",
                    tint = Color.White,
                    modifier = Modifier.size(44.dp)
                )
            }

            val playInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .pressScale(playInteraction, pressedScale = 0.90f)
                    .clickable(
                        interactionSource = playInteraction,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClick = onTogglePlayPause
                    )
                    .testTag("now_playing_play_pause_button"),
                contentAlignment = Alignment.Center
            ) {
                val playStateCode = when {
                    playerState.streamLoading || playerState.isBuffering -> 0
                    playerState.isPlaying -> 1
                    else -> 2
                }
                AnimatedContent(
                    targetState = playStateCode,
                    transitionSpec = {
                        (fadeIn(tween(150)) + scaleIn(tween(180, easing = SdMotion.EmphasizedDecelerate), 0.78f)) togetherWith
                            (fadeOut(tween(110)) + scaleOut(tween(110), 0.78f))
                    },
                    label = "now_playing_play_pause_icon"
                ) { state ->
                    when (state) {
                        0 -> CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(34.dp),
                            strokeWidth = 3.dp
                        )
                        1 -> Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = "Pause",
                            tint = Color.White,
                            modifier = Modifier.size(56.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play",
                            tint = Color.White,
                            modifier = Modifier.size(58.dp)
                        )
                    }
                }
            }

            val nextInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onNext,
                interactionSource = nextInteraction,
                modifier = Modifier
                    .size(64.dp)
                    .pressScale(nextInteraction, pressedScale = 0.88f)
                    .testTag("now_playing_next_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FastForward,
                    contentDescription = "Next",
                    tint = Color.White,
                    modifier = Modifier.size(44.dp)
                )
            }
        }

        // 3. Slim White Pill Volume Bar (synced with STREAM_MUSIC; both side icons functional)
        val displayVolume = if (playerState.isMuted) 0f else playerState.volume.coerceIn(0f, 1f)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onToggleMute,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("now_playing_mute_button")
            ) {
                Icon(
                    imageVector = if (playerState.isMuted || displayVolume == 0f) {
                        Icons.AutoMirrored.Rounded.VolumeOff
                    } else {
                        Icons.AutoMirrored.Rounded.VolumeDown
                    },
                    contentDescription = if (playerState.isMuted || displayVolume == 0f) "Unmute" else "Mute",
                    tint = Color.White.copy(alpha = 0.76f),
                    modifier = Modifier.size(20.dp)
                )
            }
            Slider(
                value = displayVolume,
                onValueChange = onSetVolume,
                onValueChangeFinished = onVolumeChangeFinished,
                valueRange = 0f..1f,
                thumb = {
                    Box(modifier = Modifier.size(1.dp))
                },
                track = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.24f))
                    ) {
                        if (displayVolume > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(displayVolume)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White)
                            )
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("now_playing_volume_slider")
            )
            IconButton(
                onClick = {
                    val boosted = (displayVolume + 0.1f).coerceAtMost(1f)
                    onSetVolume(boosted)
                    onVolumeChangeFinished()
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("now_playing_volume_up_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Increase volume",
                    tint = Color.White.copy(alpha = 0.76f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        playerState.volumeControlWarning?.let { warning ->
            Text(
                text = warning,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.75f),
                textAlign = TextAlign.Center
            )
        }

        // 4. Bottom Action Row: Lyrics | 3-Segment Frosted Glass Pill (Shuffle / Artist / Repeat) | Queue
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = { onSelectSheetTab(NowPlayingSheetTab.LYRICS) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("now_playing_lyrics_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = "Lyrics",
                        tint = if (openSheetTab == NowPlayingSheetTab.LYRICS) Color.White else Color.White.copy(alpha = 0.74f),
                        modifier = Modifier.size(23.dp)
                    )
                }

                // 3-Segment Frosted Glass Pill matching the reference screenshot
                Row(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.22f),
                                    Color.White.copy(alpha = 0.13f)
                                )
                            )
                        )
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.36f),
                                    Color.White.copy(alpha = 0.10f)
                                )
                            ),
                            shape = RoundedCornerShape(999.dp)
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassPillSegmentButton(
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = "Toggle shuffle",
                        active = playerState.shuffleEnabled,
                        onClick = onToggleShuffle,
                        modifier = Modifier.testTag("now_playing_shuffle_button")
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(Color.White.copy(alpha = 0.20f))
                    )
                    GlassPillSegmentButton(
                        icon = Icons.Rounded.Groups,
                        contentDescription = "Artist and albums",
                        active = openSheetTab == NowPlayingSheetTab.CHAIN,
                        onClick = { onSelectSheetTab(NowPlayingSheetTab.CHAIN) },
                        modifier = Modifier.testTag("now_playing_artist_sheet_button")
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(Color.White.copy(alpha = 0.20f))
                    )
                    GlassPillSegmentButton(
                        icon = if (playerState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Cycle repeat mode",
                        active = playerState.repeatMode != RepeatMode.OFF,
                        onClick = onCycleRepeat,
                        modifier = Modifier.testTag("now_playing_repeat_button")
                    )
                }

                IconButton(
                    onClick = { onSelectSheetTab(NowPlayingSheetTab.QUEUE) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("now_playing_queue_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = "Up next queue",
                        tint = if (openSheetTab == NowPlayingSheetTab.QUEUE) Color.White else Color.White.copy(alpha = 0.74f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Active Audio Output / Device Model Label (tapping opens Android system audio/volume panel)
            Text(
                text = outputDeviceName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.66f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onOpenAudioOutput)
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .testTag("now_playing_output_device_label")
            )
        }
    }
}

@Composable
private fun GlassPillSegmentButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val segmentBg by animateColorAsState(
        targetValue = if (active) Color.White.copy(alpha = 0.24f) else Color.Transparent,
        animationSpec = tween(180),
        label = "glass_pill_segment_bg"
    )
    val iconTint by animateColorAsState(
        targetValue = if (active) Color.White else Color.White.copy(alpha = 0.76f),
        animationSpec = tween(180),
        label = "glass_pill_segment_tint"
    )
    Box(
        modifier = modifier
            .width(64.dp)
            .fillMaxHeight()
            .background(segmentBg)
            .pressScale(interaction, pressedScale = 0.92f)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(21.dp)
            )
            if (active) {
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }
    }
}
