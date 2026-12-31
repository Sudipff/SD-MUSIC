package com.sdmusic.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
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
 * Dedicated Download Queue section displayed at the top of the Downloads tab when
 * any track download is queued, active, paused, or failed.
 */
@Composable
fun DownloadQueueSection(
    downloadTasks: Map<String, DownloadTask>,
    hPad: Dp,
    onPauseTrack: (String) -> Unit,
    onResumeTrack: (String) -> Unit,
    onCancelTrack: (String) -> Unit,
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

    val hasRunningOrQueued = remember(activeTasks) {
        activeTasks.any { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
    }
    val hasPausedOrFailed = remember(activeTasks) {
        activeTasks.any { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
    }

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

        // Individual track downloads
        activeTasks.forEach { task ->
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
