package com.sdmusic.app

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Binder
import android.provider.Settings
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.PlaybackAudioFocusManager
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.screens.buildBatteryOptimizationExemptionIntent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackgroundAudioPlaybackSystemTest {

    private lateinit var context: Context
    private var serviceController: ServiceController<TestPlaybackService>? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, TestPlaybackService::class.java),
            Binder()
        )
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
    }

    @After
    fun tearDown() {
        serviceController?.destroy()
        serviceController = null
    }

    @Test
    fun manifest_declaresMediaPlaybackFgsWakeLockAndBatteryExemption() {
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES
        )
        val perms = pkgInfo.requestedPermissions.orEmpty().toSet()
        assertTrue(perms.contains(android.Manifest.permission.FOREGROUND_SERVICE))
        assertTrue(perms.contains(android.Manifest.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK))
        assertTrue(perms.contains(android.Manifest.permission.WAKE_LOCK))
        assertTrue(perms.contains(android.Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS))

        val serviceInfo = pkgInfo.services.orEmpty()
            .firstOrNull { it.name == SdMusicPlaybackService::class.java.name }
        assertTrue(serviceInfo != null)
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            serviceInfo!!.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
        assertEquals(0, serviceInfo.flags and ServiceInfo.FLAG_STOP_WITH_TASK)
    }

    @Test
    fun audioFocusManager_handlesTransientLossDuckingAndPermanentLoss() {
        var permanentLossCount = 0
        var transientLossCount = 0
        var duckState = false
        var resumedCount = 0

        val manager = PlaybackAudioFocusManager(
            context = context,
            shouldPauseOnTransientLoss = { true },
            onFocusLost = { permanent ->
                if (permanent) permanentLossCount += 1 else transientLossCount += 1
            },
            onDuckChanged = { ducked -> duckState = ducked },
            onFocusGained = { shouldResume ->
                if (shouldResume) resumedCount += 1
            }
        )

        assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, manager.requestFocus())
        assertTrue(manager.hasFocus)
        assertEquals(1, manager.requestCount)

        // Ducking
        manager.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue(duckState)
        assertEquals(0.2f, manager.effectiveVolume(1f), 0.001f)
        manager.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(duckState)
        assertEquals(1f, manager.effectiveVolume(1f), 0.001f)
        assertEquals(0, resumedCount)

        // Transient loss -> resume on gain
        manager.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(1, transientLossCount)
        assertFalse(manager.hasFocus)
        manager.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(manager.hasFocus)
        assertEquals(1, resumedCount)

        // Permanent loss -> does not auto-resume
        manager.handleAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, permanentLossCount)
        assertFalse(manager.hasFocus)
        assertEquals(1, manager.abandonCount)
        manager.handleAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1, resumedCount)
    }

    @Test
    fun batteryOptimizationExemptionIntent_targetsAppPackage() {
        val intent = buildBatteryOptimizationExemptionIntent(context)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, intent.action)
        assertEquals(Uri.fromParts("package", context.packageName, null), intent.data)
    }

    @Test
    fun servicePolicyRefresh_togglesStartStickyAndNotStickyImmediately() {
        val delegate = SimpleDelegate()
        val service = createService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song.mp3"))
        player.prepare()
        player.play()

        assertTrue(service.isCpuWakeLockHeldForTest())
        assertTrue(service.isWifiLockHeldForTest())
        assertTrue(service.audioFocusManagerForTest()?.hasFocus == true)

        val refreshIntent = Intent(context, TestPlaybackService::class.java).apply {
            action = SdMusicPlaybackService.ACTION_REFRESH_BACKGROUND_POLICY
        }

        // OFF -> START_NOT_STICKY
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(refreshIntent, 0, 1))

        // ON -> START_STICKY
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        assertEquals(Service.START_STICKY, service.onStartCommand(refreshIntent, 0, 2))
    }

    @Test
    fun onTaskRemoved_respectsKeepPlaybackSettingAndReleasesLocksAndFocusWhenOff() {
        val delegate = SimpleDelegate()
        val service = createService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song.mp3"))
        player.prepare()
        player.play()

        val nm = context.getSystemService(NotificationManager::class.java)!!
        nm.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Test Track")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )

        // When ON: keeps playing and keeps WakeLock
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        assertTrue(player.playWhenReady)
        assertTrue(service.isCpuWakeLockHeldForTest())
        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)

        // When OFF: stops playback, releases locks, abandons focus, cancels notification, stops self
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        assertFalse(player.playWhenReady)
        assertEquals(0, player.mediaItemCount)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertFalse(service.isCpuWakeLockHeldForTest())
        assertFalse(service.isWifiLockHeldForTest())
        assertFalse(service.audioFocusManagerForTest()?.hasFocus == true)
        assertTrue(Shadows.shadowOf(nm).getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID) == null)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
    }

    private fun createService(delegate: PlaybackActionDelegate): TestPlaybackService {
        TestPlaybackService.delegateOverride = delegate
        val controller = Robolectric.buildService(TestPlaybackService::class.java).create()
        serviceController = controller
        return controller.get()
    }

    private class SimpleDelegate : PlaybackActionDelegate {
        override fun hasActiveTrack(): Boolean = true
        override fun hasActiveQueue(): Boolean = true
        override fun isTransitioningTrack(): Boolean = false
        override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean = false
        override fun skipToNextFromSession() {}
        override fun skipToPreviousFromSession() {}
        override fun resumeOrRetryFromSession() {}
        override fun stopPlaybackOnTaskRemoved() {}
    }

    class TestPlaybackService : SdMusicPlaybackService() {
        override fun playbackDelegate(): PlaybackActionDelegate? = delegateOverride

        companion object {
            var delegateOverride: PlaybackActionDelegate? = null
        }
    }
}
