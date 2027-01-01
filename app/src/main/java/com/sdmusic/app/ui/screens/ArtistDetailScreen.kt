package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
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
import com.sdmusic.app.ui.components.activePlaylistHighlight
import com.sdmusic.app.ui.components.activeTrackHighlight
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.backdropBlurSource
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.theme.rememberHeaderScrollFraction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailScreen(
    nameHint: String?,
    artistDetails: MusicArtistDetails?,
    isLoading: Boolean,
    error: UiError?,
    activeVideoId: String?,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    excludedVideoIds: Set<String> = emptySet(),
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onItemClick: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onPlayTopSongs: (List<QueueTrack>) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onOpenAlbum: (String, String?) -> Unit,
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
        val heroAvatarSize = responsive.artistCircleSize
        val releaseCardWidth = responsive.shelfCardSize
        val bottomPad = if (useNavRail) {
            navBottomPad + if (activeVideoId != null) 92.dp else 24.dp
        } else {
            navBottomPad + if (activeVideoId != null) 96.dp else 24.dp
        }

        val stateKey = when {
            isLoading && artistDetails == null -> 0
            error != null && artistDetails == null -> 1
            artistDetails != null -> 2
            else -> 3
        }
        AnimatedContent(
            targetState = stateKey,
            transitionSpec = { SdMotion.contentCrossfade() },
            label = "artist_detail_state",
            modifier = Modifier
                .fillMaxSize()
                .backdropBlurSource(headerBlurState, bgColor)
        ) { state ->
        when (state) {
            0 -> {
                RouteSkeletonLoader(
                    route = SkeletonRouteKey.ARTIST,
                    spec = RouteSkeletonSpec(
                        route = SkeletonRouteKey.ARTIST,
                        hPad = hPad,
                        headerTopPad = effectiveHeaderTopPad,
                        bottomPad = bottomPad,
                        maxContentWidth = responsive.detailMaxWidth,
                        heroSize = heroAvatarSize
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
                if (artistDetails == null) return@AnimatedContent
                val visibleTopSongs = remember(artistDetails.topSongs, excludedVideoIds) {
                    if (excludedVideoIds.isEmpty()) artistDetails.topSongs
                    else artistDetails.topSongs.filter { it.videoId == null || it.videoId !in excludedVideoIds }
                }
                val topQueueTracks = remember(visibleTopSongs) {
                    visibleTopSongs.mapNotNull { it.toQueueTrack() }
                }
                var lastHandledScrollToken by remember { mutableIntStateOf(0) }
                LaunchedEffect(scrollToActiveTrackToken, artistDetails.browseId, visibleTopSongs.size, activeVideoId) {
                    if (scrollToActiveTrackToken > 0 &&
                        scrollToActiveTrackToken != lastHandledScrollToken &&
                        activeVideoId != null
                    ) {
                        val targetIdx = visibleTopSongs.indexOfFirst { it.videoId == activeVideoId }
                        if (targetIdx >= 0) {
                            lastHandledScrollToken = scrollToActiveTrackToken
                            val rowOffset = if (responsive.trackColumns >= 2) targetIdx / 2 else targetIdx
                            listState.scrollToItem(index = 2 + rowOffset)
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
                        verticalArrangement = Arrangement.spacedBy(responsive.sectionSpacing)
                    ) {
                    // Artist Header Card
                    item(key = "artist_header", contentType = "artist_header") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                            ),
                            tonalElevation = 2.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(responsive.cardPadding),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    ArtworkImage(
                                        url = artistDetails.thumbnail,
                                        contentDescription = artistDetails.name,
                                        modifier = Modifier.size(heroAvatarSize),
                                        shape = ArtworkShape.CIRCLE,
                                        fallbackIconSize = 36.dp,
                                        decodeSizePx = 256
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "ARTIST",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            letterSpacing = 1.sp
                                        )
                                        Text(
                                            text = artistDetails.name,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!artistDetails.subscribers.isNullOrBlank()) {
                                            Text(
                                                text = artistDetails.subscribers,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (!artistDetails.description.isNullOrBlank()) {
                                    Text(
                                        text = artistDetails.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (topQueueTracks.isNotEmpty()) {
                                    Button(
                                        onClick = { onPlayTopSongs(topQueueTracks) },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play Top Songs", fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    // Top Songs
                    if (visibleTopSongs.isNotEmpty()) {
                        item(key = "artist_top_songs_title", contentType = "section_header") {
                            Text(
                                text = "Top Songs",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (responsive.trackColumns >= 2) {
                            val rows = visibleTopSongs.chunked(2)
                            itemsIndexed(
                                items = rows,
                                key = { rIdx, pair -> "top_row_${rIdx}_${pair.first().videoId ?: pair.first().title}" },
                                contentType = { _, _ -> "artist_song_row_grid" }
                            ) { _, pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    pair.forEach { song ->
                                        Box(modifier = Modifier.weight(1f)) {
                                            ArtistTopSongRow(
                                                song = song,
                                                visibleTopSongs = visibleTopSongs,
                                                artistName = artistDetails.name,
                                                activeVideoId = activeVideoId,
                                                isPlaying = isPlaying,
                                                onItemClick = onItemClick,
                                                onPlayNext = onPlayNext,
                                                onAddToQueue = onAddToQueue,
                                                onAddToPlaylist = onAddToPlaylist,
                                                onOpenAlbum = onOpenAlbum,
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
                                items = visibleTopSongs,
                                key = { idx, item -> "top_${item.videoId ?: item.title}_$idx" },
                                contentType = { _, _ -> "artist_song_row" }
                            ) { _, song ->
                                ArtistTopSongRow(
                                    song = song,
                                    visibleTopSongs = visibleTopSongs,
                                    artistName = artistDetails.name,
                                    activeVideoId = activeVideoId,
                                    isPlaying = isPlaying,
                                    onItemClick = onItemClick,
                                    onPlayNext = onPlayNext,
                                    onAddToQueue = onAddToQueue,
                                    onAddToPlaylist = onAddToPlaylist,
                                    onOpenAlbum = onOpenAlbum,
                                    offlineSizesById = offlineSizesById,
                                    knownStreamSizesById = knownStreamSizesById,
                                    preferredBitrateKbps = preferredBitrateKbps
                                )
                            }
                        }
                    }

                    // Albums Strip
                    if (artistDetails.albums.isNotEmpty()) {
                        item(key = "artist_albums", contentType = "release_strip") {
                            ArtistReleaseStrip(
                                title = "Albums",
                                items = artistDetails.albums,
                                cardWidth = releaseCardWidth,
                                activeParentId = activeParentId,
                                isPlaying = isPlaying,
                                onOpenAlbum = onOpenAlbum
                            )
                        }
                    }

                    // Singles & EPs Strip
                    if (artistDetails.singles.isNotEmpty()) {
                        item(key = "artist_singles", contentType = "release_strip") {
                            ArtistReleaseStrip(
                                title = "Singles & EPs",
                                items = artistDetails.singles,
                                cardWidth = releaseCardWidth,
                                activeParentId = activeParentId,
                                isPlaying = isPlaying,
                                onOpenAlbum = onOpenAlbum
                            )
                        }
                    }

                    // Similar Artists Strip
                    if (artistDetails.relatedArtists.isNotEmpty()) {
                        item(key = "artist_related", contentType = "related_artists") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Fans Also Like",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(
                                        items = artistDetails.relatedArtists,
                                        key = { idx, it -> "rel_${it.browseId ?: it.title}_$idx" },
                                        contentType = { _, _ -> "related_artist" }
                                    ) { _, rel ->
                                        Column(
                                            modifier = Modifier
                                                .width(responsive.artistColumnWidth)
                                                .clickable(enabled = !rel.browseId.isNullOrBlank()) {
                                                    rel.browseId?.let { onOpenArtist(it, rel.title) }
                                                },
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            ArtworkImage(
                                                url = rel.thumbnail,
                                                contentDescription = rel.title,
                                                modifier = Modifier.size(responsive.artistCircleSize),
                                                shape = ArtworkShape.CIRCLE,
                                                fallbackIconSize = 28.dp,
                                                decodeSizePx = 224
                                            )
                                            Text(
                                                text = rel.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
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
                        .testTag("artist_detail_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = artistDetails?.name ?: nameHint ?: "Artist",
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
private fun ArtistReleaseStrip(
    title: String,
    items: List<MusicSearchItem>,
    cardWidth: androidx.compose.ui.unit.Dp,
    activeParentId: String? = null,
    isPlaying: Boolean = false,
    onOpenAlbum: (String, String?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(
                items = items,
                key = { idx, it -> "relcard_${it.browseId ?: it.title}_$idx" },
                contentType = { _, _ -> "release_card" }
            ) { _, release ->
                val releaseKey = release.browseId?.takeIf(String::isNotBlank)?.let(ActiveSourceKeys::album)
                val isReleaseActive = activeParentId != null && releaseKey == activeParentId
                Surface(
                    onClick = { release.browseId?.let { onOpenAlbum(it, release.title) } },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .width(cardWidth)
                        .activePlaylistHighlight(isReleaseActive, RoundedCornerShape(16.dp))
                        .then(
                            if (isReleaseActive && releaseKey != null) {
                                Modifier.testTag("active_parent_card_$releaseKey")
                            } else Modifier
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ArtworkImage(
                            url = release.thumbnail,
                            contentDescription = release.title,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f),
                            shape = ArtworkShape.ROUNDED,
                            decodeSizePx = 300
                        )
                        Text(
                            text = release.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isReleaseActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = release.year?.takeIf(String::isNotBlank) ?: release.subtitle.ifBlank { "Release" },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isReleaseActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistTopSongRow(
    song: MusicSearchItem,
    visibleTopSongs: List<MusicSearchItem>,
    artistName: String,
    activeVideoId: String?,
    isPlaying: Boolean = false,
    onItemClick: (MusicSearchItem, List<MusicSearchItem>) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onAddToPlaylist: (QueueTrack) -> Unit = {},
    onOpenAlbum: (String, String?) -> Unit,
    offlineSizesById: Map<String, Long> = emptyMap(),
    knownStreamSizesById: Map<String, Long> = emptyMap(),
    preferredBitrateKbps: Int = 160
) {
    val isCurrent = song.videoId != null && song.videoId == activeVideoId
    Surface(
        onClick = { onItemClick(song, visibleTopSongs) },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
        modifier = Modifier
            .activeTrackHighlight(isCurrent, RoundedCornerShape(16.dp))
            .then(
                if (isCurrent && song.videoId != null) {
                    Modifier.testTag("active_track_row_${song.videoId}")
                } else Modifier
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ArtworkImage(
                url = song.thumbnail,
                contentDescription = song.title,
                modifier = Modifier.size(48.dp),
                shape = ArtworkShape.ROUNDED,
                decodeSizePx = 160
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val songSubtitle = remember(song.album?.name, song.artists, song.subtitle, artistName) {
                    song.album?.name
                        ?: song.artists.displayNames(song.subtitle.ifBlank { artistName })
                }
                Text(
                    text = songSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val sizeLabel = remember(
                song.videoId,
                song.durationSeconds,
                offlineSizesById,
                knownStreamSizesById,
                preferredBitrateKbps
            ) {
                resolveDisplayAudioSizeText(
                    videoId = song.videoId,
                    durationSeconds = song.durationSeconds,
                    offlineSizesById = offlineSizesById,
                    knownStreamSizesById = knownStreamSizesById,
                    preferredBitrateKbps = preferredBitrateKbps
                )
            }
            val metaTrailing = remember(song.duration, sizeLabel) {
                listOfNotNull(
                    song.duration?.takeIf { it.isNotBlank() },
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
                item = song,
                onPlayNow = { onItemClick(song, visibleTopSongs) },
                onPlayNext = { onPlayNext(song) },
                onAddToQueue = { onAddToQueue(song) },
                onAddToPlaylist = {
                    song.toQueueTrack()?.let(onAddToPlaylist)
                },
                onOpenAlbum = onOpenAlbum,
                iconTint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
