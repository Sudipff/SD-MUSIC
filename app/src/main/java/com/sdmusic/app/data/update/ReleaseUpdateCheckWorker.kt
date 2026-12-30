package com.sdmusic.app.data.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sdmusic.app.SdMusicApplication
import java.util.concurrent.TimeUnit

/**
 * Periodically checks for newer SD MUSIC releases in the background (even when the app is closed)
 * and posts a system-level notification once per newly detected version.
 */
class ReleaseUpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SdMusicApplication ?: return Result.success()
        app.appNotificationStore.pruneExpired()
        return when (val status = app.appUpdateManager.checkForUpdate(isManual = false)) {
            is AppUpdateStatus.Available -> {
                app.appNotificationStore.recordReleaseAvailable(status.manifest)
                app.appUpdateManager.notifyNewReleaseIfNeeded(status.manifest)
                Result.success()
            }
            is AppUpdateStatus.ReadyToInstall -> {
                app.appNotificationStore.recordUpdateReadyToInstall(status.manifest)
                Result.success()
            }
            is AppUpdateStatus.UpToDate,
            is AppUpdateStatus.ReadyToRestart -> Result.success()
            is AppUpdateStatus.Error -> {
                if (runAttemptCount < 2) Result.retry() else Result.success()
            }
            is AppUpdateStatus.Idle,
            is AppUpdateStatus.Checking,
            is AppUpdateStatus.Downloading -> Result.success()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "sd_music_release_update_check"

        fun schedule(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val request = PeriodicWorkRequestBuilder<ReleaseUpdateCheckWorker>(
                    repeatInterval = 4,
                    repeatIntervalTimeUnit = TimeUnit.HOURS,
                    flexTimeInterval = 30,
                    flexTimeIntervalUnit = TimeUnit.MINUTES
                )
                    .setConstraints(constraints)
                    .build()

                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            }
        }
    }
}
