package com.sdmusic.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
import com.sdmusic.app.data.model.DownloadedPlaylist
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.PlaylistDownloadState
import com.sdmusic.app.data.model.PlaylistDownloadStatus
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.glassFrostedAlpha
import com.sdmusic.app.ui.theme.glassSpecularStrength
import com.sdmusic.app.ui.theme.isSdDarkTheme
import java.util.Locale
import kotlin.math.roundToInt

internal val SdAccentCyan = Color(0xFF0EA5E9)
internal val SdAccentGreen = Color(0xFF22C55E)
internal val SdAccentAmber = Color(0xFFF59E0B)
internal val SdAccentCoral = Color(0xFFFB7185)

/**
 * Compact visual download status badge for individual track rows.
 */
@Composable
fun TrackDownloadBadge(
    isDownloaded: Boolean,
    task: DownloadTask?,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    when {
        task?.status == DownloadStatus.DOWNLOADING -> {
            val animProgress by animateFloatAsState(
                targetValue = task.progress.coerceIn(0f, 1f),
                animationSpec = tween(220),
                label = "track_dl_ring"
            )
            Box(
                modifier = modifier
                    .size(size)
                    .testTag("track_dl_badge_downloading_${task.videoId}"),
                contentAlignment = Alignment.Center
            ) {
                if (animProgress > 0.01f) {
                    CircularProgressIndicator(
                        progress = { animProgress },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 2.dp,
                        color = SdAccentCyan,
                        trackColor = SdAccentCyan.copy(alpha = 0.24f)
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 2.dp,
                        color = SdAccentCyan
                    )
                }
            }
        }
        task?.status == DownloadStatus.QUEUED -> {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = "Queued for download",
                tint = SdAccentCyan.copy(alpha = 0.85f),
                modifier = modifier
                    .size(size)
                    .testTag("track_dl_badge_queued_${task.videoId}")
            )
        }
        task?.status == DownloadStatus.PAUSED -> {
            Icon(
                imageVector = Icons.Rounded.PauseCircleFilled,
                contentDescription = "Download paused",
                tint = SdAccentAmber,
                modifier = modifier
                    .size(size)
                    .testTag("track_dl_badge_paused_${task.videoId}")
            )
        }
        task?.status == DownloadStatus.FAILED -> {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = "Download failed",
                tint = SdAccentCoral,
                modifier = modifier
                    .size(size)
                    .testTag("track_dl_badge_failed_${task.videoId}")
            )
        }
        isDownloaded -> {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Downloaded for offline playback",
                tint = SdAccentGreen,
                modifier = modifier
                    .size(size)
                    .testTag("track_dl_badge_done")
            )
        }
    }
}

/**
 * Compact visual download status indicator for playlist cards and rows.
 */
@Composable
fun PlaylistDownloadBadge(
    status: PlaylistDownloadStatus,
    modifier: Modifier = Modifier
) {
    if (status.state == PlaylistDownloadState.NONE) return

    val accent: Color
    val label: String
    when (status.state) {
        PlaylistDownloadState.COMPLETED -> {
            accent = SdAccentGreen
            label = "Offline"
        }
        PlaylistDownloadState.DOWNLOADING -> {
            accent = SdAccentCyan
            label = "${(status.progress * 100).roundToInt()}%"
        }
        PlaylistDownloadState.QUEUED -> {
            accent = SdAccentCyan
            label = "Queued"
        }
        PlaylistDownloadState.PAUSED -> {
            accent = SdAccentAmber
            label = "Paused"
        }
        PlaylistDownloadState.PARTIAL -> {
            accent = SdAccentGreen
            label = "${status.downloadedCount}/${status.totalCount}"
        }
        PlaylistDownloadState.NONE -> return
    }

    Surface(
        modifier = modifier.testTag("playlist_dl_badge_${status.state.name.lowercase()}"),
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = 0.16f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when (status.state) {
                PlaylistDownloadState.COMPLETED -> {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = "Playlist downloaded",
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
                PlaylistDownloadState.DOWNLOADING -> {
                    CircularProgressIndicator(
                        progress = { status.progress.coerceIn(0.05f, 1f) },
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = accent,
                        trackColor = accent.copy(alpha = 0.24f)
                    )
                }
                PlaylistDownloadState.QUEUED -> {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = "Playlist download queued",
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
                PlaylistDownloadState.PAUSED -> {
                    Icon(
                        imageVector = Icons.Rounded.PauseCircleFilled,
                        contentDescription = "Playlist download paused",
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
                PlaylistDownloadState.PARTIAL -> {
                    Icon(
                        imageVector = Icons.Rounded.DownloadForOffline,
                        contentDescription = "Partially downloaded playlist",
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
                PlaylistDownloadState.NONE -> Unit
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1
            )
        }
    }
}

/**
 * Dedicated Download Queue section displayed at the top of the Downloads tab when
 * any track or playlist download is queued, active, paused, or failed.
 */
@Composable
fun DownloadQueueSection(
    downloadTasks: Map<String, DownloadTask>,
    hPad: Dp,
    onPauseTrack: (String) -> Unit,
    onResumeTrack: (String) -> Unit,
    onCancelTrack: (String) -> Unit,
    onPausePlaylist: (String) -> Unit,
    onResumePlaylist: (String) -> Unit,
    onRequestCancelPlaylist: (playlistId: String, title: String) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onRequestCancelAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTasks = remember(downloadTasks) {
        downloadTasks.values
            .filter { it.status.isActiveOrPending }
            .sortedBy { it.enqueuedAtMs }
    }
    if (activeTasks.isEmpty()) return

    val groupedByPlaylist = remember(activeTasks) {
        activeTasks
            .filter { !it.playlistId.isNullOrBlank() }
            .groupBy { it.playlistId.orEmpty() }
    }
    val standaloneTasks = remember(activeTasks) {
        activeTasks.filter { it.playlistId.isNullOrBlank() }
    }
    val hasRunningOrQueued = remember(activeTasks) {
        activeTasks.any { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
    }
    val hasPausedOrFailed = remember(activeTasks) {
        activeTasks.any { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
    }

    var expandedPlaylists by remember { mutableStateOf(setOf<String>()) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = hPad)
            .testTag("download_queue_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Downloading,
                    contentDescription = null,
                    tint = SdAccentCyan,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Download Queue (${activeTasks.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasRunningOrQueued) {
                    IconButton(
                        onClick = onPauseAll,
                        modifier = Modifier.testTag("queue_pause_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PauseCircleOutline,
                            contentDescription = "Pause all downloads",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else if (hasPausedOrFailed) {
                    IconButton(
                        onClick = onResumeAll,
                        modifier = Modifier.testTag("queue_resume_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayCircleOutline,
                            contentDescription = "Resume all downloads",
                            tint = SdAccentCyan
                        )
                    }
                }
                IconButton(
                    onClick = onRequestCancelAll,
                    modifier = Modifier.testTag("queue_cancel_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cancel,
                        contentDescription = "Cancel all downloads",
                        tint = SdAccentCoral
                    )
                }
            }
        }

        // Grouped playlist downloads
        groupedByPlaylist.forEach { (playlistId, tasks) ->
            val playlistTitle = tasks.firstNotNullOfOrNull { it.playlistTitle?.takeIf(String::isNotBlank) }
                ?: "Playlist"
            val isExpanded = playlistId in expandedPlaylists
            val avgProgress = tasks.map {
                when (it.status) {
                    DownloadStatus.COMPLETED -> 1f
                    else -> it.progress.coerceIn(0f, 1f)
                }
            }.average().toFloat().coerceIn(0f, 1f)
            val plHasActive = tasks.any {
                it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
            }
            val plHasPaused = tasks.any {
                it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED
            }
            val downloadingCount = tasks.count { it.status == DownloadStatus.DOWNLOADING }
            val pausedCount = tasks.count { it.status == DownloadStatus.PAUSED }
            val failedCount = tasks.count { it.status == DownloadStatus.FAILED }
            val statusSummary = buildString {
                append("${tasks.size} remaining")
                when {
                    downloadingCount > 0 -> append(" · Downloading ${(avgProgress * 100).roundToInt()}%")
                    pausedCount == tasks.size -> append(" · Paused")
                    failedCount > 0 && pausedCount == 0 -> append(" · $failedCount failed")
                    else -> append(" · Queued")
                }
            }

            val cardDark = isSdDarkTheme()
            GlossyGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("queue_playlist_card_$playlistId"),
                shape = RoundedCornerShape(18.dp),
                frostedAlpha = glassFrostedAlpha(cardDark),
                specularStrength = glassSpecularStrength(cardDark)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                expandedPlaylists = if (isExpanded) {
                                    expandedPlaylists - playlistId
                                } else {
                                    expandedPlaylists + playlistId
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SdAccentCyan.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = SdAccentCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = playlistTitle,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = statusSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (failedCount > 0 && downloadingCount == 0) {
                                    SdAccentCoral
                                } else if (pausedCount == tasks.size) {
                                    SdAccentAmber
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (plHasActive) {
                            IconButton(
                                onClick = { onPausePlaylist(playlistId) },
                                modifier = Modifier.testTag("queue_pause_playlist_$playlistId")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = "Pause playlist download",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        } else if (plHasPaused) {
                            IconButton(
                                onClick = { onResumePlaylist(playlistId) },
                                modifier = Modifier.testTag("queue_resume_playlist_$playlistId")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "Resume playlist download",
                                    tint = SdAccentCyan
                                )
                            }
                        }
                        IconButton(
                            onClick = { onRequestCancelPlaylist(playlistId, playlistTitle) },
                            modifier = Modifier.testTag("queue_cancel_playlist_$playlistId")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel playlist download",
                                tint = SdAccentCoral
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { avgProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = if (pausedCount == tasks.size) SdAccentAmber else SdAccentCyan,
                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                expandedPlaylists = if (isExpanded) {
                                    expandedPlaylists - playlistId
                                } else {
                                    expandedPlaylists + playlistId
                                }
                            }
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = if (isExpanded) "Hide tracks" else "Show tracks",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (isExpanded) "Collapse playlist queue" else "Expand playlist queue",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            tasks.forEach { task ->
                                QueueTrackRow(
                                    task = task,
                                    onPause = { onPauseTrack(task.videoId) },
                                    onResume = { onResumeTrack(task.videoId) },
                                    onCancel = { onCancelTrack(task.videoId) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Standalone track downloads
        standaloneTasks.forEach { task ->
            val rowDark = isSdDarkTheme()
            GlossyGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("queue_track_card_${task.videoId}"),
                shape = RoundedCornerShape(16.dp),
                frostedAlpha = glassFrostedAlpha(rowDark),
                specularStrength = glassSpecularStrength(rowDark)
            ) {
                Box(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                    QueueTrackRow(
                        task = task,
                        onPause = { onPauseTrack(task.videoId) },
                        onResume = { onResumeTrack(task.videoId) },
                        onCancel = { onCancelTrack(task.videoId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueTrackRow(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit
) {
    val pct = (task.progress.coerceIn(0f, 1f) * 100).roundToInt()
    val sizeInfo = when {
        task.totalBytes > 0L -> "${formatBytesCompact(task.bytesDownloaded)} / ${formatBytesCompact(task.totalBytes)}"
        task.bytesDownloaded > 0L -> formatBytesCompact(task.bytesDownloaded)
        else -> ""
    }
    val statusText = when (task.status) {
        DownloadStatus.DOWNLOADING -> if (sizeInfo.isNotBlank()) "Downloading $pct% · $sizeInfo" else "Downloading $pct%"
        DownloadStatus.QUEUED -> if (task.bytesDownloaded > 0L) "Queued · $sizeInfo" else "Queued"
        DownloadStatus.PAUSED -> if (sizeInfo.isNotBlank()) "Paused · $sizeInfo" else "Paused"
        DownloadStatus.FAILED -> task.errorMessage?.takeIf { it.isNotBlank() } ?: "Download failed"
        DownloadStatus.COMPLETED -> "Completed"
        DownloadStatus.CANCELLED -> "Cancelled"
    }
    val barColor = when (task.status) {
        DownloadStatus.PAUSED -> SdAccentAmber
        DownloadStatus.FAILED -> SdAccentCoral
        else -> SdAccentCyan
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ArtworkImage(
                url = task.track.thumbnail,
                contentDescription = task.track.title,
                modifier = Modifier.size(44.dp),
                shape = ArtworkShape.ROUNDED,
                decodeSizePx = 140
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = when (task.status) {
                        DownloadStatus.PAUSED -> SdAccentAmber
                        DownloadStatus.FAILED -> SdAccentCoral
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (task.status == DownloadStatus.DOWNLOADING || task.status == DownloadStatus.QUEUED) {
                IconButton(
                    onClick = onPause,
                    modifier = Modifier.testTag("queue_pause_track_${task.videoId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = "Pause download",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else if (task.status == DownloadStatus.PAUSED || task.status == DownloadStatus.FAILED) {
                IconButton(
                    onClick = onResume,
                    modifier = Modifier.testTag("queue_resume_track_${task.videoId}")
                ) {
                    Icon(
                        imageVector = if (task.status == DownloadStatus.FAILED) {
                            Icons.Rounded.Refresh
                        } else {
                            Icons.Rounded.PlayArrow
                        },
                        contentDescription = if (task.status == DownloadStatus.FAILED) "Retry download" else "Resume download",
                        tint = SdAccentCyan
                    )
                }
            }
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("queue_cancel_track_${task.videoId}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel download",
                    tint = SdAccentCoral
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (task.status == DownloadStatus.DOWNLOADING && task.progress <= 0.01f) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
            )
        } else {
            LinearProgressIndicator(
                progress = { task.progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape),
                color = barColor,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
            )
        }
    }
}

/**
 * Selectable card representing a downloaded playlist inside the Downloads tab.
 */
@Composable
fun DownloadedPlaylistCard(
    playlist: DownloadedPlaylist,
    offlineById: Map<String, OfflineTrack>,
    downloadTasks: Map<String, DownloadTask>,
    isActive: Boolean,
    hPad: Dp,
    onOpen: () -> Unit,
    onPlayOffline: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val offlineTracks = remember(playlist.trackIds, offlineById) {
        playlist.trackIds.mapNotNull { offlineById[it] }
    }
    val totalBytes = remember(offlineTracks) {
        offlineTracks.sumOf { it.sizeBytes }
    }
    val status = remember(playlist.trackIds, offlineById, downloadTasks) {
        computePlaylistDownloadStatusSafe(playlist.trackIds, offlineById.keys, downloadTasks)
    }
    val artUrls = remember(playlist.thumbnail, offlineTracks) {
        val urls = offlineTracks.map { it.track.thumbnail }.filter { it.isNotBlank() }.distinct().take(4)
        if (urls.size >= 4) urls else listOfNotNull(playlist.thumbnail.takeIf { it.isNotBlank() } ?: urls.firstOrNull())
    }

    val cardDark = isSdDarkTheme()
    GlossyGlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = hPad)
            .clickable(onClick = onOpen)
            .testTag("downloaded_playlist_card_${playlist.id}"),
        shape = RoundedCornerShape(18.dp),
        frostedAlpha = if (isActive) maxOf(0.38f, glassFrostedAlpha(cardDark)) else glassFrostedAlpha(cardDark),
        specularStrength = glassSpecularStrength(cardDark),
        accentTint = if (isActive) SdAccentGreen else MaterialTheme.colorScheme.primary
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Artwork or 2x2 collage
            if (artUrls.size >= 4) {
                Column(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                ) {
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(
                            model = artUrls[0],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        AsyncImage(
                            model = artUrls[1],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    Row(modifier = Modifier.weight(1f)) {
                        AsyncImage(
                            model = artUrls[2],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        AsyncImage(
                            model = artUrls[3],
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }
            } else {
                ArtworkImage(
                    url = artUrls.firstOrNull().orEmpty(),
                    contentDescription = playlist.title,
                    modifier = Modifier.size(56.dp),
                    shape = ArtworkShape.ROUNDED,
                    decodeSizePx = 160
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = playlist.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    append("${offlineTracks.size}/${playlist.trackIds.size} offline")
                    if (totalBytes > 0L) append(" · ${formatBytesCompact(totalBytes)}")
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                PlaylistDownloadBadge(status = status)
            }

            IconButton(
                onClick = onPlayOffline,
                enabled = offlineTracks.isNotEmpty(),
                modifier = Modifier.testTag("play_downloaded_playlist_${playlist.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play downloaded playlist offline",
                    tint = if (offlineTracks.isNotEmpty()) {
                        SdAccentGreen
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    }
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("delete_downloaded_playlist_${playlist.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove downloaded playlist from storage",
                    tint = SdAccentCoral
                )
            }
        }
    }
}

private fun computePlaylistDownloadStatusSafe(
    trackIds: List<String>,
    offlineIds: Set<String>,
    downloadTasks: Map<String, DownloadTask>
): PlaylistDownloadStatus = com.sdmusic.app.data.model.computePlaylistDownloadStatus(
    trackIds = trackIds,
    offlineIds = offlineIds,
    downloadTasks = downloadTasks
)

fun formatBytesCompact(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = (bytes / 1024.0).coerceAtLeast(1.0)
        String.format(Locale.US, "%.0f KB", kb)
    }
}
