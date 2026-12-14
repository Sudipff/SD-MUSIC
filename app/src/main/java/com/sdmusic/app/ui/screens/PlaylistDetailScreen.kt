package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.data.model.*
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.ui.components.ArtworkImage
import com.sdmusic.app.ui.components.ArtworkShape
import com.sdmusic.app.ui.components.FullScreenErrorState
import com.sdmusic.app.ui.components.TrackOverflowMenuButton
import com.sdmusic.app.ui.motion.SdMotion
import com.sdmusic.app.ui.motion.springTouchScale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaylistDetailScreen(
    titleHint: String?,
    playlistDetails: MusicPlaylistDetails?,
    isLoading: Boolean,
    isPullRefreshing: Boolean,
    error: UiError?,
    playerState: MusicPlayerUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRefreshPrepend: () -> Unit,
    onPlayTracks: (List<QueueTrack>, Int) -> Unit,
    onPlayNext: (MusicSearchItem) -> Unit,
    onAddToQueue: (MusicSearchItem) -> Unit,
    onOpenArtist: (String, String?) -> Unit
) {
    val activeVideoId = playerState.activeTrack?.videoId

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = playlistDetails?.title ?: titleHint ?: "Playlist",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Bold
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                if (playlistDetails != null) {
                    IconButton(
                        onClick = onRefreshPrepend,
                        enabled = !isPullRefreshing,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Fetch fresh tracks")
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            )
        )

        val navBottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter
        ) {
            val isCompact = maxWidth < 360.dp
            val hPad = if (isCompact) 12.dp else 16.dp
            val heroArtSize = if (isCompact) 88.dp else 112.dp
            val bottomPad = navBottomPad + if (playerState.activeTrack != null) 112.dp else 28.dp

        val stateKey = when {
            isLoading && playlistDetails == null -> 0
            error != null && playlistDetails == null -> 1
            playlistDetails != null -> 2
            else -> 3
        }
        AnimatedContent(
            targetState = stateKey,
            transitionSpec = { SdMotion.contentCrossfade() },
            label = "playlist_detail_state"
        ) { state ->
        when (state) {
            0 -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Loading playlist...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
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
                if (playlistDetails == null) return@AnimatedContent
                val queueTracks = remember(playlistDetails) {
                    playlistDetails.tracks.map { track ->
                        track.toQueueTrack(fallbackThumbnail = playlistDetails.thumbnail)
                    }
                }

                PullToRefreshBox(
                    isRefreshing = isPullRefreshing,
                    onRefresh = onRefreshPrepend,
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxSize()
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = hPad,
                            end = hPad,
                            top = 12.dp,
                            bottom = bottomPad
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "playlist_header", contentType = "playlist_header") {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                tonalElevation = 2.dp
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(if (isCompact) 14.dp else 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ArtworkImage(
                                            url = playlistDetails.thumbnail,
                                            contentDescription = playlistDetails.title,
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
                                                text = "PLAYLIST",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                letterSpacing = 1.sp
                                            )
                                            Text(
                                                text = playlistDetails.title,
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (!playlistDetails.author.isNullOrBlank()) {
                                                Text(
                                                    text = playlistDetails.author,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            val meta = listOfNotNull(
                                                playlistDetails.trackCount?.takeIf(String::isNotBlank)
                                                    ?: "${playlistDetails.tracks.size} tracks",
                                                playlistDetails.duration?.takeIf(String::isNotBlank)
                                            ).joinToString(" • ")
                                            if (meta.isNotBlank()) {
                                                Text(
                                                    text = meta,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    if (!playlistDetails.description.isNullOrBlank()) {
                                        Text(
                                            text = playlistDetails.description,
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
                                                .widthIn(min = 140.dp)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Play Playlist", fontWeight = FontWeight.Bold, maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = { onPlayTracks(queueTracks.shuffled(), 0) },
                                            enabled = queueTracks.size > 1,
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Shuffle", fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        itemsIndexed(
                            items = playlistDetails.tracks,
                            key = { idx, tr -> "pl_${tr.videoId}_$idx" },
                            contentType = { _, _ -> "playlist_track" }
                        ) { index, track ->
                            val isCurrent = activeVideoId == track.videoId
                            val asSearchItem = remember(track, playlistDetails.thumbnail) {
                                MusicSearchItem(
                                    type = MusicItemType.SONG,
                                    videoId = track.videoId,
                                    title = track.title,
                                    subtitle = track.artists.displayNames(),
                                    artists = track.artists,
                                    duration = track.duration,
                                    durationSeconds = track.durationSeconds,
                                    thumbnail = track.thumbnail.ifBlank { playlistDetails.thumbnail },
                                    isExplicit = track.isExplicit
                                )
                            }

                            val rowBg by animateColorAsState(
                                targetValue = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                animationSpec = tween(220),
                                label = "playlist_row_bg"
                            )
                            Surface(
                                onClick = { onPlayTracks(queueTracks, index) },
                                shape = RoundedCornerShape(16.dp),
                                color = rowBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                                ),
                                modifier = Modifier
                                    .animateItem(placementSpec = SdMotion.intOffsetSpring())
                                    .springTouchScale(pressedScale = 0.985f)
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
                                        url = track.thumbnail.ifBlank { playlistDetails.thumbnail },
                                        contentDescription = track.title,
                                        modifier = Modifier.size(48.dp),
                                        shape = ArtworkShape.ROUNDED,
                                        decodeSizePx = 160
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = track.artists.displayNames(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (!track.duration.isNullOrBlank()) {
                                        Text(
                                            text = track.duration,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TrackOverflowMenuButton(
                                        item = asSearchItem,
                                        onPlayNow = { onPlayTracks(queueTracks, index) },
                                        onPlayNext = { onPlayNext(asSearchItem) },
                                        onAddToQueue = { onAddToQueue(asSearchItem) },
                                        onOpenArtist = onOpenArtist
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
        }
        }
    }
}
