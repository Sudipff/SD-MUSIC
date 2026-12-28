package com.sdmusic.app.data.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.sdmusic.app.MainActivity
import com.sdmusic.app.R

/**
 * Triggered by Android when an APK update replaces the installed package.
 * Cleans up cached update APKs, marks the post-update state, and relaunches
 * or posts a quick-open notification to finish restarting SD MUSIC.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val appContext = context.applicationContext

        AppUpdateManager.onPackageReplaced(appContext)
        runCatching {
            val savedIcon = com.sdmusic.app.data.prefs.MusicPreferencesRepository
                .readBackedUpAppIconStyle(appContext)
            if (savedIcon != null &&
                !com.sdmusic.app.core.platform.AppIconSwitcher.isStyleActive(appContext, savedIcon)
            ) {
                com.sdmusic.app.core.platform.AppIconSwitcher.apply(appContext, savedIcon)
            }
        }

        val launchIntent = appContext.packageManager
            .getLaunchIntentForPackage(appContext.packageName)
            ?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(AppUpdateManager.EXTRA_JUST_UPDATED, true)
            }
            ?: Intent(appContext, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(AppUpdateManager.EXTRA_JUST_UPDATED, true)
            }

        val launched = runCatching {
            appContext.startActivity(launchIntent)
            true
        }.getOrDefault(false)

        if (!launched) {
            postUpdatedNotification(appContext, launchIntent)
        }
    }

    private fun postUpdatedNotification(context: Context, launchIntent: Intent) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val existing = nm.getNotificationChannel(AppUpdateManager.UPDATE_NOTIFICATION_CHANNEL_ID)
            if (existing == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        AppUpdateManager.UPDATE_NOTIFICATION_CHANNEL_ID,
                        context.getString(R.string.update_notification_channel_name),
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = context.getString(R.string.update_notification_channel_description)
                    }
                )
            }
        }
        val pi = PendingIntent.getActivity(
            context,
            AppUpdateManager.UPDATE_NOTIFICATION_ID + 1,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, AppUpdateManager.UPDATE_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle("SD MUSIC updated")
            .setContentText("Tap to restart and open the new version")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching {
            nm.notify(AppUpdateManager.UPDATE_NOTIFICATION_ID, notification)
        }
    }
}
