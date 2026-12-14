package com.sdmusic.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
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
fun AlbumDetailScreen(
    titleHint: String?,
    albumDetails: MusicAlbumDetails?,
    isLoading: Boolean,
    error: UiError?,
    playerState: MusicPlayerUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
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
                    text = albumDetails?.title ?: titleHint ?: "Album",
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
            val heroArtSize = if (isCompact) 88.dp else 116.dp
            val bottomPad = navBottomPad + if (playerState.activeTrack != null) 112.dp else 28.dp

        val stateKey = when {
            isLoading && albumDetails == null -> 0
            error != null && albumDetails == null -> 1
            albumDetails != null -> 2
            else -> 3
        }
        AnimatedContent(
            targetState = stateKey,
            transitionSpec = { SdMotion.contentCrossfade() },
            label = "album_detail_state"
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
                            text = "Loading album tracks...",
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
                val details = albumDetails ?: return@AnimatedContent
                val albumRef = remember(albumDetails.browseId, albumDetails.title) {
                    MusicAlbumRef(albumDetails.title, albumDetails.browseId)
                }
                val queueTracks = remember(albumDetails) {
                    albumDetails.tracks.map { track ->
                        track.toQueueTrack(
                            fallbackThumbnail = albumDetails.thumbnail,
                            albumRef = albumRef,
                            fallbackArtists = albumDetails.artists
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = hPad,
                        end = hPad,
                        top = 12.dp,
                        bottom = bottomPad
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Album Hero Header
                    item(key = "album_header", contentType = "album_header") {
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

                                        val metaLine = listOfNotNull(
                                            albumDetails.year?.takeIf(String::isNotBlank),
                                            albumDetails.trackCount?.takeIf(String::isNotBlank)
                                                ?: "${albumDetails.tracks.size} tracks",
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
                                            .widthIn(min = 140.dp)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play Album", fontWeight = FontWeight.Bold, maxLines = 1)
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
                                        Text("Shuffle", fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    // Tracklist
                    itemsIndexed(
                        items = albumDetails.tracks,
                        key = { idx, tr -> "alb_${tr.videoId}_$idx" },
                        contentType = { _, _ -> "album_track" }
                    ) { index, track ->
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

                        val rowColor by animateColorAsState(
                            targetValue = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            animationSpec = tween(220),
                            label = "album_row_bg"
                        )
                        val rowBorder by animateColorAsState(
                            targetValue = if (isCurrent) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                            },
                            animationSpec = tween(220),
                            label = "album_row_border"
                        )
                        Surface(
                            onClick = { onPlayTracks(queueTracks, index) },
                            shape = RoundedCornerShape(16.dp),
                            color = rowColor,
                            border = BorderStroke(1.dp, rowBorder),
                            modifier = Modifier
                                .animateItem(placementSpec = SdMotion.intOffsetSpring())
                                .springTouchScale(pressedScale = 0.985f)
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
                                            imageVector = if (playerState.isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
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
                                        text = resolvedArtists.displayNames(),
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
            else -> Unit
        }
        }
        }
    }
}
