package com.sdmusic.app

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentCallbacks2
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
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.player.PersistedPlaybackSession
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.PlaybackAudioFocusManager
import com.sdmusic.app.player.PlaybackSessionStore
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.screens.buildAppNotificationSettingsIntent
import com.sdmusic.app.ui.screens.buildBackgroundDataSettingsIntent
import com.sdmusic.app.ui.screens.buildBatteryOptimizationExemptionIntent
import com.sdmusic.app.ui.screens.buildOemBackgroundSettingsCandidates
import com.sdmusic.app.ui.screens.buildPlaybackChannelSettingsIntent
import com.sdmusic.app.ui.screens.isAppBackgroundRestricted
import com.sdmusic.app.ui.screens.isPlaybackNotificationChannelEnabled
import com.sdmusic.app.ui.screens.resolveOemBackgroundGuide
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

    @Test
    fun backgroundDataSettingsIntent_targetsAppPackage() {
        val intent = buildBackgroundDataSettingsIntent(context)
        assertEquals(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, intent.action)
        assertEquals(Uri.fromParts("package", context.packageName, null), intent.data)
    }

    @Test
    fun powerStateTransition_whenPlaying_renewsWakeLockAndKeepsLocksHeld() {
        val delegate = SimpleDelegate()
        val service = createService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song.mp3"))
        player.prepare()
        player.play()

        val initialAcquires = service.wakeLockAcquireCount
        service.handlePowerStateTransition()
        assertTrue(service.wakeLockAcquireCount > initialAcquires)
        assertTrue(service.isCpuWakeLockHeldForTest())
        assertTrue(service.isWifiLockHeldForTest())
    }

    @Test
    fun playbackSessionStore_persistsAndRestoresWasPlayingFlag() {
        val store = PlaybackSessionStore(context)
        val track = QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Recovery Song",
            artist = "Artist",
            thumbnail = "https://example.com/thumb.jpg"
        )
        store.save(
            PersistedPlaybackSession(
                queue = listOf(track),
                currentTrackIndex = 0,
                activeTrack = track,
                positionMs = 45_000L,
                durationMs = 200_000L,
                shuffleEnabled = false,
                repeatMode = RepeatMode.OFF,
                wasPlaying = true
            ),
            commitImmediately = true
        )
        val reloaded = PlaybackSessionStore(context).load()
        assertEquals(true, reloaded?.wasPlaying)
        assertEquals(45_000L, reloaded?.positionMs)
    }

    @Test
    fun onStartCommand_withNullIntentAndWasPlayingBeforeProcessDeath_resumesAndReturnsSticky() {
        val delegate = SimpleDelegate(wasPlayingBeforeDeath = true)
        val service = createService(delegate)
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)

        val result = service.onStartCommand(null, 0, 11)
        assertEquals(Service.START_STICKY, result)
        assertEquals(1, delegate.processRestartResumeCalls)
        assertTrue(service.isCpuWakeLockHeldForTest())
    }

    @Test
    fun onStartCommand_withNullIntentAndPausedBeforeProcessDeath_doesNotAutoResume() {
        val delegate = SimpleDelegate(wasPlayingBeforeDeath = false)
        val service = createService(delegate)
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)

        val result = service.onStartCommand(null, 0, 12)
        assertEquals(Service.START_NOT_STICKY, result)
        assertEquals(0, delegate.processRestartResumeCalls)
    }

    @Test
    fun resolveOemBackgroundGuide_andCandidateIntents_coverMajorBrandsWithFallback() {
        val xiaomiGuide = resolveOemBackgroundGuide("Xiaomi")
        assertTrue(xiaomiGuide.brandLabel.contains("Xiaomi"))
        val xiaomiCandidates = buildOemBackgroundSettingsCandidates(context, "Xiaomi")
        assertTrue(xiaomiCandidates.size >= 2)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, xiaomiCandidates.last().action)

        val samsungGuide = resolveOemBackgroundGuide("samsung")
        assertTrue(samsungGuide.brandLabel.contains("Samsung"))
        assertEquals(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            buildOemBackgroundSettingsCandidates(context, "samsung").last().action
        )

        val genericGuide = resolveOemBackgroundGuide("Google")
        assertTrue(genericGuide.steps.isNotEmpty())
    }

    @Test
    fun appNotificationSettingsIntent_targetsAppPackage() {
        val intent = buildAppNotificationSettingsIntent(context)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(context.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun playbackChannelSettingsIntent_andChannelEnabledCheck_reflectChannelImportance() {
        val intent = buildPlaybackChannelSettingsIntent(context)
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(context.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertEquals(
            SdMusicPlaybackService.PLAYBACK_CHANNEL_ID,
            intent.getStringExtra(Settings.EXTRA_CHANNEL_ID)
        )

        val nm = context.getSystemService(NotificationManager::class.java)!!
        nm.createNotificationChannel(
            NotificationChannel(
                SdMusicPlaybackService.PLAYBACK_CHANNEL_ID,
                "Playback",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        assertTrue(isPlaybackNotificationChannelEnabled(context))

        val channel = nm.getNotificationChannel(SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)!!
        channel.importance = NotificationManager.IMPORTANCE_NONE
        nm.createNotificationChannel(channel)
        assertFalse(isPlaybackNotificationChannelEnabled(context))
    }

    @Test
    fun handlePlaybackResumption_returnsLoadedItemOrTriggersAsyncResumeWhenEmpty() {
        val delegate = SimpleDelegate()
        val service = createService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!

        // Empty player with active saved track -> triggers async resumption
        val emptyFuture = service.handlePlaybackResumption(player)
        assertTrue(emptyFuture.isDone)
        assertEquals(1, delegate.resumptionCalls)
        assertTrue(service.isCpuWakeLockHeldForTest())

        // Loaded item -> resolves immediately with item and position
        player.setMediaItem(MediaItem.fromUri("https://example.com/song.mp3"))
        player.prepare()
        val loadedFuture = service.handlePlaybackResumption(player)
        assertTrue(loadedFuture.isDone)
        val result = loadedFuture.get()
        assertEquals(1, result.mediaItems.size)
        assertEquals(0, result.startIndex)
    }

    @Test
    fun isAppBackgroundRestricted_andMemoryPressureHandler_workSafely() {
        assertFalse(isAppBackgroundRestricted(context))
        val app = context as? SdMusicApplication
        app?.handleMemoryPressure(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        app?.handleMemoryPressure(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
    }

    private fun createService(delegate: PlaybackActionDelegate): TestPlaybackService {
        TestPlaybackService.delegateOverride = delegate
        val controller = Robolectric.buildService(TestPlaybackService::class.java).create()
        serviceController = controller
        return controller.get()
    }

    private class SimpleDelegate(
        private val wasPlayingBeforeDeath: Boolean = false
    ) : PlaybackActionDelegate {
        var processRestartResumeCalls: Int = 0
        var resumptionCalls: Int = 0
        override fun hasActiveTrack(): Boolean = true
        override fun hasActiveQueue(): Boolean = true
        override fun isTransitioningTrack(): Boolean = false
        override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean = false
        override fun skipToNextFromSession() {}
        override fun skipToPreviousFromSession() {}
        override fun resumeOrRetryFromSession() {}
        override fun stopPlaybackOnTaskRemoved() {}
        override fun wasPlayingBeforeProcessDeath(): Boolean = wasPlayingBeforeDeath
        override fun resumeRestoredPlaybackFromProcessRestart() {
            processRestartResumeCalls += 1
        }
        override fun resumeRestoredPlaybackFromResumption() {
            resumptionCalls += 1
        }
    }

    class TestPlaybackService : SdMusicPlaybackService() {
        override fun playbackDelegate(): PlaybackActionDelegate? = delegateOverride

        companion object {
            var delegateOverride: PlaybackActionDelegate? = null
        }
    }
}
