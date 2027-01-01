package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.data.model.*
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.FullScreenErrorState
import com.sdmusic.app.ui.components.RouteSkeletonLoader
import com.sdmusic.app.ui.components.RouteSkeletonSpec
import com.sdmusic.app.ui.components.SkeletonRouteKey
import com.sdmusic.app.ui.components.TrackOverflowMenuButton
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlbumDetailScreen(
    titleHint: String?,
    albumDetails: MusicAlbumDetails?,
    isLoading: Boolean,
    error: UiError?,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean,
    excludedVideoIds: Set<String> = emptySet(),
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit,
    onAddToPlaylist: (QueueTrack) -> Unit = {},
    scrollToActiveTrackToken: Int = 0,
    offlineSizesById: Map<String, Long> = emptyMap(),
    knownStreamSizesById: Map<String, Long> = emptyMap(),
    preferredBitrateKbps: Int = 160
) {
    val headerBlurState = rememberBackdropBlurState()
    val listState = rememberLazyListState()
    val headerScrollFraction = rememberHeaderScrollFraction(listState)
    val bgColor = MaterialTheme.colorScheme.background
    val density = LocalDensity.current
    val statusTopPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val measuredHeaderTopPad = with(density) { headerHeightPx.toDp() }
    val effectiveHeaderTopPad = maxOf(measuredHeaderTopPad, statusTopPad + 56.dp)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter
    ) {
        val responsive = remember(maxWidth, maxHeight) {
            calculateResponsiveSpec(maxWidth, maxHeight)
        }
        val useNavRail = LocalUseNavigationRail.current
        val hPad = responsive.horizontalMargin
        val heroArtSize = responsive.heroArtSize
        val bottomPad = if (useNavRail) {
            navBottomPad + if (activeVideoId != null) 92.dp else 24.dp
        } else {
            navBottomPad + if (activeVideoId != null) 96.dp else 24.dp
        }

        val stateKey = when {
            isLoading && albumDetails == null -> 0
            error != null && albumDetails == null -> 1
            albumDetails != null -> 2
            else -> 3
        }
        AnimatedContent(
            targetState = stateKey,
            transitionSpec = { SdMotion.contentCrossfade() },
            label = "album_detail_state",
            modifier = Modifier
                .fillMaxSize()
                .backdropBlurSource(headerBlurState, bgColor)
        ) { state ->
        when (state) {
            0 -> {
                RouteSkeletonLoader(
                    route = SkeletonRouteKey.ALBUM,
                    spec = RouteSkeletonSpec(
                        route = SkeletonRouteKey.ALBUM,
                        hPad = hPad,
                        headerTopPad = effectiveHeaderTopPad,
                        bottomPad = bottomPad,
                        maxContentWidth = responsive.detailMaxWidth,
                        heroSize = heroArtSize
                    )
                )
            }

            1 -> {
                if (error != null) {
                    FullScreenErrorState(
                        error = error,
                        onRetry = onRetry,
                        onBack = onBack
                    )
                }
            }

            2 -> {
                val details = albumDetails ?: return@AnimatedContent
                val albumRef = remember(albumDetails.browseId, albumDetails.title) {
                    MusicAlbumRef(albumDetails.title, albumDetails.browseId)
                }
                val visibleTracks = remember(albumDetails.tracks, excludedVideoIds) {
                    if (excludedVideoIds.isEmpty()) albumDetails.tracks
                    else albumDetails.tracks.filter { it.videoId !in excludedVideoIds }
                }
                val queueTracks = remember(visibleTracks, albumDetails.thumbnail, albumRef, albumDetails.artists) {
                    visibleTracks.map { track ->
                        track.toQueueTrack(
                            fallbackThumbnail = albumDetails.thumbnail,
                            albumRef = albumRef,
                            fallbackArtists = albumDetails.artists
                        )
                    }
                }
                var lastHandledScrollToken by remember { mutableIntStateOf(0) }
                LaunchedEffect(scrollToActiveTrackToken, albumDetails.browseId, visibleTracks.size, activeVideoId) {
                    if (scrollToActiveTrackToken > 0 &&
                        scrollToActiveTrackToken != lastHandledScrollToken &&
                        activeVideoId != null
                    ) {
                        val targetIdx = visibleTracks.indexOfFirst { it.videoId == activeVideoId }
                        if (targetIdx >= 0) {
                            lastHandledScrollToken = scrollToActiveTrackToken
                            val rowOffset = if (responsive.trackColumns >= 2) targetIdx / 2 else targetIdx
                            listState.scrollToItem(index = 1 + rowOffset)
                        }
                    }
                }

                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .widthIn(max = responsive.detailMaxWidth)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = hPad,
                            end = hPad,
                            top = effectiveHeaderTopPad + 8.dp,
                            bottom = bottomPad
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    // Album Hero Header
                    item(key = "album_header", contentType = "album_header") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                            tonalElevation = 2.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(responsive.cardPadding),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ArtworkImage(
                                        url = albumDetails.thumbnail,
                                        contentDescription = albumDetails.title,
                                        modifier = Modifier.size(heroArtSize),
                                        shape = ArtworkShape.LARGE,
                                        fallbackIconSize = 36.dp,
                                        decodeSizePx = 320
                                    )

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "ALBUM",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            letterSpacing = 1.sp
                                        )
                                        Text(
                                            text = albumDetails.title,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        val primaryArtist = albumDetails.artists.firstOrNull()
                                        if (primaryArtist != null) {
                                            Text(
                                                text = albumDetails.artists.displayNames(),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (!primaryArtist.browseId.isNullOrBlank()) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.clickable(enabled = !primaryArtist.browseId.isNullOrBlank()) {
                                                    primaryArtist.browseId?.let { onOpenArtist(it, primaryArtist.name) }
                                                }
                                            )
                                        }

                                        val displayTrackCount = if (visibleTracks.size != albumDetails.tracks.size) {
                                            "${visibleTracks.size} tracks"
                                        } else {
                                            albumDetails.trackCount?.takeIf(String::isNotBlank)
                                                ?: "${visibleTracks.size} tracks"
                                        }
                                        val metaLine = listOfNotNull(
                                            albumDetails.year?.takeIf(String::isNotBlank),
                                            displayTrackCount,
                                            albumDetails.duration?.takeIf(String::isNotBlank)
                                        ).joinToString(" • ")

                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (!albumDetails.description.isNullOrBlank()) {
                                    Text(
                                        text = albumDetails.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onPlayTracks(queueTracks, 0) },
                                        enabled = queueTracks.isNotEmpty(),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .widthIn(min = 120.dp)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play Album", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            val shuffled = queueTracks.shuffled()
                                            onPlayTracks(shuffled, 0)
                                        },
                                        enabled = queueTracks.size > 1,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Shuffle", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    // Tracklist
                    if (visibleTracks.isEmpty()) {
                        item(key = "album_empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 40.dp)
                                    .testTag("album_empty_state"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = "No playable tracks in this album",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = "These tracks may be unavailable in your region or filtered out.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else if (responsive.trackColumns >= 2) {
                        val rows = visibleTracks.mapIndexed { idx, tr -> idx to tr }.chunked(2)
                        itemsIndexed(
                            items = rows,
                            key = { rIdx, pair -> "alb_row_${rIdx}_${pair.first().second.videoId}" },
                            contentType = { _, _ -> "album_track_row" }
                        ) { _, pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                pair.forEach { (index, track) ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        AlbumTrackRow(
                                            index = index,
                                            track = track,
                                            albumDetails = albumDetails,
                                            albumRef = albumRef,
                                            queueTracks = queueTracks,
                                            activeVideoId = activeVideoId,
                                            isPlaying = isPlaying,
                                            onPlayTracks = onPlayTracks,
                                            onPlayNext = onPlayNext,
                                            onAddToQueue = onAddToQueue,
                                            onAddToPlaylist = onAddToPlaylist,
                                            onOpenArtist = onOpenArtist,
                                            offlineSizesById = offlineSizesById,
                                            knownStreamSizesById = knownStreamSizesById,
                                            preferredBitrateKbps = preferredBitrateKbps
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = visibleTracks,
                            key = { idx, tr -> "alb_${tr.videoId}_$idx" },
                            contentType = { _, _ -> "album_track" }
                        ) { index, track ->
                            AlbumTrackRow(
                                index = index,
                                track = track,
                                albumDetails = albumDetails,
                                albumRef = albumRef,
                                queueTracks = queueTracks,
                                activeVideoId = activeVideoId,
                                isPlaying = isPlaying,
                                onPlayTracks = onPlayTracks,
                                onPlayNext = onPlayNext,
                                onAddToQueue = onAddToQueue,
                                onAddToPlaylist = onAddToPlaylist,
                                onOpenArtist = onOpenArtist,
                                offlineSizesById = offlineSizesById,
                                knownStreamSizesById = knownStreamSizesById,
                                preferredBitrateKbps = preferredBitrateKbps
                            )
                        }
                    }
                }
                }
            }
            else -> Unit
        }
        }

        LiquidGlassTopHeaderBar(
            backdropBlurState = headerBlurState,
            fallbackBackgroundColor = bgColor,
            blurRadius = 18.dp,
            scrollFraction = headerScrollFraction,
            onHeightChanged = { headerHeightPx = it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = responsive.detailMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("album_detail_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = albumDetails?.title ?: titleHint ?: "Album",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AlbumTrackRow(
    index: Int,
    track: MusicAlbumTrack,
    albumDetails: MusicAlbumDetails,
    albumRef: MusicAlbumRef,
    queueTracks: List<QueueTrack>,
    activeVideoId: String?,
    isPlaying: Boolean,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onAddToPlaylist: (QueueTrack) -> Unit = {},
    onOpenArtist: (String, String?) -> Unit,
    offlineSizesById: Map<String, Long> = emptyMap(),
    knownStreamSizesById: Map<String, Long> = emptyMap(),
    preferredBitrateKbps: Int = 160
) {
    val isCurrent = activeVideoId == track.videoId
    val resolvedArtists = remember(track.artists, albumDetails.artists) {
        track.artists.ifEmpty { albumDetails.artists }
    }
    val asSearchItem = remember(track, albumDetails.thumbnail, albumRef, resolvedArtists) {
        MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = track.videoId,
            title = track.title,
            subtitle = resolvedArtists.displayNames(),
            artists = resolvedArtists,
            album = albumRef,
            duration = track.duration,
            durationSeconds = track.durationSeconds,
            thumbnail = track.thumbnail.ifBlank { albumDetails.thumbnail },
            isExplicit = track.isExplicit
        )
    }

    Surface(
        onClick = { onPlayTracks(queueTracks, index) },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
        modifier = Modifier
            .activeTrackHighlight(isCurrent, RoundedCornerShape(16.dp))
            .then(if (isCurrent) Modifier.testTag("active_track_row_${track.videoId}") else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.width(28.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isCurrent) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = "Playing",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = "${track.trackNumber ?: (index + 1)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (track.isExplicit) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = "E",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = asSearchItem.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val sizeLabel = remember(
                track.videoId,
                track.durationSeconds,
                offlineSizesById,
                knownStreamSizesById,
                preferredBitrateKbps
            ) {
                resolveDisplayAudioSizeText(
                    videoId = track.videoId,
                    durationSeconds = track.durationSeconds,
                    offlineSizesById = offlineSizesById,
                    knownStreamSizesById = knownStreamSizesById,
                    preferredBitrateKbps = preferredBitrateKbps
                )
            }
            val metaTrailing = remember(track.duration, sizeLabel) {
                listOfNotNull(
                    track.duration?.takeIf { it.isNotBlank() },
                    sizeLabel.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            }
            if (metaTrailing.isNotBlank()) {
                Text(
                    text = metaTrailing,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }

            TrackOverflowMenuButton(
                item = asSearchItem,
                onPlayNow = { onPlayTracks(queueTracks, index) },
                onPlayNext = { onPlayNext(asSearchItem) },
                onAddToQueue = { onAddToQueue(asSearchItem) },
                onAddToPlaylist = {
                    asSearchItem.toQueueTrack()?.let(onAddToPlaylist)
                },
                onOpenArtist = onOpenArtist,
                iconTint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
