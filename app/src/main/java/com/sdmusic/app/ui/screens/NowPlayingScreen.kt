package com.sdmusic.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.data.model.*
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.ArtistMetadataCard
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.TrackMetadataCard
import kotlinx.coroutines.flow.StateFlow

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
    onToggleMute: () -> Unit,
    onSelectStreamIdx: (Int) -> Unit,
    onRetry: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onPlayMetadataTrack: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onQueueMetadataTrack: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onOpenAlbum: (String, String?) -> Unit
) {
    val track = playerState.activeTrack ?: return
    var openSheetTab by remember { mutableStateOf<NowPlayingSheetTab?>(null) }
    var showQualityMenu by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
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
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Header Row: Back + Title + Live Audio Quality Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FilledTonalIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }

                Text(
                    text = "Now Playing",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )

                val streams = playerState.streamData?.streams.orEmpty()
                if (streams.size > 1) {
                    Box {
                        OutlinedButton(
                            onClick = { showQualityMenu = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(
                                text = playerState.activeStreamQualityLabel ?: "Auto",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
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
                    Spacer(Modifier.size(44.dp))
                }
            }

            // Center Hero: Artwork + Track Metadata + Error Banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                ArtworkImage(
                    url = playerState.songDetails?.thumbnail ?: track.thumbnail,
                    contentDescription = track.title,
                    shape = ArtworkShape.LARGE,
                    fallbackIconSize = 64.dp,
                    decodeSizePx = 640,
                    modifier = Modifier
                        .sizeIn(maxWidth = 276.dp, maxHeight = 276.dp)
                        .fillMaxWidth(0.74f)
                        .aspectRatio(1f)
                )

                Spacer(Modifier.height(22.dp))

                Text(
                    text = playerState.songDetails?.title ?: track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = primaryArtist != null) {
                        primaryArtist?.browseId?.let { onOpenArtist(it, primaryArtist.name) }
                    }
                )

                val albumRef = playerState.songDetails?.album ?: track.album
                if (albumRef != null) {
                    Spacer(Modifier.height(4.dp))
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

                playerState.playbackError?.let { err ->
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            Text(
                                text = err.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            if (err.recoverable) {
                                TextButton(onClick = onRetry) {
                                    Text("Retry", fontWeight = FontWeight.Bold)
                                }
                            }
                            if (playerState.queue.size > 1) {
                                TextButton(onClick = onNext) {
                                    Text("Skip", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Controls: Seek Bar + Transport + Volume + Slide-Up Panel Triggers
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Seek Slider with Buffered Progress Bar (isolated from parent recompositions)
                NowPlayingSeekSection(
                    progressStateFlow = progressStateFlow,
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
                    IconButton(onClick = onToggleShuffle) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (playerState.shuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(30.dp))
                    }
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(64.dp),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        if (playerState.streamLoading || playerState.isBuffering) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 3.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(30.dp))
                    }
                    IconButton(onClick = onCycleRepeat) {
                        Icon(
                            imageVector = if (playerState.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = "Repeat mode",
                            tint = if (playerState.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                // Volume Slider + Mute Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onToggleMute, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (playerState.isMuted || playerState.volume == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (playerState.isMuted) "Unmute" else "Mute",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Slider(
                        value = if (playerState.isMuted) 0f else playerState.volume,
                        onValueChange = onSetVolume,
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${((if (playerState.isMuted) 0f else playerState.volume) * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(36.dp),
                        textAlign = TextAlign.End
                    )
                }

                // 3-Tab Slide-Up Sheet Triggers (Lyrics | Artist & Albums | Up Next)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SheetTriggerChip(
                        label = "Lyrics",
                        icon = Icons.Rounded.Lyrics,
                        selected = openSheetTab == NowPlayingSheetTab.LYRICS,
                        onClick = { openSheetTab = NowPlayingSheetTab.LYRICS },
                        modifier = Modifier.weight(1f)
                    )
                    SheetTriggerChip(
                        label = "Artist",
                        icon = Icons.Rounded.AutoAwesome,
                        selected = openSheetTab == NowPlayingSheetTab.CHAIN,
                        onClick = { openSheetTab = NowPlayingSheetTab.CHAIN },
                        modifier = Modifier.weight(1f)
                    )
                    SheetTriggerChip(
                        label = "Up Next (${playerState.queue.size})",
                        icon = Icons.Rounded.QueueMusic,
                        selected = openSheetTab == NowPlayingSheetTab.QUEUE,
                        onClick = { openSheetTab = NowPlayingSheetTab.QUEUE },
                        modifier = Modifier.weight(1f)
                    )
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
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.76f)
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

                when (openSheetTab!!) {
                    NowPlayingSheetTab.LYRICS -> {
                        LyricsPanelContent(
                            lyricsData = playerState.lyricsData,
                            loading = playerState.lyricsLoading,
                            progressStateFlow = progressStateFlow,
                            onSeekToLine = onSeek
                        )
                    }

                    NowPlayingSheetTab.CHAIN -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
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

@Composable
private fun NowPlayingSeekSection(
    progressStateFlow: StateFlow<PlaybackProgressState>,
    isPlayableReady: Boolean,
    streamLoading: Boolean,
    onSeek: (Double) -> Unit
) {
    val progress by progressStateFlow.collectAsState()
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionSec by remember { mutableDoubleStateOf(0.0) }

    val displaySec = if (isScrubbing) scrubPositionSec else progress.currentTimeSec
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
                    isScrubbing = false
                    onSeek(target)
                },
                valueRange = 0f..maxDurFloat,
                enabled = isPlayableReady && progress.durationSec > 0.0,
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
    progressStateFlow: StateFlow<PlaybackProgressState>,
    onSeekToLine: (Double) -> Unit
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else Color.Transparent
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
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
private fun SheetTriggerChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = modifier.height(44.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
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
