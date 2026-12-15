package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.data.model.*
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.ArtistMetadataCard
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.ErrorBannerCard
import com.sdmusic.app.ui.components.TrackMetadataCard
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.pressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class NowPlayingSheetTab(val label: String) {
    LYRICS("Lyrics"),
    CHAIN("Artist & Albums"),
    QUEUE("Up Next")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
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
    onSelectStreamIdx: (Int) -> Unit,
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
    var showQualityMenu by remember { mutableStateOf(false) }

    val heroArtScale by animateFloatAsState(
        targetValue = if (playerState.isPlaying || reducedMotion) 1f else 0.93f,
        animationSpec = SdMotion.expressiveSpring(),
        label = "now_playing_hero_art_scale"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val isLandscapeWide = maxWidth > maxHeight && maxWidth >= 560.dp
            val isCompactWidth = maxWidth < 360.dp
            val isShortHeight = maxHeight < 640.dp
            val hPad = if (isCompactWidth) 14.dp else 20.dp
            val vPad = if (isShortHeight) 6.dp else 10.dp
            val portraitArtSize = minOf(maxWidth * 0.68f, maxHeight * 0.34f).coerceIn(132.dp, 276.dp)
            val landscapeArtSize = minOf(maxHeight * 0.66f, maxWidth * 0.34f).coerceIn(132.dp, 280.dp)
            val playButtonSize = if (isCompactWidth || isShortHeight) 58.dp else 64.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = hPad, vertical = vPad),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Header Row: Back + Title + Live Audio Quality Selector
                Row(
                    modifier = Modifier
                        .widthIn(max = if (isLandscapeWide) 920.dp else 560.dp)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FilledTonalIconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }

                    Text(
                        text = "Now Playing",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )

                    val streams = playerState.streamData?.streams.orEmpty()
                    if (streams.size > 1) {
                        Box {
                            OutlinedButton(
                                onClick = { showQualityMenu = true },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Text(
                                    text = playerState.activeStreamQualityLabel ?: "Auto",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DropdownMenu(
                                expanded = showQualityMenu,
                                onDismissRequest = { showQualityMenu = false }
                            ) {
                                streams.forEachIndexed { idx, opt ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (opt.bitrate > 0) formatBitrateLabel(opt.bitrate) else opt.audioQuality,
                                                fontWeight = if (idx == playerState.selectedStreamIdx) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        trailingIcon = if (idx == playerState.selectedStreamIdx) {
                                            { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }
                                        } else null,
                                        onClick = {
                                            showQualityMenu = false
                                            onSelectStreamIdx(idx)
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.size(48.dp))
                    }
                }

                if (isLandscapeWide) {
                    // Two-pane Landscape / Wide Phone Layout
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 920.dp)
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = track,
                                contentKey = { it.videoId },
                                transitionSpec = { SdMotion.contentCrossfade(reducedMotion) },
                                label = "landscape_artwork_switch"
                            ) { active ->
                                ArtworkImage(
                                    url = if (active.videoId == track.videoId) {
                                        playerState.songDetails?.thumbnail ?: active.thumbnail
                                    } else {
                                        active.thumbnail
                                    },
                                    contentDescription = active.title,
                                    shape = ArtworkShape.LARGE,
                                    fallbackIconSize = 64.dp,
                                    decodeSizePx = 640,
                                    modifier = Modifier
                                        .size(landscapeArtSize)
                                        .graphicsLayer {
                                            scaleX = heroArtScale
                                            scaleY = heroArtScale
                                        }
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
                        ) {
                            AnimatedContent(
                                targetState = track,
                                contentKey = { it.videoId },
                                transitionSpec = { SdMotion.contentCrossfade(reducedMotion) },
                                label = "landscape_meta_switch"
                            ) { active ->
                                NowPlayingMetadataBlock(
                                    playerState = playerState,
                                    track = active,
                                    centered = false,
                                    onOpenArtist = onOpenArtist,
                                    onOpenAlbum = onOpenAlbum
                                )
                            }
                            NowPlayingErrorBanner(
                                playerState = playerState,
                                onRetry = onRetry,
                                onNext = onNext,
                                onDismiss = onDismissError
                            )
                            NowPlayingControlsBlock(
                                playerState = playerState,
                                progressStateFlow = progressStateFlow,
                                playButtonSize = playButtonSize,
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
                                onSelectSheetTab = { openSheetTab = it }
                            )
                        }
                    }
                } else {
                    // Portrait Adaptive Layout (fills viewport when room exists, scrolls cleanly on compact/large font)
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val bodyMinHeight = maxHeight
                        Column(
                            modifier = Modifier
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .heightIn(min = bodyMinHeight),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = if (isShortHeight) 8.dp else 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                AnimatedContent(
                                    targetState = track,
                                    contentKey = { it.videoId },
                                    transitionSpec = { SdMotion.contentCrossfade(reducedMotion) },
                                    label = "portrait_artwork_switch"
                                ) { active ->
                                    ArtworkImage(
                                        url = if (active.videoId == track.videoId) {
                                            playerState.songDetails?.thumbnail ?: active.thumbnail
                                        } else {
                                            active.thumbnail
                                        },
                                        contentDescription = active.title,
                                        shape = ArtworkShape.LARGE,
                                        fallbackIconSize = 64.dp,
                                        decodeSizePx = 640,
                                        modifier = Modifier
                                            .size(portraitArtSize)
                                            .graphicsLayer {
                                                scaleX = heroArtScale
                                                scaleY = heroArtScale
                                            }
                                    )
                                }

                                Spacer(Modifier.height(if (isShortHeight) 14.dp else 20.dp))

                                AnimatedContent(
                                    targetState = track,
                                    contentKey = { it.videoId },
                                    transitionSpec = { SdMotion.contentCrossfade(reducedMotion) },
                                    label = "portrait_meta_switch"
                                ) { active ->
                                    NowPlayingMetadataBlock(
                                        playerState = playerState,
                                        track = active,
                                        centered = true,
                                        onOpenArtist = onOpenArtist,
                                        onOpenAlbum = onOpenAlbum
                                    )
                                }

                                NowPlayingErrorBanner(
                                    playerState = playerState,
                                    onRetry = onRetry,
                                    onNext = onNext,
                                    onDismiss = onDismissError
                                )
                            }

                            NowPlayingControlsBlock(
                                playerState = playerState,
                                progressStateFlow = progressStateFlow,
                                playButtonSize = playButtonSize,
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
                                onSelectSheetTab = { openSheetTab = it }
                            )
                        }
                    }
                }
            }
        }
    }

    // Slide-Up Bottom Sheet Panel
    if (openSheetTab != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { openSheetTab = null },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.80f)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                TabRow(selectedTabIndex = openSheetTab!!.ordinal) {
                    NowPlayingSheetTab.entries.forEach { tab ->
                        Tab(
                            selected = openSheetTab == tab,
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
                    targetState = openSheetTab!!,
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
                                    streamQualityLabel = playerState.activeStreamQualityLabel,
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
                                    onOpenLyrics = { openSheetTab = NowPlayingSheetTab.LYRICS }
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
                                    }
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
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                else Color.Transparent
                                            )
                                            .clickable { onPlayQueueIndex(idx) }
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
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
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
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
private fun NowPlayingSeekSection(
    trackId: String,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    isPlaying: Boolean,
    isPlayableReady: Boolean,
    streamLoading: Boolean,
    onSeek: (Double) -> Unit
) {
    val progress by progressStateFlow.collectAsState()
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
            tween(durationMillis = 240, easing = LinearEasing)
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

    Column {
        Box(contentAlignment = Alignment.CenterStart) {
            LinearProgressIndicator(
                progress = { maxOf(displayPercent, progress.bufferedPercent) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.32f),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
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
                enabled = (isPlayableReady || isPlaying) && !streamLoading && progress.durationSec > 0.0,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDurationSeconds(displaySec),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (streamLoading) "Loading..." else formatDurationSeconds(progress.durationSec),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
    val progress by progressStateFlow.collectAsState()
    val activeLyricIndex by remember(lyricsData) {
        derivedStateOf {
            if (lyricsData == null || !lyricsData.synced || lyricsData.lines.isEmpty()) -1
            else findActiveLyricIndexBinary(lyricsData.lines, progress.currentTimeSec)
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
                    val rowBg by animateColorAsState(
                        targetValue = if (isActive) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            Color.Transparent
                        },
                        animationSpec = tween(220, easing = SdMotion.StandardEasing),
                        label = "lyric_row_bg"
                    )
                    val lineColor by animateColorAsState(
                        targetValue = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(200, easing = SdMotion.StandardEasing),
                        label = "lyric_line_color"
                    )
                    val lineScale by animateFloatAsState(
                        targetValue = if (isActive) 1.03f else 1f,
                        animationSpec = SdMotion.spatialSpring(),
                        label = "lyric_line_scale"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(rowBg)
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
                            color = lineColor,
                            modifier = Modifier.graphicsLayer {
                                scaleX = lineScale
                                scaleY = lineScale
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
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
private fun NowPlayingMetadataBlock(
    playerState: MusicPlayerUiState,
    track: QueueTrack,
    centered: Boolean,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit
) {
    val alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Text(
            text = playerState.songDetails?.title ?: track.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Black,
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(6.dp))

        val artistsList = playerState.songDetails?.artists?.takeIf { it.isNotEmpty() } ?: track.artists
        val primaryArtist = artistsList.firstOrNull { !it.browseId.isNullOrBlank() }
        Text(
            text = artistsList.displayNames(track.artist),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (primaryArtist != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = textAlign,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .defaultMinSize(minHeight = 28.dp)
                .clickable(enabled = primaryArtist != null) {
                    primaryArtist?.browseId?.let { onOpenArtist(it, primaryArtist.name) }
                }
        )

        val albumRef = playerState.songDetails?.album ?: track.album
        if (albumRef != null) {
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.clickable(enabled = !albumRef.browseId.isNullOrBlank()) {
                    albumRef.browseId?.let { onOpenAlbum(it, albumRef.name) }
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Album,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = albumRef.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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

@Composable
private fun NowPlayingControlsBlock(
    playerState: MusicPlayerUiState,
    progressStateFlow: StateFlow<PlaybackProgressState>,
    playButtonSize: androidx.compose.ui.unit.Dp,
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
    onSelectSheetTab: (NowPlayingSheetTab) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Seek Slider with Buffered Progress Bar (isolated from parent recompositions)
        NowPlayingSeekSection(
            trackId = playerState.activeTrack?.videoId.orEmpty(),
            progressStateFlow = progressStateFlow,
            isPlaying = playerState.isPlaying,
            isPlayableReady = playerState.isPlayableReady,
            streamLoading = playerState.streamLoading,
            onSeek = onSeek
        )

        // Transport Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val shuffleInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onToggleShuffle,
                interactionSource = shuffleInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(shuffleInteraction, pressedScale = 0.88f)
            ) {
                val shuffleTint by animateColorAsState(
                    targetValue = if (playerState.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(180),
                    label = "shuffle_tint"
                )
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = shuffleTint
                )
            }
            val prevInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onPrevious,
                interactionSource = prevInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(prevInteraction, pressedScale = 0.88f)
                    .testTag("now_playing_prev_button")
            ) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(30.dp))
            }
            val playInteraction = remember { MutableInteractionSource() }
            FilledIconButton(
                onClick = onTogglePlayPause,
                interactionSource = playInteraction,
                modifier = Modifier
                    .size(playButtonSize)
                    .pressScale(playInteraction, pressedScale = 0.91f)
                    .testTag("now_playing_play_pause_button"),
                shape = RoundedCornerShape(20.dp)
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
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp
                        )
                        1 -> Icon(
                            imageVector = Icons.Rounded.Pause,
                            contentDescription = "Pause",
                            modifier = Modifier.size(34.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Play",
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }
            val nextInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onNext,
                interactionSource = nextInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(nextInteraction, pressedScale = 0.88f)
                    .testTag("now_playing_next_button")
            ) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(30.dp))
            }
            val repeatInteraction = remember { MutableInteractionSource() }
            IconButton(
                onClick = onCycleRepeat,
                interactionSource = repeatInteraction,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(repeatInteraction, pressedScale = 0.88f)
            ) {
                val repeatTint by animateColorAsState(
                    targetValue = if (playerState.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(180),
                    label = "repeat_tint"
                )
                Icon(
                    imageVector = if (playerState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "Repeat mode",
                    tint = repeatTint
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

        // Volume Slider + Mute Toggle (synced with device STREAM_MUSIC)
        val displayVolume = if (playerState.isMuted) 0f else playerState.volume.coerceIn(0f, 1f)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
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
                        Icons.AutoMirrored.Rounded.VolumeUp
                    },
                    contentDescription = if (playerState.isMuted || displayVolume == 0f) "Unmute" else "Mute",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Slider(
                value = displayVolume,
                onValueChange = onSetVolume,
                onValueChangeFinished = onVolumeChangeFinished,
                valueRange = 0f..1f,
                modifier = Modifier
                    .weight(1f)
                    .testTag("now_playing_volume_slider")
            )
            Text(
                text = "${(displayVolume * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .widthIn(min = 38.dp)
                    .testTag("now_playing_volume_percent"),
                textAlign = TextAlign.End,
                maxLines = 1
            )
        }

        // 3-Tab Slide-Up Sheet Triggers (Lyrics | Artist & Albums | Queue)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SheetTriggerChip(
                label = "Lyrics",
                icon = Icons.Rounded.Lyrics,
                selected = openSheetTab == NowPlayingSheetTab.LYRICS,
                onClick = { onSelectSheetTab(NowPlayingSheetTab.LYRICS) },
                modifier = Modifier.weight(1f)
            )
            SheetTriggerChip(
                label = "Artist",
                icon = Icons.Rounded.AutoAwesome,
                selected = openSheetTab == NowPlayingSheetTab.CHAIN,
                onClick = { onSelectSheetTab(NowPlayingSheetTab.CHAIN) },
                modifier = Modifier.weight(1f)
            )
            SheetTriggerChip(
                label = "Queue (${playerState.queue.size})",
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                selected = openSheetTab == NowPlayingSheetTab.QUEUE,
                onClick = { onSelectSheetTab(NowPlayingSheetTab.QUEUE) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SheetTriggerChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        animationSpec = tween(200, easing = SdMotion.StandardEasing),
        label = "sheet_chip_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(200, easing = SdMotion.StandardEasing),
        label = "sheet_chip_fg"
    )
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        contentColor = contentColor,
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(interaction, pressedScale = 0.95f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
