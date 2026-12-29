package com.sdmusic.app.data.library

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.sdmusic.app.MainActivity
import com.sdmusic.app.R
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask

/**
 * Manages the system notification for offline music downloads.
 * Shows live download progress, paused/failed summaries, and completion status.
 * Tapping the notification opens SD MUSIC directly to the Library Downloads section.
 */
class DownloadNotificationHelper(private val context: Context) {

    private val lock = Any()
    private var lastUpdateMs: Long = 0L
    private var batchCompletedCount: Int = 0
    private var batchLastCompletedTitle: String? = null
    private var hadActiveInBatch: Boolean = false

    fun recordCompleted(trackTitle: String) {
        synchronized(lock) {
            batchCompletedCount++
            batchLastCompletedTitle = trackTitle.takeIf { it.isNotBlank() }
        }
    }

    fun refresh(tasks: Map<String, DownloadTask>, force: Boolean = false) {
        val ctx = context.applicationContext
        val all = tasks.values.toList()
        val downloading = all.filter { it.status == DownloadStatus.DOWNLOADING }
        val queued = all.filter { it.status == DownloadStatus.QUEUED }
        val paused = all.filter { it.status == DownloadStatus.PAUSED }
        val failed = all.filter { it.status == DownloadStatus.FAILED }
        val activeCount = downloading.size + queued.size

        if (activeCount > 0) {
            val now = SystemClock.elapsedRealtime()
            if (!force && now - lastUpdateMs < PROGRESS_THROTTLE_MS) return
            lastUpdateMs = now

            val primary = downloading.firstOrNull() ?: queued.first()
            val progressSum: Float
            val completedInBatch: Int
            synchronized(lock) {
                hadActiveInBatch = true
                completedInBatch = batchCompletedCount
            }
            val totalInBatch = (activeCount + completedInBatch).coerceAtLeast(1)
            progressSum = downloading.sumOf { it.progress.toDouble() }.toFloat()
            val overallPercent = (
                ((completedInBatch + progressSum) / totalInBatch.toFloat()) * 100f
                ).toInt().coerceIn(0, 99)
            val isIndeterminate = downloading.isEmpty() ||
                (downloading.all { it.progress <= 0.025f && it.bytesDownloaded <= 0L })

            val title = if (totalInBatch == 1) {
                "Downloading ${primary.track.title}"
            } else {
                "Downloading ${completedInBatch + 1}/$totalInBatch"
            }
            val subtitle = when {
                totalInBatch == 1 -> {
                    val artist = primary.track.artist.takeIf { it.isNotBlank() }
                    if (isIndeterminate) artist ?: "Starting..."
                    else if (artist != null) "$overallPercent% · $artist" else "$overallPercent%"
                }
                paused.isNotEmpty() -> "$overallPercent% · ${primary.track.title} · ${paused.size} paused"
                else -> "$overallPercent% · ${primary.track.title}"
            }

            postNotification(
                ctx = ctx,
                title = title,
                text = subtitle,
                progressPercent = overallPercent,
                indeterminate = isIndeterminate,
                ongoing = true,
                autoCancel = false,
                showProgress = true
            )
            return
        }

        // No active or queued downloads left.
        if (paused.isNotEmpty()) {
            val subtitle = if (paused.size == 1) {
                paused.first().track.title
            } else {
                "${paused.size} downloads paused"
            }
            postNotification(
                ctx = ctx,
                title = "Downloads paused",
                text = subtitle,
                progressPercent = 0,
                indeterminate = false,
                ongoing = false,
                autoCancel = true,
                showProgress = false
            )
            return
        }

        val completedCount: Int
        val lastTitle: String?
        val wasActive: Boolean
        synchronized(lock) {
            completedCount = batchCompletedCount
            lastTitle = batchLastCompletedTitle
            wasActive = hadActiveInBatch
            batchCompletedCount = 0
            batchLastCompletedTitle = null
            hadActiveInBatch = false
        }

        if (wasActive && completedCount > 0) {
            val title = if (completedCount == 1) {
                "Download complete"
            } else {
                "$completedCount downloads complete"
            }
            val text = if (completedCount == 1 && !lastTitle.isNullOrBlank()) {
                lastTitle
            } else {
                "Tap to open Downloads"
            }
            postNotification(
                ctx = ctx,
                title = title,
                text = text,
                progressPercent = 100,
                indeterminate = false,
                ongoing = false,
                autoCancel = true,
                showProgress = false
            )
        } else if (failed.isNotEmpty()) {
            val title = if (failed.size == 1) "Download failed" else "${failed.size} downloads failed"
            val text = if (failed.size == 1) {
                failed.first().track.title
            } else {
                "Tap to retry in Downloads"
            }
            postNotification(
                ctx = ctx,
                title = title,
                text = text,
                progressPercent = 0,
                indeterminate = false,
                ongoing = false,
                autoCancel = true,
                showProgress = false
            )
        } else {
            cancel(ctx)
        }
    }

    fun cancel(ctx: Context = context.applicationContext) {
        synchronized(lock) {
            batchCompletedCount = 0
            batchLastCompletedTitle = null
            hadActiveInBatch = false
        }
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(DOWNLOAD_NOTIFICATION_ID)
        }
    }

    private fun postNotification(
        ctx: Context,
        title: String,
        text: String,
        progressPercent: Int,
        indeterminate: Boolean,
        ongoing: Boolean,
        autoCancel: Boolean,
        showProgress: Boolean
    ) {
        if (!hasNotificationPermission(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(ctx, nm)

        val tapIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        val pi = PendingIntent.getActivity(
            ctx,
            DOWNLOAD_NOTIFICATION_ID,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(ctx, DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(ongoing)
            .setAutoCancel(autoCancel)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (showProgress) {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), indeterminate)
        } else {
            builder.setProgress(0, 0, false)
        }

        runCatching {
            nm.notify(DOWNLOAD_NOTIFICATION_ID, builder.build())
        }
    }

    private fun ensureChannel(ctx: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(DOWNLOAD_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        DOWNLOAD_CHANNEL_ID,
                        ctx.getString(R.string.download_notification_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = ctx.getString(R.string.download_notification_channel_description)
                        setShowBadge(false)
                    }
                )
            }
        }
    }

    private fun hasNotificationPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "sd_music_downloads"
        const val DOWNLOAD_NOTIFICATION_ID = 1003
        const val EXTRA_OPEN_DOWNLOADS = "com.sdmusic.app.EXTRA_OPEN_DOWNLOADS"
        private const val PROGRESS_THROTTLE_MS = 400L
    }
}
