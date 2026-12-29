package com.sdmusic.app.data.model

import androidx.compose.runtime.Immutable

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isActiveOrPending: Boolean
        get() = this == QUEUED || this == DOWNLOADING || this == PAUSED || this == FAILED
}

@Immutable
data class DownloadTask(
    val videoId: String,
    val track: QueueTrack,
    val status: DownloadStatus,
    val progress: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val playlistId: String? = null,
    val playlistTitle: String? = null,
    val errorMessage: String? = null,
    val enqueuedAtMs: Long = System.currentTimeMillis()
)

@Immutable
data class DownloadedPlaylist(
    val id: String,
    val title: String,
    val author: String? = null,
    val thumbnail: String = "",
    val trackIds: List<String> = emptyList(),
    val downloadedAtMs: Long = System.currentTimeMillis()
)

enum class PlaylistDownloadState {
    NONE,
    PARTIAL,
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED
}

@Immutable
data class PlaylistDownloadStatus(
    val state: PlaylistDownloadState = PlaylistDownloadState.NONE,
    val downloadedCount: Int = 0,
    val totalCount: Int = 0,
    val activeCount: Int = 0,
    val pausedCount: Int = 0,
    val progress: Float = 0f
)

fun computePlaylistDownloadStatus(
    trackIds: List<String>,
    offlineIds: Set<String>,
    downloadTasks: Map<String, DownloadTask>
): PlaylistDownloadStatus {
    val distinctIds = trackIds.filter { it.isNotBlank() }.distinct()
    if (distinctIds.isEmpty()) return PlaylistDownloadStatus()

    var downloaded = 0
    var downloading = 0
    var queued = 0
    var paused = 0
    var progressSum = 0f

    for (id in distinctIds) {
        if (id in offlineIds) {
            downloaded++
            progressSum += 1f
        } else {
            val task = downloadTasks[id]
            when (task?.status) {
                DownloadStatus.DOWNLOADING -> {
                    downloading++
                    progressSum += task.progress.coerceIn(0f, 1f)
                }
                DownloadStatus.QUEUED -> {
                    queued++
                    progressSum += task.progress.coerceIn(0f, 0.99f)
                }
                DownloadStatus.PAUSED -> {
                    paused++
                    progressSum += task.progress.coerceIn(0f, 0.99f)
                }
                DownloadStatus.COMPLETED -> {
                    downloaded++
                    progressSum += 1f
                }
                else -> Unit
            }
        }
    }

    val total = distinctIds.size
    val active = downloading + queued
    val state = when {
        downloaded >= total -> PlaylistDownloadState.COMPLETED
        downloading > 0 -> PlaylistDownloadState.DOWNLOADING
        queued > 0 -> PlaylistDownloadState.QUEUED
        paused > 0 -> PlaylistDownloadState.PAUSED
        downloaded > 0 -> PlaylistDownloadState.PARTIAL
        else -> PlaylistDownloadState.NONE
    }
    return PlaylistDownloadStatus(
        state = state,
        downloadedCount = downloaded,
        totalCount = total,
        activeCount = active,
        pausedCount = paused,
        progress = (progressSum / total.toFloat()).coerceIn(0f, 1f)
    )
}
