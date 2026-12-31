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
    val errorMessage: String? = null,
    val enqueuedAtMs: Long = System.currentTimeMillis()
)
