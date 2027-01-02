package com.sdmusic.app.ui.components

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sdmusic.app.R
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
import com.sdmusic.app.data.model.LyricsProviderPreference
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.ui.motion.LocalSdDialogPaneBounds
import com.sdmusic.app.ui.motion.LocalSdDialogRequestDismiss
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.motion.SdResponsiveModalSheet
import com.sdmusic.app.ui.theme.isSdDarkTheme
import kotlin.math.roundToInt

/**
 * Full 14-option Track Action Bottom Sheet matching Screenshot 3 pixel-for-pixel:
 * Like, Dislike, Download, Add to a playlist, Play next, Add to queue, Artists,
 * Album, Start radio, Main Lyrics Provider, Delete lyrics, Sleep Timer,
 * Playback speed & pitch, Share.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackOptionsBottomSheet(
    track: QueueTrack,
    isLiked: Boolean,
    isDisliked: Boolean,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    currentLyricsProvider: LyricsProviderPreference,
    sleepTimerRemainingSec: Int?,
    sleepTimerEndOfTrack: Boolean,
    playbackSpeed: Float,
    playbackPitch: Float,
    onDismiss: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleDislike: () -> Unit,
    onDownloadOrRemove: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onOpenArtist: () -> Unit,
    onOpenAlbum: () -> Unit,
    onStartRadio: () -> Unit,
    onSelectLyricsProvider: (LyricsProviderPreference) -> Unit,
    onDeleteLyrics: () -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepTimerEndOfTrack: () -> Unit,
    onCancelSleepTimer: () -> Unit,
    onSetSpeedPitch: (Float, Float) -> Unit,
    downloadTask: DownloadTask? = null,
    onPauseDownload: (() -> Unit)? = null,
    onResumeDownload: (() -> Unit)? = null,
    onCancelDownload: (() -> Unit)? = null,
    trackSizeLabel: String? = null
) {
    val context = LocalContext.current
    val isDark = isSdDarkTheme()
    val sheetBg = if (isDark) Color(0xFF14171B) else Color(0xFFF8FAFC)
    val primaryText = if (isDark) Color(0xFFF8FAFC) else Color(0xFF090F1E)
    val secondaryText = if (isDark) Color(0xFFA1A8B3) else Color(0xFF475569)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.08f)

    var showLyricsProviderDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showSpeedPitchDialog by remember { mutableStateOf(false) }
    var showConfirmRemoveDownload by remember { mutableStateOf(false) }
    var showConfirmDeleteLyrics by remember { mutableStateOf(false) }

    SdResponsiveModalSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetBg,
        contentColor = primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.22f))
            )
        }
    ) { isLandscapePopup ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!isLandscapePopup) Modifier.navigationBarsPadding() else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(bottom = if (isLandscapePopup) 12.dp else 18.dp)
        ) {
            // Track header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ArtworkImage(
                    url = track.thumbnail,
                    contentDescription = track.title,
                    modifier = Modifier.size(50.dp),
                    shape = ArtworkShape.ROUNDED,
                    decodeSizePx = 180
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val headerSubtitle = track.artist.trim()
                    if (headerSubtitle.isNotBlank()) {
                        Text(
                            text = headerSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(
                color = dividerColor,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            // 1. Like
            TrackOptionRow(
                icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                iconTint = if (isLiked) Color(0xFFFB7185) else primaryText,
                label = if (isLiked) "Liked" else "Like",
                textColor = primaryText,
                tag = "track_opt_like",
                onClick = {
                    onToggleLike()
                    onDismiss()
                }
            )

            // 2. Dislike
            TrackOptionRow(
                icon = if (isDisliked) Icons.Rounded.ThumbDown else Icons.Rounded.ThumbDownOffAlt,
                iconTint = if (isDisliked) Color(0xFFF59E0B) else primaryText,
                label = "Dislike (YouTube Music will not recommend this song frequently)",
                textColor = primaryText,
                tag = "track_opt_dislike",
                onClick = {
                    onToggleDislike()
                    onDismiss()
                }
            )

            // 3. Download (with queue pause/resume/cancel controls)
            val taskStatus = downloadTask?.status
            val pct = ((downloadTask?.progress ?: downloadProgress ?: 0f).coerceIn(0f, 1f) * 100).roundToInt()
            val cleanSize = trackSizeLabel?.takeIf { it.isNotBlank() }
            val downloadLabel = when {
                taskStatus == DownloadStatus.DOWNLOADING -> {
                    val activeSize = when {
                        downloadTask.totalBytes > 0L ->
                            " · ${formatBytesCompact(downloadTask.bytesDownloaded)} / ${formatBytesCompact(downloadTask.totalBytes)}"
                        downloadTask.bytesDownloaded > 0L ->
                            " · ${formatBytesCompact(downloadTask.bytesDownloaded)}"
                        else -> ""
                    }
                    "Downloading ($pct%$activeSize) — Tap to pause"
                }
                taskStatus == DownloadStatus.QUEUED -> "Queued for download — Tap to pause"
                taskStatus == DownloadStatus.PAUSED -> "Download paused ($pct%) — Tap to resume"
                taskStatus == DownloadStatus.FAILED -> "Download failed — Tap to retry"
                downloadProgress != null -> "Downloading (${(downloadProgress * 100).roundToInt()}%)"
                isDownloaded -> if (cleanSize != null) "Downloaded · $cleanSize (Tap to remove)" else "Downloaded (Tap to remove)"
                else -> if (cleanSize != null) "Download ($cleanSize)" else "Download"
            }
            val downloadIcon = when {
                taskStatus == DownloadStatus.DOWNLOADING || taskStatus == DownloadStatus.QUEUED -> Icons.Rounded.PauseCircleOutline
                taskStatus == DownloadStatus.PAUSED -> Icons.Rounded.PlayCircleOutline
                taskStatus == DownloadStatus.FAILED -> Icons.Rounded.Refresh
                isDownloaded -> Icons.Rounded.DownloadDone
                else -> Icons.Rounded.DownloadForOffline
            }
            val downloadTint = when {
                taskStatus == DownloadStatus.DOWNLOADING || taskStatus == DownloadStatus.QUEUED -> SdAccentCyan
                taskStatus == DownloadStatus.PAUSED -> SdAccentAmber
                taskStatus == DownloadStatus.FAILED -> SdAccentCoral
                isDownloaded -> Color(0xFF34D399)
                else -> primaryText
            }
            TrackOptionRow(
                icon = downloadIcon,
                iconTint = downloadTint,
                label = downloadLabel,
                textColor = primaryText,
                tag = "track_opt_download",
                onClick = {
                    when {
                        taskStatus == DownloadStatus.DOWNLOADING || taskStatus == DownloadStatus.QUEUED -> {
                            (onPauseDownload ?: onDownloadOrRemove).invoke()
                            onDismiss()
                        }
                        taskStatus == DownloadStatus.PAUSED || taskStatus == DownloadStatus.FAILED -> {
                            (onResumeDownload ?: onDownloadOrRemove).invoke()
                            onDismiss()
                        }
                        isDownloaded -> showConfirmRemoveDownload = true
                        else -> {
                            onDownloadOrRemove()
                            onDismiss()
                        }
                    }
                }
            )
            if (onCancelDownload != null && taskStatus != null && taskStatus.isActiveOrPending) {
                TrackOptionRow(
                    icon = Icons.Rounded.Cancel,
                    iconTint = SdAccentCoral,
                    label = "Cancel download",
                    textColor = SdAccentCoral,
                    tag = "track_opt_cancel_download",
                    onClick = {
                        onCancelDownload()
                        onDismiss()
                    }
                )
            }

            // 4. Add to a playlist
            TrackOptionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                iconTint = primaryText,
                label = "Add to a playlist",
                textColor = primaryText,
                tag = "track_opt_add_playlist",
                onClick = { onAddToPlaylist() }
            )

            // 5. Play next
            TrackOptionRow(
                icon = Icons.Rounded.PlayCircleOutline,
                iconTint = primaryText,
                label = "Play next",
                textColor = primaryText,
                tag = "track_opt_play_next",
                onClick = {
                    onPlayNext()
                    onDismiss()
                }
            )

            // 6. Add to queue
            TrackOptionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                iconTint = primaryText,
                label = "Add to queue",
                textColor = primaryText,
                tag = "track_opt_add_queue",
                onClick = {
                    onAddToQueue()
                    onDismiss()
                }
            )

            // 7. Artists
            TrackOptionRow(
                icon = Icons.Rounded.Groups,
                iconTint = primaryText,
                label = "Artists",
                textColor = primaryText,
                trailingText = track.artists.firstOrNull()?.name ?: track.artist,
                trailingColor = secondaryText,
                tag = "track_opt_artists",
                onClick = {
                    onDismiss()
                    onOpenArtist()
                }
            )

            // 8. Album name
            TrackOptionRow(
                icon = Icons.Rounded.Album,
                iconTint = primaryText,
                label = track.album?.name?.takeIf { it.isNotBlank() } ?: track.title,
                textColor = primaryText,
                tag = "track_opt_album",
                onClick = {
                    onDismiss()
                    onOpenAlbum()
                }
            )

            // 9. Start radio
            TrackOptionRow(
                icon = Icons.Rounded.Sensors,
                iconTint = primaryText,
                label = "Start radio",
                textColor = primaryText,
                tag = "track_opt_start_radio",
                onClick = {
                    onDismiss()
                    onStartRadio()
                }
            )

            // 10. Main Lyrics Provider
            TrackOptionRow(
                icon = Icons.Rounded.Lyrics,
                iconTint = primaryText,
                label = "Main Lyrics Provider",
                textColor = primaryText,
                trailingText = currentLyricsProvider.label.substringBefore(" "),
                trailingColor = secondaryText,
                tag = "track_opt_lyrics_provider",
                onClick = { showLyricsProviderDialog = true }
            )

            // 11. Delete lyrics
            TrackOptionRow(
                icon = Icons.Rounded.DeleteOutline,
                iconTint = primaryText,
                label = "Delete lyrics",
                textColor = primaryText,
                tag = "track_opt_delete_lyrics",
                onClick = {
                    showConfirmDeleteLyrics = true
                }
            )

            // 12. Sleep Timer
            val sleepBadge = when {
                sleepTimerEndOfTrack -> "End of track"
                sleepTimerRemainingSec != null && sleepTimerRemainingSec > 0 -> {
                    val m = sleepTimerRemainingSec / 60
                    val s = sleepTimerRemainingSec % 60
                    "%d:%02d".format(m, s)
                }
                else -> null
            }
            TrackOptionRow(
                icon = Icons.Rounded.Timer,
                iconTint = if (sleepBadge != null) Color(0xFF8FD3FE) else primaryText,
                label = "Sleep Timer",
                textColor = primaryText,
                trailingText = sleepBadge,
                trailingColor = Color(0xFF8FD3FE),
                tag = "track_opt_sleep_timer",
                onClick = { showSleepTimerDialog = true }
            )

            // 13. Playback speed & pitch
            val speedBadge = if (playbackSpeed != 1f || playbackPitch != 1f) {
                "%.2gx · %.2gx".format(playbackSpeed, playbackPitch)
            } else null
            TrackOptionRow(
                icon = Icons.Rounded.Speed,
                iconTint = if (speedBadge != null) Color(0xFF8FD3FE) else primaryText,
                label = "Playback speed & pitch",
                textColor = primaryText,
                trailingText = speedBadge,
                trailingColor = Color(0xFF8FD3FE),
                tag = "track_opt_speed_pitch",
                onClick = { showSpeedPitchDialog = true }
            )

            // 14. Share
            TrackOptionRow(
                icon = Icons.Rounded.Share,
                iconTint = primaryText,
                label = "Share",
                textColor = primaryText,
                tag = "track_opt_share",
                onClick = {
                    val shareLink = "https://music.youtube.com/watch?v=${track.videoId}"
                    val shareText = "${track.title} - ${track.artist}\n$shareLink"
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, track.title)
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(sendIntent, "Share song"))
                    }
                    onDismiss()
                }
            )
        }
    }

    if (showLyricsProviderDialog) {
        LyricsProviderPickerDialog(
            selected = currentLyricsProvider,
            onSelect = { provider ->
                onSelectLyricsProvider(provider)
                showLyricsProviderDialog = false
                onDismiss()
            },
            onDismiss = { showLyricsProviderDialog = false }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            remainingSec = sleepTimerRemainingSec,
            endOfTrack = sleepTimerEndOfTrack,
            onSelectMinutes = { mins ->
                onSetSleepTimerMinutes(mins)
                showSleepTimerDialog = false
                onDismiss()
            },
            onSelectEndOfTrack = {
                onSetSleepTimerEndOfTrack()
                showSleepTimerDialog = false
                onDismiss()
            },
            onCancelTimer = {
                onCancelSleepTimer()
                showSleepTimerDialog = false
                onDismiss()
            },
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showSpeedPitchDialog) {
        PlaybackSpeedPitchDialog(
            initialSpeed = playbackSpeed,
            initialPitch = playbackPitch,
            onApply = { sp, pt ->
                onSetSpeedPitch(sp, pt)
            },
            onDismiss = { showSpeedPitchDialog = false }
        )
    }

    if (showConfirmRemoveDownload) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showConfirmRemoveDownload = false },
            modifier = Modifier.testTag("confirm_remove_download_dialog"),
            title = { Text(stringResource(R.string.confirm_remove_download_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.confirm_remove_download_body, track.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmRemoveDownload = false
                        onDownloadOrRemove()
                        onDismiss()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_remove_download_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_remove_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { showConfirmRemoveDownload = false } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_remove_download_button")
                ) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }

    if (showConfirmDeleteLyrics) {
        SdAnimatedAlertDialog(
            onDismissRequest = { showConfirmDeleteLyrics = false },
            modifier = Modifier.testTag("confirm_delete_lyrics_dialog"),
            title = { Text(stringResource(R.string.confirm_delete_lyrics_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.confirm_delete_lyrics_body, track.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmDeleteLyrics = false
                        onDeleteLyrics()
                        onDismiss()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_lyrics_button")
                ) {
                    Text(
                        text = stringResource(R.string.confirm_delete_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                val requestDismiss = LocalSdDialogRequestDismiss.current
                TextButton(
                    onClick = { requestDismiss?.invoke() ?: run { showConfirmDeleteLyrics = false } },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_delete_lyrics_button")
                ) {
                    Text(stringResource(R.string.confirm_cancel_action))
                }
            }
        )
    }
}

@Composable
private fun TrackOptionRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    textColor: Color,
    tag: String,
    trailingText: String? = null,
    trailingColor: Color = Color.Gray,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(23.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = textColor,
            modifier = Modifier.weight(1f)
        )
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelMedium,
                color = trailingColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 110.dp)
            )
        }
    }
}

@Composable
fun LyricsProviderPickerDialog(
    selected: LyricsProviderPreference,
    onSelect: (LyricsProviderPreference) -> Unit,
    onDismiss: () -> Unit
) {
    val isScopedPane = LocalSdDialogPaneBounds.current != null
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Main Lyrics Provider", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(if (isScopedPane) 0.dp else 4.dp)) {
                LyricsProviderPreference.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(option) }
                            .padding(
                                horizontal = if (isScopedPane) 4.dp else 8.dp,
                                vertical = if (isScopedPane) 2.dp else 10.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isScopedPane) 6.dp else 10.dp)
                    ) {
                        RadioButton(
                            selected = option == selected,
                            onClick = { onSelect(option) }
                        )
                        Text(
                            text = option.label,
                            style = if (isScopedPane) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                            fontWeight = if (option == selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(onClick = { requestDismiss?.invoke() ?: onDismiss() }) { Text("Close") }
        }
    )
}

@Composable
fun SleepTimerDialog(
    remainingSec: Int?,
    endOfTrack: Boolean,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfTrack: () -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    val presets = listOf(5, 10, 15, 30, 45, 60)
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep Timer", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (endOfTrack) {
                    Text(
                        text = "Active: Stopping at end of current song",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (remainingSec != null && remainingSec > 0) {
                    val mins = remainingSec / 60
                    val secs = remainingSec % 60
                    Text(
                        text = "Remaining: %d:%02d".format(mins, secs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                presets.forEach { mins ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectMinutes(mins) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("$mins minutes", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectEndOfTrack() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("End of current track", style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {
            if (remainingSec != null || endOfTrack) {
                TextButton(onClick = onCancelTimer) { Text("Turn Off Timer") }
            }
        },
        dismissButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(onClick = { requestDismiss?.invoke() ?: onDismiss() }) { Text("Close") }
        }
    )
}

@Composable
fun PlaybackSpeedPitchDialog(
    initialSpeed: Float,
    initialPitch: Float,
    onApply: (Float, Float) -> Unit,
    onDismiss: () -> Unit
) {
    var speed by remember(initialSpeed) { mutableFloatStateOf(initialSpeed) }
    var pitch by remember(initialPitch) { mutableFloatStateOf(initialPitch) }

    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Playback Speed & Pitch", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Speed", fontWeight = FontWeight.SemiBold)
                        Text("%.2fx".format(speed), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = speed,
                        onValueChange = {
                            val snapped = (it * 20f).roundToInt() / 20f
                            speed = snapped
                            onApply(snapped, pitch)
                        },
                        valueRange = 0.5f..2.0f
                    )
                }

                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Pitch", fontWeight = FontWeight.SemiBold)
                        Text("%.2fx".format(pitch), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = pitch,
                        onValueChange = {
                            val snapped = (it * 20f).roundToInt() / 20f
                            pitch = snapped
                            onApply(speed, snapped)
                        },
                        valueRange = 0.5f..2.0f
                    )
                }
            }
        },
        confirmButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(onClick = { requestDismiss?.invoke() ?: onDismiss() }) { Text("Done") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    speed = 1.0f
                    pitch = 1.0f
                    onApply(1.0f, 1.0f)
                }
            ) {
                Text("Reset (1.0x)")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistBottomSheet(
    track: QueueTrack,
    playlists: List<UserPlaylist>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (UserPlaylist) -> Unit,
    onCreateNewPlaylist: (String) -> Unit
) {
    val isDark = isSdDarkTheme()
    val sheetBg = if (isDark) Color(0xFF14171B) else Color(0xFFF8FAFC)
    var showCreate by remember { mutableStateOf(false) }

    SdResponsiveModalSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetBg,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("add_to_playlist_sheet")
    ) { isLandscapePopup ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (!isLandscapePopup) {
                        Modifier
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .navigationBarsPadding()
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 20.dp, vertical = if (isLandscapePopup) 14.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Add to playlist",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                FilledTonalButton(onClick = { showCreate = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New")
                }
            }

            if (playlists.isEmpty()) {
                Text(
                    text = "No playlists yet. Tap New to create one for \"${track.title}\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(playlists, key = { it.id }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .testTag("add_to_playlist_item_${pl.id}")
                                .clickable { onSelectPlaylist(pl) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ArtworkImage(
                                url = pl.tracks.firstOrNull()?.thumbnail,
                                contentDescription = pl.name,
                                modifier = Modifier.size(44.dp),
                                shape = ArtworkShape.ROUNDED,
                                decodeSizePx = 140
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${pl.tracks.size} songs",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Rounded.AddCircleOutline, contentDescription = "Add")
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    if (showCreate) {
        CreatePlaylistDialog(
            onCreate = { name ->
                showCreate = false
                onCreateNewPlaylist(name)
            },
            onDismiss = { showCreate = false }
        )
    }
}

@Composable
fun CreatePlaylistDialog(
    initialName: String = "",
    title: String = "Create playlist",
    confirmLabel: String = "Create",
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    SdAnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text("Playlist name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.trim().ifBlank { "My Playlist" }) }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            val requestDismiss = LocalSdDialogRequestDismiss.current
            TextButton(onClick = { requestDismiss?.invoke() ?: onDismiss() }) { Text("Cancel") }
        }
    )
}
