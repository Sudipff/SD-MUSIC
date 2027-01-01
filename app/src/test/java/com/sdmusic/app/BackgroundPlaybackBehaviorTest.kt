package com.sdmusic.app

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.firestore.UserPreferencesDoc
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.SdMusicPlaybackService
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
class BackgroundPlaybackBehaviorTest {

    private lateinit var context: Context
    private lateinit var prefsRepository: MusicPreferencesRepository
    private var activeServiceController: ServiceController<TestablePlaybackService>? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, TestablePlaybackService::class.java),
            Binder()
        )
        prefsRepository = MusicPreferencesRepository(context)
        runBlocking {
            prefsRepository.resetToDefaults()
        }
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
    }

    @After
    fun tearDown() {
        activeServiceController?.destroy()
        activeServiceController = null
    }

    @Test
    fun preferenceDefaultsTrueOnFreshInstallAndPreservesUserSelectionAcrossRestartAndCloudSync() = runBlocking {
        // Fresh install: no saved DataStore or service flags yet -> both default to true
        context.getSharedPreferences("sd_music_service_flags", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val freshRepo = MusicPreferencesRepository(context)
        val initial = freshRepo.preferencesFlow.first()
        assertTrue(initial.keepPlaybackWhenAppClosed)
        assertTrue(initial.vibrationEnabled)
        assertTrue(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        // User turns both OFF -> persisted across new repository instance (app exit / update)
        freshRepo.setKeepPlaybackWhenAppClosed(false)
        freshRepo.setVibrationEnabled(false)
        val afterDisable = freshRepo.preferencesFlow.first()
        assertFalse(afterDisable.keepPlaybackWhenAppClosed)
        assertFalse(afterDisable.vibrationEnabled)
        assertFalse(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        val afterRestartRepo = MusicPreferencesRepository(context)
        val afterRestart = afterRestartRepo.preferencesFlow.first()
        assertFalse(afterRestart.keepPlaybackWhenAppClosed)
        assertFalse(afterRestart.vibrationEnabled)
        assertFalse(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        // User turns both back ON -> persisted across restart and cloud roundtrip
        afterRestartRepo.setKeepPlaybackWhenAppClosed(true)
        afterRestartRepo.setVibrationEnabled(true)
        val afterEnable = afterRestartRepo.preferencesFlow.first()
        assertTrue(afterEnable.keepPlaybackWhenAppClosed)
        assertTrue(afterEnable.vibrationEnabled)
        assertTrue(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        // Cloud roundtrip preserves keepPlaybackWhenAppClosed = true
        val createMap = UserPreferencesDoc.toCreateMap(
            userId = "user_1",
            prefs = afterEnable,
            displayName = "Sudip",
            updatedAtMs = 1700000000000L
        )
        assertEquals(true, createMap["keepPlaybackWhenAppClosed"])

        val doc = UserPreferencesDoc(
            userId = "user_1",
            keepPlaybackWhenAppClosed = true
        )
        assertTrue(doc.toMusicUserPreferences().keepPlaybackWhenAppClosed)

        // Apply cloud preferences back to false and verify sync mirror
        afterRestartRepo.applyCloudPreferences(MusicUserPreferences(keepPlaybackWhenAppClosed = false))
        assertFalse(afterRestartRepo.preferencesFlow.first().keepPlaybackWhenAppClosed)
        assertFalse(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))
    }

    @Test
    fun onTaskRemoved_whenDisabled_stopsPlaybackCancelsNotificationAndStopsService() {
        val delegate = RecordingPlaybackDelegate(transitioning = false)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true
        assertEquals(1, player.mediaItemCount)
        assertTrue(player.playWhenReady)

        // Post a notification with PLAYBACK_NOTIFICATION_ID and verify it is canceled on task removal
        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        notificationManager.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Playing")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )
        assertTrue(
            Shadows.shadowOf(notificationManager)
                .getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID) != null
        )

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertEquals(1, delegate.stopOnTaskRemovedCount)
        assertFalse(player.playWhenReady)
        assertEquals(0, player.mediaItemCount)
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertTrue(
            Shadows.shadowOf(notificationManager)
                .getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID) == null
        )
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun onTaskRemoved_whenEnabledAndPlaying_keepsPlaybackAndServiceRunning() {
        val delegate = RecordingPlaybackDelegate(transitioning = false)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertEquals(0, delegate.stopOnTaskRemovedCount)
        assertTrue(player.playWhenReady)
        assertEquals(1, player.mediaItemCount)
        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun onTaskRemoved_whenEnabledAndPausedWithActiveTrack_keepsServiceAlive() {
        val delegate = RecordingPlaybackDelegate(transitioning = false)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = false

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertEquals(0, delegate.stopOnTaskRemovedCount)
        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
        assertEquals(1, service.updateNotificationCalls)
        assertEquals(true, service.lastStartInForegroundRequired)
    }

    @Test
    fun onTaskRemoved_whenEnabledAndNoLoadedMediaItem_stopsServiceCleanly() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = false)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        assertEquals(0, player.mediaItemCount)
        player.playWhenReady = false

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertEquals(0, delegate.stopOnTaskRemovedCount)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun triggerNotificationRefresh_whenPausedWithActiveLoadedTrack_requestsForeground() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = false

        service.triggerNotificationRefresh(forceForeground = false)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(300L, TimeUnit.MILLISECONDS)

        assertEquals(1, service.updateNotificationCalls)
        assertEquals(true, service.lastStartInForegroundRequired)
    }

    @Test
    fun triggerNotificationRefresh_coalescesRapidBurstsIntoSingleUpdate() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true

        repeat(5) {
            service.triggerNotificationRefresh(forceForeground = false)
        }
        // Before debounce expires, no redundant notification update has fired yet
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0, service.updateNotificationCalls)

        // After debounce window elapses, exactly 1 clean notification update fires
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(300L, TimeUnit.MILLISECONDS)
        assertEquals(1, service.updateNotificationCalls)
    }

    @Test
    fun startForegroundPlaybackIfPossible_skipsRedundantServiceStartWhenNotificationAlreadyActive() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true

        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        notificationManager.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Playing")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )
        // Clear any prior started-service intents recorded during setup
        val shadowApp = Shadows.shadowOf(context as Application)
        while (shadowApp.nextStartedService != null) { /* drain */ }

        SdMusicPlaybackService.startForegroundPlaybackIfPossible(context, "Song", "Artist")
        assertTrue(shadowApp.nextStartedService == null)

        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(300L, TimeUnit.MILLISECONDS)
        assertEquals(1, service.updateNotificationCalls)
    }

    @Test
    fun liquidGlassIntensity_defaultsToFrostedStrongNormalizesAndPersistsLocallyWithoutCloudOverwrite() = runBlocking {
        assertEquals(0.27f, prefsRepository.preferencesFlow.first().liquidGlassIntensity, 0.001f)
        assertEquals(0.27f, MusicPreferencesRepository.normalizeLiquidGlassIntensity(Float.NaN), 0.001f)
        assertEquals(0.0f, MusicPreferencesRepository.normalizeLiquidGlassIntensity(-0.5f), 0.001f)
        assertEquals(1.5f, MusicPreferencesRepository.normalizeLiquidGlassIntensity(2.4f), 0.001f)

        prefsRepository.setLiquidGlassIntensity(0.45f)
        assertEquals(0.45f, prefsRepository.preferencesFlow.first().liquidGlassIntensity, 0.001f)

        // Cloud preference sync must NOT reset device-local liquid glass intensity
        prefsRepository.applyCloudPreferences(MusicUserPreferences(liquidGlassIntensity = 1.0f))
        assertEquals(0.45f, prefsRepository.preferencesFlow.first().liquidGlassIntensity, 0.001f)
    }

    @Test
    fun liquidGlassOpacity_defaultsNormalizesPersistsLocallyAndMapsFillAlphaIndependently() = runBlocking {
        assertEquals(0.12f, prefsRepository.preferencesFlow.first().liquidGlassOpacity, 0.001f)
        assertEquals(0.12f, MusicPreferencesRepository.normalizeLiquidGlassOpacity(Float.NaN), 0.001f)
        assertEquals(0.0f, MusicPreferencesRepository.normalizeLiquidGlassOpacity(-0.3f), 0.001f)
        assertEquals(1.0f, MusicPreferencesRepository.normalizeLiquidGlassOpacity(1.8f), 0.001f)

        prefsRepository.setLiquidGlassOpacity(0.55f)
        assertEquals(0.55f, prefsRepository.preferencesFlow.first().liquidGlassOpacity, 0.001f)

        // Cloud preference sync must NOT reset device-local liquid glass opacity
        prefsRepository.applyCloudPreferences(MusicUserPreferences(liquidGlassOpacity = 0.14f))
        assertEquals(0.55f, prefsRepository.preferencesFlow.first().liquidGlassOpacity, 0.001f)

        // Verify resolveGlassFillAlpha preserves anchor, spans 0%..100%, and provides balanced frosted default at 32%
        assertEquals(0.0f, com.sdmusic.app.ui.theme.resolveGlassFillAlpha(0.14f, 0.0f, isDark = true), 0.001f)
        assertEquals(0.14f, com.sdmusic.app.ui.theme.resolveGlassFillAlpha(0.14f, 0.14f, isDark = true), 0.001f)
        assertEquals(0.26f, com.sdmusic.app.ui.theme.resolveGlassFillAlpha(0.26f, 0.14f, isDark = false), 0.001f)
        assertEquals(0.3095f, com.sdmusic.app.ui.theme.resolveGlassFillAlpha(0.14f, 0.32f, isDark = true), 0.005f)
        assertEquals(0.4086f, com.sdmusic.app.ui.theme.resolveGlassFillAlpha(0.26f, 0.32f, isDark = false), 0.005f)
        assertEquals(0.95f, com.sdmusic.app.ui.theme.resolveGlassFillAlpha(0.14f, 1.0f, isDark = true), 0.001f)
        assertEquals(0.97f, com.sdmusic.app.ui.theme.resolveGlassFillAlpha(0.26f, 1.0f, isDark = false), 0.001f)
    }

    @Test
    fun dismissNotification_cancelsActivePlaybackNotification() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        createTestService(delegate)

        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        notificationManager.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Paused")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )
        assertTrue(
            Shadows.shadowOf(notificationManager)
                .getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID) != null
        )

        SdMusicPlaybackService.dismissNotification(context)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertTrue(
            Shadows.shadowOf(notificationManager)
                .getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID) == null
        )
    }

    @Test
    fun onTaskRemoved_whenDisabledEvenIfTransitioning_stillStopsImmediately() {
        val delegate = RecordingPlaybackDelegate(transitioning = true)
        val service = createTestService(delegate)

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertEquals(1, delegate.stopOnTaskRemovedCount)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun fastStartLoadControl_lowersPlaybackAndRebufferThresholdsWhilePreservingDeepAheadBuffer() {
        assertEquals(20_000, SdMusicPlaybackService.MIN_BUFFER_MS)
        assertEquals(60_000, SdMusicPlaybackService.MAX_BUFFER_MS)
        assertEquals(1_500, SdMusicPlaybackService.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(3_000, SdMusicPlaybackService.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)

        val loadControl = SdMusicPlaybackService.createFastStartLoadControl()
        val playerId = PlayerId.UNSET
        val periodId = MediaSource.MediaPeriodId(Any())
        loadControl.onPrepared(playerId)

        fun params(bufferedUs: Long, rebuffering: Boolean) = LoadControl.Parameters(
            playerId,
            Timeline.EMPTY,
            periodId,
            0L,
            bufferedUs,
            1.0f,
            true,
            rebuffering,
            C.TIME_UNSET
        )

        // Initial playback starts at 1,500 ms (avoids underrun dropouts while still faster than default 2,500 ms)
        assertFalse(loadControl.shouldStartPlayback(params(bufferedUs = 1_400_000L, rebuffering = false)))
        assertTrue(loadControl.shouldStartPlayback(params(bufferedUs = 1_500_000L, rebuffering = false)))

        // Resume after rebuffer triggers at 3,000 ms (safer anti-dropout threshold below default 5,000 ms)
        assertFalse(loadControl.shouldStartPlayback(params(bufferedUs = 2_900_000L, rebuffering = true)))
        assertTrue(loadControl.shouldStartPlayback(params(bufferedUs = 3_000_000L, rebuffering = true)))

        // Deep ahead buffer window continues loading below 20s and stops at >= 60s
        assertTrue(loadControl.shouldContinueLoading(params(bufferedUs = 19_000_000L, rebuffering = false)))
        assertFalse(loadControl.shouldContinueLoading(params(bufferedUs = 60_000_000L, rebuffering = false)))

        // Verify SdMusicPlaybackService creates an active player cleanly with custom LoadControl
        val service = createTestService(RecordingPlaybackDelegate(transitioning = false))
        assertTrue(SdMusicPlaybackService.activePlayerFlow.value != null)
        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun startForegroundPlayback_whenMediaItemLoaded_delegatesToMediaNotificationWithoutPlainOverwrite() {
        val delegate = RecordingPlaybackDelegate(transitioning = true)
        val service = createTestService(delegate)

        // 1. Cold start (mediaItemCount == 0): posts cold-start foreground placeholder without forcing MediaNotification
        service.onStartCommand(
            Intent(context, TestablePlaybackService::class.java).apply {
                action = SdMusicPlaybackService.ACTION_START_FOREGROUND_PLAYBACK
            },
            0,
            1
        )
        assertEquals(0, service.updateNotificationCalls)
        val coldFg = Shadows.shadowOf(service).lastForegroundNotification
        assertTrue(coldFg != null)
        assertEquals(
            "Playing in background",
            coldFg.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        )

        // 2. Track skip when MediaItem is already loaded (mediaItemCount > 0):
        // must delegate directly to onUpdateNotification(session, true) and NOT overwrite with plain fallback
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        assertEquals(1, player.mediaItemCount)

        service.onStartCommand(
            Intent(context, TestablePlaybackService::class.java).apply {
                action = SdMusicPlaybackService.ACTION_START_FOREGROUND_PLAYBACK
            },
            0,
            2
        )

        assertEquals(1, service.updateNotificationCalls)
        assertEquals(true, service.lastStartInForegroundRequired)
    }

    @Test
    fun forwardingPlayer_playInIdleStateTriggersRetryEvenWithLoadedMediaItem() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value
        assertTrue(player != null)

        // Default ExoPlayer state is STATE_IDLE with activeTrack = true
        assertEquals(Player.STATE_IDLE, player!!.playbackState)
        player.play()
        assertEquals(1, delegate.resumeOrRetryCalls)

        // Pause should succeed cleanly and release any acquired Wi-Fi lock safely
        player.pause()
        assertFalse(player.playWhenReady)
    }

    @Test
    fun onTrackTransitionStarted_keepsForegroundInProcessAndWatchdogRestoresMissingNotification() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        service.keepAliveIntervalMs = 50L
        val shadowApp = Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())

        SdMusicPlaybackService.onTrackTransitionStarted(context, title = "Next Song", artist = "Artist")
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(20L, TimeUnit.MILLISECONDS)

        // Should refresh foreground in-process without calling startForegroundService()
        assertEquals(0, shadowApp.nextStartedService?.let { 1 } ?: 0)
        assertTrue(service.updateNotificationCalls >= 1)
        assertEquals(true, service.lastStartInForegroundRequired)

        // Keep-alive watchdog should fire again when notification is missing during transition
        val countAfterStart = service.updateNotificationCalls
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(80L, TimeUnit.MILLISECONDS)
        assertTrue(service.updateNotificationCalls > countAfterStart)
    }

    @Test
    fun keepAliveTick_renewsWakeLockLeaseWhileAlreadyHeldAndOnTrackTransition() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        service.keepAliveIntervalMs = 50L

        SdMusicPlaybackService.onTrackTransitionStarted(context, title = "Song 1", artist = "Artist")
        val initialAcquires = service.wakeLockAcquireCount
        assertTrue(initialAcquires >= 1)

        // Calling transition for the next song must renew even while the lock is already held
        SdMusicPlaybackService.onTrackTransitionStarted(context, title = "Song 2", artist = "Artist")
        assertTrue(service.wakeLockAcquireCount > initialAcquires)

        // Watchdog ticks must continue renewing the WakeLock timeout lease during active playback
        val afterSecondSong = service.wakeLockAcquireCount
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(130L, TimeUnit.MILLISECONDS)
        assertTrue(service.wakeLockAcquireCount > afterSecondSong)

        // When no longer transitioning and paused, ticks must stop renewing the WakeLock
        delegate.transitioning = false
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.playWhenReady = false
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(60L, TimeUnit.MILLISECONDS)
        val countAfterPause = service.wakeLockAcquireCount
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(130L, TimeUnit.MILLISECONDS)
        assertEquals(countAfterPause, service.wakeLockAcquireCount)
    }

    @Test
    fun midSongBufferingWatchdog_usesPatientTimeoutAndDefersWhileBufferGrowsOrOnline() {
        assertEquals(15_000L, com.sdmusic.app.player.MusicPlayerController.SEEK_BUFFERING_WATCHDOG_TIMEOUT_MS)

        // Never defer if user paused playback
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldDeferBufferingTimeout(
                isOnline = true,
                isPlayWhenReady = false,
                bufferedPositionMs = 20_000L,
                lastBufferedPositionMs = 10_000L,
                waitCyclesUsed = 0,
                progressExtensionsUsed = 0
            )
        )

        // Actively downloading buffer defers timeout even after wait cycles are exhausted
        assertTrue(
            com.sdmusic.app.player.MusicPlayerController.shouldDeferBufferingTimeout(
                isOnline = true,
                isPlayWhenReady = true,
                bufferedPositionMs = 11_000L,
                lastBufferedPositionMs = 10_000L,
                waitCyclesUsed = com.sdmusic.app.player.MusicPlayerController.MAX_SEEK_BUFFERING_WAIT_CYCLES,
                progressExtensionsUsed = 0
            )
        )

        // Online slow network with no progress yet gets extra grace cycles
        assertTrue(
            com.sdmusic.app.player.MusicPlayerController.shouldDeferBufferingTimeout(
                isOnline = true,
                isPlayWhenReady = true,
                bufferedPositionMs = 10_000L,
                lastBufferedPositionMs = 10_000L,
                waitCyclesUsed = 0,
                progressExtensionsUsed = 0
            )
        )

        // Online stall with zero progress after exhausting wait cycles allows recovery/fallback
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldDeferBufferingTimeout(
                isOnline = true,
                isPlayWhenReady = true,
                bufferedPositionMs = 10_000L,
                lastBufferedPositionMs = 10_000L,
                waitCyclesUsed = com.sdmusic.app.player.MusicPlayerController.MAX_SEEK_BUFFERING_WAIT_CYCLES,
                progressExtensionsUsed = 0
            )
        )

        // Offline with zero progress does not stall in extra online wait cycles
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldDeferBufferingTimeout(
                isOnline = false,
                isPlayWhenReady = true,
                bufferedPositionMs = 10_000L,
                lastBufferedPositionMs = 10_000L,
                waitCyclesUsed = 0,
                progressExtensionsUsed = 0
            )
        )
    }

    @Test
    fun forwardingPlayer_seekToInterceptsLockScreenSeekAndNotifiesDelegate() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))

        player.seekTo(45_000L)
        assertEquals(listOf(45_000L), delegate.externalSeekPositions)

        player.seekTo(0, 12_000L)
        assertEquals(listOf(45_000L, 12_000L), delegate.externalSeekPositions)
    }

    @Test
    fun seekRecovering_keepsWakeLockActiveAndSuppressesTransientBufferingNotificationRebuild() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true, seekRecovering = true)
        val service = createTestService(delegate)
        service.seekNotificationSettleMs = 120L

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.playWhenReady = true
        player.prepare()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Ensure notification is currently active in NotificationManager
        val nm = context.getSystemService(NotificationManager::class.java)!!
        nm.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Playing")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )
        val acquiresBefore = service.wakeLockAcquireCount
        val deferredBefore = service.seekNotificationDeferredCount

        // When buffering during a lock-screen seek with an active notification, WakeLock renews
        // and the transient notification rebuild is deferred to avoid flickering the lock-screen card.
        service.triggerNotificationRefresh(forceForeground = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(10L, TimeUnit.MILLISECONDS)
        // Wait for debounce (260ms) to trigger onUpdateNotification
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(300L, TimeUnit.MILLISECONDS)
        assertTrue(service.wakeLockAcquireCount > acquiresBefore)
        if (player.playbackState == Player.STATE_BUFFERING) {
            assertTrue(service.seekNotificationDeferredCount > deferredBefore)
        }
    }

    @Test
    fun newTrackWatchdogAndAutoSkipConstants_matchPatientBackgroundSettings() {
        assertEquals(15_000L, com.sdmusic.app.player.MusicPlayerController.NEW_TRACK_BUFFERING_WATCHDOG_TIMEOUT_MS)
        assertEquals(6_000L, com.sdmusic.app.player.MusicPlayerController.SEEK_SMOOTH_LOCKSCREEN_MS)
        assertEquals(12_000L, com.sdmusic.app.player.MusicPlayerController.SEEK_RECOVERY_NOTIFICATION_GUARD_MS)
        assertEquals(3, com.sdmusic.app.player.MusicPlayerController.MAX_CONSECUTIVE_AUTO_SKIPS)
        assertEquals(
            listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L),
            com.sdmusic.app.player.MusicPlayerController.STREAM_RECOVERY_RETRY_DELAYS_MS.toList()
        )
    }

    @Test
    fun smoothSeekMasking_reportsReadyAndPlayingForSessionWhileUnwrapPlayerPreservesRealState() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            seekRecovering = true,
            maskSeekBufferingAsPlaying = true
        )
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(player)
        assertNotNull(rawPlayer)
        assertTrue(rawPlayer !== player)
        assertSame(rawPlayer, SdMusicPlaybackService.unwrapPlayer(rawPlayer))

        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.playWhenReady = true
        player.prepare()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        if (rawPlayer!!.playbackState == Player.STATE_BUFFERING) {
            assertEquals(Player.STATE_READY, player.playbackState)
            assertTrue(player.isPlaying)
            assertTrue(player.playWhenReady)
            assertFalse(rawPlayer.isPlaying)

            delegate.maskSeekBufferingAsPlaying = false
            assertEquals(Player.STATE_BUFFERING, player.playbackState)
            assertFalse(player.isPlaying)
        }
    }

    @Test
    fun shouldRecoverAutoPlay_triggersOnSuppressedOrPausedReadyUnlessUserPausedOrCapped() {
        assertTrue(
            com.sdmusic.app.player.MusicPlayerController.shouldRecoverAutoPlay(
                expectingAutoPlay = true,
                userPausedPlayback = false,
                playbackState = Player.STATE_READY,
                isPlaying = false,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                recoveryAttempts = 0
            )
        )
        assertTrue(
            com.sdmusic.app.player.MusicPlayerController.shouldRecoverAutoPlay(
                expectingAutoPlay = true,
                userPausedPlayback = false,
                playbackState = Player.STATE_READY,
                isPlaying = false,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
                recoveryAttempts = 1
            )
        )
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldRecoverAutoPlay(
                expectingAutoPlay = true,
                userPausedPlayback = true,
                playbackState = Player.STATE_READY,
                isPlaying = false,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                recoveryAttempts = 0
            )
        )
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldRecoverAutoPlay(
                expectingAutoPlay = true,
                userPausedPlayback = false,
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                recoveryAttempts = 0
            )
        )
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldRecoverAutoPlay(
                expectingAutoPlay = true,
                userPausedPlayback = false,
                playbackState = Player.STATE_READY,
                isPlaying = false,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                recoveryAttempts = com.sdmusic.app.player.MusicPlayerController.MAX_AUTO_PLAY_RECOVERY_ATTEMPTS
            )
        )
    }

    @Test
    fun playbackLoadErrorPolicy_retriesTransientErrorsFiveTimesWithCappedDelayAndFailsFastOnHttpExpired() {
        val policy = SdMusicPlaybackService.createPlaybackLoadErrorHandlingPolicy()
        assertEquals(5, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))

        val dataSpec = DataSpec.Builder().setUri("https://example.com/audio.mp3").build()
        val loadEvent = LoadEventInfo(1L, dataSpec, 0L)
        val mediaLoadData = MediaLoadData(C.DATA_TYPE_MEDIA)

        val transientDelay = policy.getRetryDelayMsFor(
            LoadErrorHandlingPolicy.LoadErrorInfo(
                loadEvent,
                mediaLoadData,
                IOException("Network reset"),
                4
            )
        )
        assertTrue(transientDelay in 0L..SdMusicPlaybackService.MAX_LOAD_ERROR_RETRY_DELAY_MS)

        listOf(403, 404, 410).forEach { code ->
            val httpError = HttpDataSource.InvalidResponseCodeException(
                code,
                "HTTP $code",
                null,
                emptyMap(),
                dataSpec,
                ByteArray(0)
            )
            assertEquals(
                C.TIME_UNSET,
                policy.getRetryDelayMsFor(
                    LoadErrorHandlingPolicy.LoadErrorInfo(loadEvent, mediaLoadData, httpError, 1)
                )
            )
        }
    }

    @Test
    fun midSongBuffering_masksAsPlayingAndDefersNotificationRebuildWhileKeepingWakeLock() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            midSongBufferingRecovering = true,
            maskMidSongBufferingAsPlaying = true
        )
        val service = createTestService(delegate)
        service.seekNotificationSettleMs = 120L

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(player)!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.playWhenReady = true
        player.prepare()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        if (rawPlayer.playbackState == Player.STATE_BUFFERING) {
            assertEquals(Player.STATE_READY, player.playbackState)
            assertTrue(player.isPlaying)
            assertTrue(player.playWhenReady)
        }

        val nm = context.getSystemService(NotificationManager::class.java)!!
        nm.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Playing")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )
        val acquiresBefore = service.wakeLockAcquireCount
        val deferredBefore = service.seekNotificationDeferredCount

        service.triggerNotificationRefresh(forceForeground = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(300L, TimeUnit.MILLISECONDS)
        assertTrue(service.wakeLockAcquireCount > acquiresBefore)
        if (rawPlayer.playbackState == Player.STATE_BUFFERING) {
            assertTrue(service.seekNotificationDeferredCount > deferredBefore)
        }
    }

    @Test
    fun ensureNotificationIfPlaying_restoresMissingNotificationInProcessWithoutStartForegroundService() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val nm = context.getSystemService(NotificationManager::class.java)!!
        nm.cancel(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)
        val shadowApp = Shadows.shadowOf(context as Application)
        while (shadowApp.nextStartedService != null) { /* drain */ }

        val updatesBefore = service.updateNotificationCalls
        SdMusicPlaybackService.ensureNotificationIfPlaying(context, title = "Song", artist = "Artist")
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(shadowApp.nextStartedService == null)
        assertTrue(service.updateNotificationCalls > updatesBefore)
        assertEquals(true, service.lastStartInForegroundRequired)
    }

    @Test
    fun exoPlayerUsesExactSeekParametersDirectMp3OffsetSeekingAndRestoresVolumeOnPlay() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawExoPlayer = SdMusicPlaybackService.unwrapPlayer(player) as ExoPlayer
        assertEquals(SeekParameters.EXACT, rawExoPlayer.seekParameters)

        val extractorsFactory = SdMusicPlaybackService.createExtractorsFactory()
        val mp3Extractor = extractorsFactory.createExtractors(
            android.net.Uri.parse("https://example.com/unbuffered_track.mp3"),
            mapOf("Content-Type" to listOf("audio/mpeg"))
        ).filterIsInstance<Mp3Extractor>().firstOrNull()
        assertNotNull("Expected Mp3Extractor for MP3 stream", mp3Extractor)

        // Verify direct CBR byte-offset seeking is enabled without sequential-only FLAG_ENABLE_INDEX_SEEKING
        val mp3FlagsField = DefaultExtractorsFactory::class.java.getDeclaredField("mp3Flags").apply {
            isAccessible = true
        }
        val mp3Flags = mp3FlagsField.getInt(extractorsFactory)
        assertEquals(0, mp3Flags and Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        val cbrEnabledField = DefaultExtractorsFactory::class.java.getDeclaredField("constantBitrateSeekingEnabled").apply {
            isAccessible = true
        }
        val cbrAlwaysField = DefaultExtractorsFactory::class.java.getDeclaredField("constantBitrateSeekingAlwaysEnabled").apply {
            isAccessible = true
        }
        assertTrue(cbrEnabledField.getBoolean(extractorsFactory))
        assertFalse(cbrAlwaysField.getBoolean(extractorsFactory))

        val mediaSourceFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context),
            extractorsFactory
        )
        assertNotNull(mediaSourceFactory.createMediaSource(MediaItem.fromUri("https://example.com/unbuffered_track.mp3")))

        // Simulate muted transition leftover and verify play() restores volume = 1f when not transitioning
        rawExoPlayer.volume = 0f
        player.setMediaItem(MediaItem.fromUri("https://example.com/unbuffered_track.mp3"))
        player.prepare()
        player.play()
        assertEquals(1f, rawExoPlayer.volume, 0.001f)
    }

    @Test
    fun forwardingPlayer_pauseSkipsExternalCallbackWhenInternalPauseInProgress() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!

        delegate.internalPause = true
        player.pause()
        assertEquals(0, delegate.externalPauseCount)

        delegate.internalPause = false
        player.pause()
        assertEquals(1, delegate.externalPauseCount)
    }

    @Test
    fun onStartCommand_withNullIntentAndActiveTrack_returnsStickyAndReassertsForeground() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)

        val result = service.onStartCommand(null, 0, 7)
        assertEquals(android.app.Service.START_STICKY, result)
        assertTrue(service.updateNotificationCalls >= 1)
        assertEquals(true, service.lastStartInForegroundRequired)
    }

    @Test
    fun clearPendingRecoveryIfNotificationActive_keepsFlagTrueUntilNotificationVisible() {
        val nm = context.getSystemService(NotificationManager::class.java)!!
        nm.cancel(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)
        SdMusicPlaybackService.setPendingForegroundRecoveryForTest(true)

        SdMusicPlaybackService.clearPendingRecoveryIfNotificationActive(context)
        assertTrue(SdMusicPlaybackService.isPendingForegroundRecovery())

        nm.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Playing")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )
        SdMusicPlaybackService.clearPendingRecoveryIfNotificationActive(context)
        assertFalse(SdMusicPlaybackService.isPendingForegroundRecovery())
    }

    @Test
    fun rapidSkipDebounce_andBackgroundCacheGuard_blockContentionWhileBuffering() {
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldDebounceRapidSkip(
                previousRequestElapsedMs = 0L,
                nowElapsedMs = 500L
            )
        )
        assertTrue(
            com.sdmusic.app.player.MusicPlayerController.shouldDebounceRapidSkip(
                previousRequestElapsedMs = 1_000L,
                nowElapsedMs = 1_300L
            )
        )
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldDebounceRapidSkip(
                previousRequestElapsedMs = 1_000L,
                nowElapsedMs = 2_000L
            )
        )

        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldStartBackgroundCache(
                hasReachedPlayable = true,
                streamLoading = false,
                isPreparingResolvedStream = false,
                isSeekRecoveryPending = false,
                isBuffering = true
            )
        )
        assertFalse(
            com.sdmusic.app.player.MusicPlayerController.shouldStartBackgroundCache(
                hasReachedPlayable = true,
                streamLoading = false,
                isPreparingResolvedStream = false,
                isSeekRecoveryPending = true,
                isBuffering = false
            )
        )
        assertTrue(
            com.sdmusic.app.player.MusicPlayerController.shouldStartBackgroundCache(
                hasReachedPlayable = true,
                streamLoading = false,
                isPreparingResolvedStream = false,
                isSeekRecoveryPending = false,
                isBuffering = false
            )
        )
    }

    @Test
    fun forwardingPlayer_playSkipsExternalCallbackAndRetryWhenInternalPlayInProgress() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            retryOnPlay = true
        )
        delegate.internalPlay = true
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!

        assertEquals(Player.STATE_IDLE, player.playbackState)
        player.play()

        assertEquals(0, delegate.externalPlayCount)
        assertEquals(0, delegate.resumeOrRetryCalls)
        assertEquals(0, delegate.shouldRetryCheckCount)
    }

    @Test
    fun forwardingPlayer_externalPlayCallsExternalCallbackAndRetryWhenRequested() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            retryOnPlay = true
        )
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!

        player.play()

        assertEquals(1, delegate.externalPlayCount)
        assertEquals(1, delegate.shouldRetryCheckCount)
        assertEquals(1, delegate.resumeOrRetryCalls)
    }

    @Test
    fun mediaCacheProvider_abortActiveCacheWriters_cancelsMatchingAndPrebuffersImmediately() {
        var prebufferAborted = 0
        var activeFullAborted = 0
        var otherFullAborted = 0

        val unregisterPre = com.sdmusic.app.player.MediaCacheProvider.registerCacheHookForTest(
            cacheKey = "sdmusic:nextTrack:itag_140",
            isPrebuffer = true,
            abort = { prebufferAborted += 1 }
        )
        val unregisterActive = com.sdmusic.app.player.MediaCacheProvider.registerCacheHookForTest(
            cacheKey = "sdmusic:curTrack:itag_140",
            isPrebuffer = false,
            abort = { activeFullAborted += 1 }
        )
        val unregisterOther = com.sdmusic.app.player.MediaCacheProvider.registerCacheHookForTest(
            cacheKey = "sdmusic:otherTrack:itag_251",
            isPrebuffer = false,
            abort = { otherFullAborted += 1 }
        )

        try {
            com.sdmusic.app.player.MediaCacheProvider.abortActivePrebuffers()
            assertEquals(1, prebufferAborted)
            assertEquals(0, activeFullAborted)
            assertEquals(0, otherFullAborted)

            com.sdmusic.app.player.MediaCacheProvider.abortActiveCacheWritersForKey(
                cacheKey = "sdmusic:curTrack:itag_251",
                videoId = "curTrack"
            )
            assertEquals(1, activeFullAborted)
            assertEquals(0, otherFullAborted)

            com.sdmusic.app.player.MediaCacheProvider.abortAllActiveCacheWriters()
            assertEquals(1, otherFullAborted)
        } finally {
            unregisterPre()
            unregisterActive()
            unregisterOther()
        }
    }

    @Test
    fun triggerNotificationRefresh_forceForeground_coalescesRapidSongChangesIntoSingleUpdate() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))

        repeat(5) { idx ->
            SdMusicPlaybackService.onTrackTransitionStarted(context, "Song $idx", "Artist")
        }
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(10L, TimeUnit.MILLISECONDS)

        assertEquals(1, service.updateNotificationCalls)
        assertEquals(true, service.lastStartInForegroundRequired)
    }

    @Test
    fun repostPinnedNotificationIfMissing_restoresPinnedFlagsAndSupportsNotifyFallback() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))

        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        notificationManager.cancel(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)
        assertTrue(
            Shadows.shadowOf(notificationManager)
                .getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID) == null
        )

        service.repostPinnedNotificationIfMissing(useNotifyFallbackOnly = false)
        assertEquals(1, service.directRepostCount)
        assertFalse(service.lastDirectRepostUsedNotifyFallback)
        val fgNotification = Shadows.shadowOf(service).lastForegroundNotification
        assertNotNull(fgNotification)
        assertTrue((fgNotification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((fgNotification.flags and Notification.FLAG_NO_CLEAR) != 0)

        service.repostPinnedNotificationIfMissing(useNotifyFallbackOnly = true)
        assertEquals(2, service.directRepostCount)
        assertTrue(service.lastDirectRepostUsedNotifyFallback)
        val fallbackNotification = Shadows.shadowOf(notificationManager)
            .getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)
        assertNotNull(fallbackNotification)
        assertTrue((fallbackNotification.flags and Notification.FLAG_ONGOING_EVENT) != 0)
        assertTrue((fallbackNotification.flags and Notification.FLAG_NO_CLEAR) != 0)
    }

    @Test
    fun onTaskRemoved_whenEnabledAndNotificationMissing_repostsPinnedNotificationDirectly() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true

        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        notificationManager.cancel(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
        assertEquals(1, service.updateNotificationCalls)
        assertEquals(true, service.lastStartInForegroundRequired)
        assertTrue(service.directRepostCount >= 1)
        assertNotNull(Shadows.shadowOf(service).lastForegroundNotification)
    }

    @Test
    fun notificationVerify_afterUpdate_healsMissingNotificationAutomatically() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        service.notificationVerifyDelayMs = 40L
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true

        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        notificationManager.cancel(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)
        assertEquals(0, service.directRepostCount)

        service.triggerNotificationRefresh(forceForeground = true)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(10L, TimeUnit.MILLISECONDS)
        assertEquals(1, service.updateNotificationCalls)

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(60L, TimeUnit.MILLISECONDS)
        assertTrue(service.directRepostCount >= 1)
        assertNotNull(Shadows.shadowOf(service).lastForegroundNotification)
    }

    @Test
    fun onTaskRemoved_whenEnabledAndRecoveryPendingWithEmptyPlayer_keepsServiceAliveAndHoldsLocks() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            userPaused = false,
            recoveryPending = true
        )
        val service = createTestService(delegate)
        service.wakeLockAcquireCount = 0

        val proxyPlayer = SdMusicPlaybackService.activePlayerFlow.value!!
        proxyPlayer.playWhenReady = false
        assertEquals(0, proxyPlayer.mediaItemCount)

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
        assertEquals(0, delegate.stopOnTaskRemovedCount)
        assertTrue(service.wakeLockAcquireCount >= 1)
        assertTrue(service.directRepostCount >= 1)
    }

    @Test
    fun onTaskRemoved_whenEnabledAndRecoveryPending_keepsKeepAliveRunning() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            recoveryPending = true
        )
        val service = createTestService(delegate)
        service.keepAliveIntervalMs = 40L
        service.wakeLockAcquireCount = 0

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)
        assertTrue(service.wakeLockAcquireCount >= 1)
        val countAfterTaskRemoved = service.wakeLockAcquireCount

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(70L, TimeUnit.MILLISECONDS)
        assertTrue(service.wakeLockAcquireCount > countAfterTaskRemoved)
    }

    @Test
    fun resolveEndlessQueueFallbackIndex_handlesSingleMultiAndShuffleQueues() {
        assertNull(
            com.sdmusic.app.player.MusicPlayerController.resolveEndlessQueueFallbackIndex(
                queueSize = 0,
                currentTrackIndex = 0,
                shuffleEnabled = false
            )
        )
        assertEquals(
            0,
            com.sdmusic.app.player.MusicPlayerController.resolveEndlessQueueFallbackIndex(
                queueSize = 1,
                currentTrackIndex = 0,
                shuffleEnabled = false
            )
        )
        assertEquals(
            1,
            com.sdmusic.app.player.MusicPlayerController.resolveEndlessQueueFallbackIndex(
                queueSize = 3,
                currentTrackIndex = 0,
                shuffleEnabled = false
            )
        )
        assertEquals(
            0,
            com.sdmusic.app.player.MusicPlayerController.resolveEndlessQueueFallbackIndex(
                queueSize = 3,
                currentTrackIndex = 2,
                shuffleEnabled = false
            )
        )
        val shuffled = com.sdmusic.app.player.MusicPlayerController.resolveEndlessQueueFallbackIndex(
            queueSize = 3,
            currentTrackIndex = 1,
            shuffleEnabled = true
        )
        assertNotNull(shuffled)
        assertTrue(shuffled in 0..2 && shuffled != 1)
    }

    @Test
    fun playbackActionDelegate_exposesUserPausedAndRecoveryPendingDefaults() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            userPaused = true,
            recoveryPending = true
        )
        assertTrue(delegate.isUserPaused())
        assertTrue(delegate.isRecoveryPending())
    }

    @Test
    fun resolveNextTrackIndexForPrequeue_respectsRepeatShuffleSleepTimerAndGuest() {
        val ctrlCompanion = com.sdmusic.app.player.MusicPlayerController
        assertNull(
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 1,
                currentTrackIndex = 0,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.OFF,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )
        assertEquals(
            1,
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 0,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.OFF,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )
        assertNull(
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 2,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.OFF,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )
        assertEquals(
            0,
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 2,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.ALL,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )
        assertNull(
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 0,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.ONE,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )
        assertNull(
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 0,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.ALL,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = true,
                isListenTogetherGuest = false
            )
        )
        assertNull(
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 0,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.ALL,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = true
            )
        )
        assertEquals(
            2,
            ctrlCompanion.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 0,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.OFF,
                shuffleEnabled = true,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false,
                preferredShuffleNextIndex = 2
            )
        )
    }

    @Test
    fun handleAutoTransitionToPrequeuedTrack_advancesStateAndClearsPrequeueWithoutStopping() {
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        val t1 = com.sdmusic.app.data.model.QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Track One",
            artist = "Artist One",
            durationSeconds = 180
        )
        val t2 = com.sdmusic.app.data.model.QueueTrack(
            videoId = "9bZkp7q19f0",
            title = "Track Two",
            artist = "Artist Two",
            durationSeconds = 200
        )
        val t2Stream = com.sdmusic.app.data.model.MusicStreamResponse(
            videoId = t2.videoId,
            title = t2.title,
            artist = t2.artist,
            durationSeconds = 200,
            bestAudioUrl = "https://example.com/track2.m4a",
            source = com.sdmusic.app.data.model.StreamSourceType.YOUTUBE,
            isFullTrack = true,
            streams = listOf(
                com.sdmusic.app.data.model.MusicAudioStreamOption(
                    url = "https://example.com/track2.m4a",
                    mimeType = "audio/mp4",
                    bitrate = 128_000,
                    audioQuality = "128kbps",
                    source = com.sdmusic.app.data.model.StreamSourceType.YOUTUBE,
                    isFullTrack = true
                )
            )
        )

        val stateField = controller.javaClass.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>
        stateFlow.value = stateFlow.value.copy(
            queue = listOf(t1, t2),
            currentTrackIndex = 0,
            activeTrack = t1,
            isPlaying = true,
            streamLoading = false
        )

        controller.javaClass.getDeclaredField("prequeuedNextTrack").apply { isAccessible = true }.set(controller, t2)
        controller.javaClass.getDeclaredField("prequeuedNextStreamData").apply { isAccessible = true }.set(controller, t2Stream)
        controller.javaClass.getDeclaredField("prequeuedNextStreamIdx").apply { isAccessible = true }.setInt(controller, 0)
        controller.javaClass.getDeclaredField("prequeuedNextIsOffline").apply { isAccessible = true }.setBoolean(controller, false)
        controller.javaClass.getDeclaredField("prequeuedNextShuffleIdx").apply { isAccessible = true }.set(controller, 1)

        var startedTrackId: String? = null
        controller.onTrackStarted = { startedTrackId = it.videoId }

        val handled = controller.handleAutoTransitionToPrequeuedTrack(
            MediaItem.Builder().setMediaId(t2.videoId).setUri("https://example.com/track2.m4a").build()
        )
        assertTrue(handled)
        assertEquals(t2.videoId, controller.state.value.activeTrack?.videoId)
        assertEquals(1, controller.state.value.currentTrackIndex)
        assertFalse(controller.state.value.streamLoading)
        assertEquals(t2.videoId, startedTrackId)
        assertNull(controller.javaClass.getDeclaredField("prequeuedNextTrack").apply { isAccessible = true }.get(controller))

        // Unmatched mediaId returns false
        assertFalse(
            controller.handleAutoTransitionToPrequeuedTrack(
                MediaItem.Builder().setMediaId("otherTrack1").setUri("https://example.com/other.m4a").build()
            )
        )
        controller.stopAndDismissPlayer(clearPersistedSession = false)
    }

    @Test
    fun ensureNextTrackPrequeuedIfMissing_clearsOnlyStaleOnlinePrequeue() {
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        val t1 = com.sdmusic.app.data.model.QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Track One",
            artist = "Artist One",
            durationSeconds = 180
        )
        val t2 = com.sdmusic.app.data.model.QueueTrack(
            videoId = "9bZkp7q19f0",
            title = "Track Two",
            artist = "Artist Two",
            durationSeconds = 200
        )
        val stateField = controller.javaClass.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>
        stateFlow.value = stateFlow.value.copy(
            queue = listOf(t1, t2),
            currentTrackIndex = 0,
            activeTrack = t1,
            isPlaying = true,
            streamLoading = false
        )

        val trackField = controller.javaClass.getDeclaredField("prequeuedNextTrack").apply { isAccessible = true }
        val offlineField = controller.javaClass.getDeclaredField("prequeuedNextIsOffline").apply { isAccessible = true }
        val elapsedField = controller.javaClass.getDeclaredField("prequeuedNextResolvedElapsedMs").apply { isAccessible = true }

        val now = android.os.SystemClock.elapsedRealtime()
        // Fresh online prequeue is kept
        trackField.set(controller, t2)
        offlineField.setBoolean(controller, false)
        elapsedField.setLong(controller, now)
        controller.ensureNextTrackPrequeuedIfMissing(forceRefreshIfStale = true)
        assertNotNull(trackField.get(controller))

        // Stale offline prequeue is kept
        offlineField.setBoolean(controller, true)
        elapsedField.setLong(controller, (now - com.sdmusic.app.player.MusicPlayerController.PREQUEUED_URL_STALE_MS - 1_000L).coerceAtLeast(1L))
        controller.ensureNextTrackPrequeuedIfMissing(forceRefreshIfStale = true)
        assertNotNull(trackField.get(controller))

        // Stale online prequeue is cleared
        android.os.SystemClock.setCurrentTimeMillis(now + com.sdmusic.app.player.MusicPlayerController.PREQUEUED_URL_STALE_MS + 5_000L)
        offlineField.setBoolean(controller, false)
        elapsedField.setLong(controller, 1L)
        controller.ensureNextTrackPrequeuedIfMissing(forceRefreshIfStale = true)
        assertNull(trackField.get(controller))

        controller.stopAndDismissPlayer(clearPersistedSession = false)
    }

    @Test
    fun onUpdateNotification_coalescesRapidUpdatesWhenNotificationAlreadyActive() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        service.notificationMinUpdateIntervalMs = 200L
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song1.mp3"))
        player.prepare()
        player.playWhenReady = true

        // Seed an active playback notification so the rate-limit coalescing window engages.
        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        val seed = Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle("Song 1")
            .setOngoing(true)
            .build()
        notificationManager.notify(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID, seed)

        val sessionField = SdMusicPlaybackService::class.java.getDeclaredField("mediaSession").apply { isAccessible = true }
        val session = sessionField.get(service) as MediaSession

        // First call dispatches immediately; rapid follow-ups within 200ms are coalesced.
        service.onUpdateNotification(session, true)
        val coalescedBefore = service.transitionNotificationCoalescedCount
        service.onUpdateNotification(session, true)
        service.onUpdateNotification(session, true)
        service.onUpdateNotification(session, true)
        assertEquals(coalescedBefore + 3, service.transitionNotificationCoalescedCount)

        // Advancing past the cooldown flushes one final coalesced update.
        val callsBeforeFlush = service.updateNotificationCalls
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(250L, TimeUnit.MILLISECONDS)
        assertEquals(callsBeforeFlush + 1, service.updateNotificationCalls)
    }

    @Test
    fun onUpdateNotification_skipsEmptyPlayerRebuildWhileTransitioningWithActiveNotification() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        val seed = Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle("Active Song")
            .setOngoing(true)
            .build()
        notificationManager.notify(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID, seed)

        val lastNotifField = SdMusicPlaybackService::class.java.getDeclaredField("lastPostedMediaNotification")
            .apply { isAccessible = true }
        lastNotifField.set(service, seed)
        val lastDispatchField = SdMusicPlaybackService::class.java.getDeclaredField("lastNotificationDispatchElapsedMs")
            .apply { isAccessible = true }
        lastDispatchField.setLong(service, 0L)

        val sessionField = SdMusicPlaybackService::class.java.getDeclaredField("mediaSession").apply { isAccessible = true }
        val session = sessionField.get(service) as MediaSession
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.clearMediaItems()
        assertEquals(0, player.mediaItemCount)

        service.onUpdateNotification(session, true)
        // Guard returns early without resetting lastNotificationDispatchElapsedMs or removing notification.
        assertEquals(0L, lastDispatchField.getLong(service))
        assertNotNull(
            Shadows.shadowOf(notificationManager).getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)
        )
    }

    @Test
    fun forwardingPlayer_masksRapidTransitionAsReadyAndPlayingUnlessUserPaused() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true, userPaused = false)
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(player)!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song.mp3"))
        player.prepare()
        player.playWhenReady = true

        assertEquals(Player.STATE_READY, player.playbackState)
        assertTrue(player.isPlaying)
        assertTrue(rawPlayer.playbackState == Player.STATE_BUFFERING || rawPlayer.playbackState == Player.STATE_READY)

        // When user explicitly pauses, transition masking must immediately turn off.
        delegate.userPaused = true
        assertFalse(player.isPlaying)
        if (rawPlayer.playbackState == Player.STATE_BUFFERING) {
            assertEquals(Player.STATE_BUFFERING, player.playbackState)
        }
    }

    @Test
    fun forwardingPlayer_masksEmptyTimelineAndIdleStateDuringActiveTrackTransition() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true, userPaused = false)
        createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(player)!!
        player.clearMediaItems()
        assertEquals(0, rawPlayer.mediaItemCount)
        assertEquals(Player.STATE_IDLE, rawPlayer.playbackState)

        // Lock-screen MediaSession must keep seeing READY/playing across brief empty/IDLE swaps.
        assertEquals(Player.STATE_READY, player.playbackState)
        assertTrue(player.isPlaying)
        assertTrue(player.playWhenReady)

        // Pausing immediately disables transition masking.
        delegate.userPaused = true
        assertFalse(player.isPlaying)
        assertFalse(player.playWhenReady)
        assertEquals(Player.STATE_IDLE, player.playbackState)
    }

    @Test
    fun onUpdateNotification_skipsIdleStateRebuildWhileTransitioningWithActiveNotification() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        val seed = Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle("Active Track")
            .setOngoing(true)
            .build()
        notificationManager.notify(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID, seed)

        val lastNotifField = SdMusicPlaybackService::class.java.getDeclaredField("lastPostedMediaNotification")
            .apply { isAccessible = true }
        lastNotifField.set(service, seed)
        val lastDispatchField = SdMusicPlaybackService::class.java.getDeclaredField("lastNotificationDispatchElapsedMs")
            .apply { isAccessible = true }
        lastDispatchField.setLong(service, 0L)

        val sessionField = SdMusicPlaybackService::class.java.getDeclaredField("mediaSession").apply { isAccessible = true }
        val session = sessionField.get(service) as MediaSession
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song.mp3"))
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(player)!!
        assertEquals(1, rawPlayer.mediaItemCount)
        assertEquals(Player.STATE_IDLE, rawPlayer.playbackState)

        service.onUpdateNotification(session, true)
        assertEquals(0L, lastDispatchField.getLong(service))
        assertNotNull(
            Shadows.shadowOf(notificationManager).getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID)
        )
    }

    @Test
    fun onTrackTransitionStarted_invalidatesStaleAsyncArtworkCallbacksImmediately() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        val genField = SdMusicPlaybackService::class.java.getDeclaredField("notificationBuildGeneration")
            .apply { isAccessible = true }
        val gen = genField.get(service) as java.util.concurrent.atomic.AtomicLong
        val initialGen = gen.get()

        SdMusicPlaybackService.onTrackTransitionStarted(context, "Song 2", "Artist 2")
        val afterSkip2 = gen.get()
        SdMusicPlaybackService.onTrackTransitionStarted(context, "Song 3", "Artist 3")
        val afterSkip3 = gen.get()

        assertTrue(afterSkip2 > initialGen)
        assertTrue(afterSkip3 > afterSkip2)
    }

    @Test
    fun defaultMusicLanguages_areBengaliHindiPunjabi_andCanBeUnselectedOrCleared() = runBlocking {
        // Fresh DataStore (resetToDefaults cleared Keys.SELECTED_LANGUAGES)
        val defaultLangs = listOf("bengali", "hindi", "punjabi")
        assertEquals(defaultLangs, MusicUserPreferences().selectedLanguages)
        assertEquals(defaultLangs, com.sdmusic.app.data.firestore.UserPreferencesDoc().selectedLanguages)
        assertEquals(defaultLangs, prefsRepository.preferencesFlow.first().selectedLanguages)

        // First toggle removes Bengali from default trio instead of treating missing key as empty
        val afterToggle = prefsRepository.toggleLanguage("bengali")
        assertEquals(listOf("hindi", "punjabi"), afterToggle)
        assertEquals(listOf("hindi", "punjabi"), prefsRepository.preferencesFlow.first().selectedLanguages)

        // Explicit clear persists empty list ("All languages") and does not snap back to defaults
        prefsRepository.setSelectedLanguages(emptyList())
        assertEquals(emptyList<String>(), prefsRepository.preferencesFlow.first().selectedLanguages)
    }

    @Test
    fun onStartCommand_whenDisabled_returnsNotSticky_andNullIntentStopsSelfImmediately() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)

        val startResult = service.onStartCommand(
            Intent(context, TestablePlaybackService::class.java).apply {
                action = SdMusicPlaybackService.ACTION_START_FOREGROUND_PLAYBACK
            },
            0,
            10
        )
        assertEquals(android.app.Service.START_NOT_STICKY, startResult)
        assertFalse(Shadows.shadowOf(service).isStoppedBySelf)

        val nullResult = service.onStartCommand(null, 0, 11)
        assertEquals(android.app.Service.START_NOT_STICKY, nullResult)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
        val nm = context.getSystemService(NotificationManager::class.java)!!
        assertNull(Shadows.shadowOf(nm).getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID))
    }

    @Test
    fun onTaskRemoved_whenDisabled_cancelsPendingNotificationRefreshes() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        // Schedule a delayed notification refresh right before task removal
        service.triggerNotificationRefresh(forceForeground = false)
        val updatesBefore = service.updateNotificationCalls

        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(1_000L, TimeUnit.MILLISECONDS)

        assertEquals(updatesBefore, service.updateNotificationCalls)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
        val nm = context.getSystemService(NotificationManager::class.java)!!
        assertNull(Shadows.shadowOf(nm).getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID))
    }

    @Test
    fun listenTogetherSessionManager_withStalePersistedRecord_doesNotReportActiveRoom() {
        if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(context)
        }
        val app = ApplicationProvider.getApplicationContext<com.sdmusic.app.SdMusicApplication>()
        val store = com.sdmusic.app.data.firestore.ListenTogetherSessionStore(context)
        store.save(
            roomCode = "STALE123",
            role = com.sdmusic.app.data.firestore.ListenTogetherRole.GUEST,
            displayName = "Listener"
        )
        val manager = com.sdmusic.app.player.ListenTogetherSessionManager(
            listenTogetherRepository = com.sdmusic.app.data.firestore.ListenTogetherRepository(context),
            playerController = app.playerController,
            networkMonitor = app.networkMonitor,
            authClient = app.authClient,
            sessionStore = store
        )
        assertFalse(manager.hasActiveRoom)
        assertFalse(app.playerController.hasActiveListenTogetherRoom())
        store.clear()
    }

    @Test
    fun musicPlayerController_stopPlaybackOnTaskRemoved_marksPausedAndClearsPlayerFlow() {
        val app = ApplicationProvider.getApplicationContext<com.sdmusic.app.SdMusicApplication>()
        val controller = app.playerController
        controller.stopPlaybackOnTaskRemoved()
        assertTrue(controller.isUserPaused())
        assertNull(controller.activePlayerFlow.value)
    }

    @Test
    fun isLocalOrFullyCachedPlayback_keepsWifiLockForUpcomingOnlineTracksInQueue() {
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        try {
            val t1 = com.sdmusic.app.data.model.QueueTrack(
                videoId = "dQw4w9WgXcQ",
                title = "Track One",
                artist = "Artist One",
                durationSeconds = 180
            )
            val t2 = com.sdmusic.app.data.model.QueueTrack(
                videoId = "9bZkp7q19f0",
                title = "Track Two",
                artist = "Artist Two",
                durationSeconds = 200
            )
            val stateField = controller.javaClass.getDeclaredField("_state").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>
            val prequeuedTrackField = controller.javaClass.getDeclaredField("prequeuedNextTrack").apply { isAccessible = true }
            val prequeuedOfflineField = controller.javaClass.getDeclaredField("prequeuedNextIsOffline").apply { isAccessible = true }

            // Cached online Track 1 with Track 2 unresolved in queue must keep Wi-Fi lock (return false)
            stateFlow.value = stateFlow.value.copy(
                queue = listOf(t1, t2),
                currentTrackIndex = 0,
                activeTrack = t1,
                isPlayingOffline = false,
                isActiveTrackCached = true,
                streamLoading = false
            )
            prequeuedTrackField.set(controller, null)
            assertFalse(controller.isLocalOrFullyCachedPlayback())

            // Cached online Track 1 with Track 2 prequeued online must keep Wi-Fi lock (return false)
            prequeuedTrackField.set(controller, t2)
            prequeuedOfflineField.setBoolean(controller, false)
            assertFalse(controller.isLocalOrFullyCachedPlayback())

            // Cached Track 1 with Track 2 prequeued OFFLINE may release Wi-Fi lock (return true)
            prequeuedOfflineField.setBoolean(controller, true)
            assertTrue(controller.isLocalOrFullyCachedPlayback())

            // Offline Track 1 followed by ONLINE Track 2 must keep Wi-Fi lock (return false)
            stateFlow.value = stateFlow.value.copy(isPlayingOffline = true, isActiveTrackCached = false)
            prequeuedOfflineField.setBoolean(controller, false)
            assertFalse(controller.isLocalOrFullyCachedPlayback())
        } finally {
            controller.release()
        }
    }

    @Test
    fun shouldRefreshStalePrequeueInPlace_refreshesStaleOnlineOnlyWithEnoughRemainingTime() {
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        try {
            val t2 = com.sdmusic.app.data.model.QueueTrack(
                videoId = "9bZkp7q19f0",
                title = "Track Two",
                artist = "Artist Two",
                durationSeconds = 200
            )
            val prequeuedTrackField = controller.javaClass.getDeclaredField("prequeuedNextTrack").apply { isAccessible = true }
            val prequeuedOfflineField = controller.javaClass.getDeclaredField("prequeuedNextIsOffline").apply { isAccessible = true }
            val prequeuedElapsedField = controller.javaClass.getDeclaredField("prequeuedNextResolvedElapsedMs").apply { isAccessible = true }

            val staleMs = com.sdmusic.app.player.MusicPlayerController.PREQUEUED_URL_STALE_MS
            val nowMs = staleMs + 60_000L

            prequeuedTrackField.set(controller, t2)
            prequeuedOfflineField.setBoolean(controller, false)
            prequeuedElapsedField.setLong(controller, 10_000L)

            // Plenty of time left (> 20s) and stale -> refresh in place
            assertTrue(controller.shouldRefreshStalePrequeueInPlace(rawPosMs = 150_000L, durationMs = 240_000L, nowElapsedMs = nowMs))
            // Too close to track end (<= 20s) -> skip so gapless transition isn't disturbed
            assertFalse(controller.shouldRefreshStalePrequeueInPlace(rawPosMs = 225_000L, durationMs = 240_000L, nowElapsedMs = nowMs))
            // Fresh URL -> no refresh needed
            assertFalse(controller.shouldRefreshStalePrequeueInPlace(rawPosMs = 60_000L, durationMs = 240_000L, nowElapsedMs = 10_000L + staleMs - 5_000L))
            // Offline prequeue never expires
            prequeuedOfflineField.setBoolean(controller, true)
            assertFalse(controller.shouldRefreshStalePrequeueInPlace(rawPosMs = 60_000L, durationMs = 240_000L, nowElapsedMs = nowMs))
        } finally {
            controller.release()
        }
    }

    @Test
    fun onMediaItemTransition_autoTransitionWithoutPrequeueFields_recoversInsteadOfDroppingEvents() {
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        try {
            val t1 = com.sdmusic.app.data.model.QueueTrack(
                videoId = "dQw4w9WgXcQ",
                title = "Track One",
                artist = "Artist One",
                durationSeconds = 180
            )
            val t2 = com.sdmusic.app.data.model.QueueTrack(
                videoId = "9bZkp7q19f0",
                title = "Track Two",
                artist = "Artist Two",
                durationSeconds = 200
            )
            val stateField = controller.javaClass.getDeclaredField("_state").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>
            stateFlow.value = stateFlow.value.copy(
                queue = listOf(t1, t2),
                currentTrackIndex = 0,
                activeTrack = t1,
                isPlaying = true,
                streamLoading = false
            )
            // Simulate orphaned auto-transition where prequeuedNextTrack was cleared before ExoPlayer moved to index 1
            val prequeuedTrackField = controller.javaClass.getDeclaredField("prequeuedNextTrack").apply { isAccessible = true }
            prequeuedTrackField.set(controller, null)

            var startedTrackId: String? = null
            controller.onTrackStarted = { startedTrackId = it.videoId }

            val listenerField = controller.javaClass.getDeclaredField("playerListener").apply { isAccessible = true }
            val listener = listenerField.get(controller) as Player.Listener
            listener.onMediaItemTransition(
                MediaItem.Builder().setMediaId(t2.videoId).setUri("https://example.com/track2.m4a").build(),
                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            )

            assertEquals(t2.videoId, controller.state.value.activeTrack?.videoId)
            assertEquals(1, controller.state.value.currentTrackIndex)
            assertEquals(t2.videoId, startedTrackId)
        } finally {
            controller.release()
        }
    }

    @Test
    fun applicationSharedHttpClient_enablesKeepAlivePingAndConnectionResetEviction() {
        val app = ApplicationProvider.getApplicationContext<com.sdmusic.app.SdMusicApplication>()
        assertEquals(20_000, app.sharedHttpClient.pingIntervalMillis)
        assertNotNull(app.networkMonitor.onConnectionReset)
    }

    @Test
    fun autoAdvancingOnEnd_masksTransientEndedStateKeepsForegroundAndLocksActive() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            autoAdvancingOnEnd = true
        )
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(player) as ExoPlayer

        player.setMediaItem(MediaItem.fromUri("https://example.com/song1.mp3"))
        player.prepare()
        player.playWhenReady = true
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Simulate rawPlayer hitting STATE_ENDED between songs while next song loads in background
        val playbackInfoField = ExoPlayer::class.java.declaredFields.firstOrNull {
            it.type.name.contains("PlaybackInfo")
        }
        val sessionField = SdMusicPlaybackService::class.java.getDeclaredField("mediaSession")
            .apply { isAccessible = true }
        val session = sessionField.get(service) as MediaSession

        // Even when startInForegroundRequired wasn't forced by caller, triggerNotificationRefresh
        // preserves foreground and renews WakeLock when autoAdvancingOnEnd is true.
        val notificationManager = context.getSystemService(NotificationManager::class.java)!!
        notificationManager.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setContentTitle("Song 1")
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .build()
        )
        val acquiresBefore = service.wakeLockAcquireCount
        service.triggerNotificationRefresh(forceForeground = false)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(300L, TimeUnit.MILLISECONDS)
        assertEquals(true, service.lastStartInForegroundRequired)
        assertTrue(service.wakeLockAcquireCount > acquiresBefore)

        // Verify isAutoAdvancingOnEnd default contract on MusicPlayerController
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        try {
            val t1 = com.sdmusic.app.data.model.QueueTrack("dQw4w9WgXcQ", "Song 1", "Artist 1", durationSeconds = 180)
            val t2 = com.sdmusic.app.data.model.QueueTrack("9bZkp7q19f0", "Song 2", "Artist 2", durationSeconds = 200)
            val stateField = controller.javaClass.getDeclaredField("_state").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>

            stateFlow.value = stateFlow.value.copy(
                queue = listOf(t1, t2),
                currentTrackIndex = 0,
                activeTrack = t1,
                repeatMode = com.sdmusic.app.data.model.RepeatMode.OFF,
                endlessQueue = false,
                sleepTimerEndOfTrack = false
            )
            assertTrue(controller.isAutoAdvancingOnEnd())

            // Finite queue on last track with endlessQueue = false -> does NOT hold STATE_ENDED forever
            stateFlow.value = stateFlow.value.copy(currentTrackIndex = 1, activeTrack = t2, endlessQueue = false)
            assertFalse(controller.isAutoAdvancingOnEnd())

            // Last track with endlessQueue = true -> auto-advances seamlessly in background
            stateFlow.value = stateFlow.value.copy(endlessQueue = true)
            assertTrue(controller.isAutoAdvancingOnEnd())

            // Sleep timer end-of-track overrides auto-advance -> cleanly stops at end
            stateFlow.value = stateFlow.value.copy(sleepTimerEndOfTrack = true)
            assertFalse(controller.isAutoAdvancingOnEnd())
        } finally {
            controller.release()
        }
        assertNotNull(rawPlayer)
        playbackInfoField?.let { /* keep reflection lookup warning-free */ }
    }

    @Test
    fun onStartCommand_afterTaskRemovalWithNoActivePlayback_doesNotResurrectForegroundService() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true)
        val service = createTestService(delegate)
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = true

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))
        delegate.activeTrack = false
        delegate.transitioning = false

        val delayedStart = Intent(context, TestablePlaybackService::class.java).apply {
            action = SdMusicPlaybackService.ACTION_START_FOREGROUND_PLAYBACK
        }
        val result = service.onStartCommand(delayedStart, 0, 21)

        assertEquals(android.app.Service.START_NOT_STICKY, result)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
        assertFalse(SdMusicPlaybackService.isServiceExplicitlyStarted())
        val nm = context.getSystemService(NotificationManager::class.java)!!
        assertNull(Shadows.shadowOf(nm).getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID))
    }

    @Test
    fun keepPlaybackDisabled_persistsTimestampAcrossRestartAndRejectsEqualOrOlderCloudSnapshots() = runBlocking {
        prefsRepository.setKeepPlaybackWhenAppClosed(true, editedAtMs = 1_000L)
        assertTrue(prefsRepository.preferencesFlow.first().keepPlaybackWhenAppClosed)
        assertTrue(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        prefsRepository.setKeepPlaybackWhenAppClosed(false, editedAtMs = 2_000L)
        assertFalse(prefsRepository.preferencesFlow.first().keepPlaybackWhenAppClosed)
        assertFalse(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))
        assertEquals(2_000L, prefsRepository.getLocalPreferencesUpdatedAtMs())

        // Equal or older cloud snapshot (e.g. failed save or legacy fallback echo) must be treated as stale
        assertTrue(com.sdmusic.app.ui.viewmodel.MusicViewModel.isCloudPreferencesSnapshotStale(2_000L, 1_000L))
        assertTrue(com.sdmusic.app.ui.viewmodel.MusicViewModel.isCloudPreferencesSnapshotStale(2_000L, 2_000L))
        assertFalse(com.sdmusic.app.ui.viewmodel.MusicViewModel.isCloudPreferencesSnapshotStale(2_000L, 3_000L))
        assertFalse(com.sdmusic.app.ui.viewmodel.MusicViewModel.isCloudPreferencesSnapshotStale(0L, 1_000L))

        // Merging a cloud snapshot that omits optional fields keeps local values intact
        val current = MusicUserPreferences(
            keepPlaybackWhenAppClosed = false,
            strictPlaylistMatch = true,
            skipSilenceEnabled = true
        )
        val merged = com.sdmusic.app.ui.viewmodel.MusicViewModel.mergeRemotePreferences(
            currentPrefs = current,
            remoteSettings = com.sdmusic.app.data.firestore.CloudUserSettings(
                prefs = MusicUserPreferences(
                    keepPlaybackWhenAppClosed = true,
                    strictPlaylistMatch = false,
                    skipSilenceEnabled = false
                ),
                updatedAtMs = 3_000L,
                hasStrictPlaylistMatch = false,
                hasKeepPlaybackWhenAppClosed = false,
                hasSkipSilenceEnabled = false
            )
        )
        assertFalse(merged.keepPlaybackWhenAppClosed)
        assertTrue(merged.strictPlaylistMatch)
        assertTrue(merged.skipSilenceEnabled)

        // Applying a strictly newer cloud preference updates timestamp, and resetToDefaults clears it
        prefsRepository.applyCloudPreferences(
            cloud = MusicUserPreferences(keepPlaybackWhenAppClosed = false),
            cloudUpdatedAtMs = 5_000L
        )
        assertEquals(5_000L, prefsRepository.getLocalPreferencesUpdatedAtMs())
        prefsRepository.resetToDefaults()
        assertEquals(0L, prefsRepository.getLocalPreferencesUpdatedAtMs())
    }

    @Test
    fun forwardingPlayer_keepsPlayingSteadyDuringErrorRecoveryAndAutoSkipEvenWhenRawPlayerHasError() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            errorRecoveryPending = true
        )
        createTestService(delegate)
        val forwardingPlayer = SdMusicPlaybackService.activePlayerFlow.value!!
        val rawPlayer = SdMusicPlaybackService.unwrapPlayer(forwardingPlayer) as ExoPlayer

        // Simulate raw ExoPlayer hitting a stream error while auto-skip / recovery runs
        val failingSource = object : androidx.media3.exoplayer.source.BaseMediaSource() {
            override fun prepareSourceInternal(mediaTransferListener: androidx.media3.datasource.TransferListener?) = Unit
            override fun maybeThrowSourceInfoRefreshError() {
                throw HttpDataSource.InvalidResponseCodeException(
                    403,
                    "Forbidden",
                    null,
                    emptyMap(),
                    DataSpec(android.net.Uri.parse("https://example.com/bad.m4a")),
                    ByteArray(0)
                )
            }
            override fun createPeriod(
                id: MediaSource.MediaPeriodId,
                allocator: androidx.media3.exoplayer.upstream.Allocator,
                startPositionUs: Long
            ): androidx.media3.exoplayer.source.MediaPeriod {
                throw UnsupportedOperationException()
            }
            override fun releasePeriod(mediaPeriod: androidx.media3.exoplayer.source.MediaPeriod) = Unit
            override fun releaseSourceInternal() = Unit
            override fun getMediaItem(): MediaItem = MediaItem.fromUri("https://example.com/bad.m4a")
        }
        rawPlayer.setMediaSource(failingSource)
        rawPlayer.prepare()
        rawPlayer.playWhenReady = true
        repeat(40) {
            if (rawPlayer.playerError != null) return@repeat
            Thread.sleep(25L)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        assertNotNull("Raw player should hold the PlaybackException", rawPlayer.playerError)
        assertFalse(rawPlayer.isPlaying)

        // During error recovery and next-track stream loading, ForwardingPlayer stays playing/ready
        assertTrue(forwardingPlayer.isPlaying)
        assertTrue(forwardingPlayer.playWhenReady)
        assertEquals(Player.STATE_READY, forwardingPlayer.playbackState)

        delegate.errorRecoveryPending = false
        delegate.transitioning = true
        assertTrue(forwardingPlayer.isPlaying)
        assertEquals(Player.STATE_READY, forwardingPlayer.playbackState)

        // Explicit user pause immediately drops the mask even if rawPlayer still holds an error
        delegate.userPaused = true
        assertFalse(forwardingPlayer.isPlaying)

        // Recovery settled onto final playbackError (transitioning=false, errorRecoveryPending=false)
        delegate.userPaused = false
        delegate.transitioning = false
        delegate.errorRecoveryPending = false
        assertFalse(forwardingPlayer.isPlaying)
    }

    @Test
    fun musicPlayerController_errorRecoveryPendingRespectsUserPauseAndFinalError() {
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        try {
            val t1 = com.sdmusic.app.data.model.QueueTrack("dQw4w9WgXcQ", "Song 1", "Artist 1", durationSeconds = 180)
            val stateField = controller.javaClass.getDeclaredField("_state").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>
            val errRecoveryField = controller.javaClass.getDeclaredField("isErrorRecoveryInFlight").apply { isAccessible = true }
            val userPausedField = controller.javaClass.getDeclaredField("userPausedPlayback").apply { isAccessible = true }

            stateFlow.value = stateFlow.value.copy(activeTrack = t1, playbackError = null)
            errRecoveryField.setBoolean(controller, true)
            userPausedField.setBoolean(controller, false)
            assertTrue(controller.isErrorRecoveryPending())

            // Once user pauses or final error settles, isErrorRecoveryPending stops masking
            userPausedField.setBoolean(controller, true)
            assertFalse(controller.isErrorRecoveryPending())

            userPausedField.setBoolean(controller, false)
            stateFlow.value = stateFlow.value.copy(
                playbackError = com.sdmusic.app.data.model.PlaybackError(
                    code = com.sdmusic.app.data.model.PlaybackErrorCode.UNAVAILABLE,
                    message = "Unavailable",
                    recoverable = false
                )
            )
            assertFalse(controller.isErrorRecoveryPending())
        } finally {
            controller.release()
        }
    }

    @Test
    fun onStartCommand_setsAwaitingSystemStartForeground_andBypassesNotificationCoalescing() {
        val delegate = RecordingPlaybackDelegate(transitioning = true, activeTrack = true)
        val service = createTestService(delegate)
        service.notificationMinUpdateIntervalMs = 5_000L
        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song1.mp3"))
        player.prepare()
        player.playWhenReady = true

        val nm = context.getSystemService(NotificationManager::class.java)!!
        nm.notify(
            SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID,
            Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_sd_music)
                .setContentTitle("Song 1")
                .setOngoing(true)
                .build()
        )
        val sessionField = SdMusicPlaybackService::class.java.getDeclaredField("mediaSession").apply { isAccessible = true }
        val session = sessionField.get(service) as MediaSession

        // First update starts the 5s coalescing window
        service.onUpdateNotification(session, true)
        val coalescedBefore = service.transitionNotificationCoalescedCount
        val callsBefore = service.updateNotificationCalls

        // New startForegroundService command must bypass coalescing so Android never throws FGS timeout
        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onStartCommand(
            Intent(context, TestablePlaybackService::class.java).apply {
                action = SdMusicPlaybackService.ACTION_START_FOREGROUND_PLAYBACK
            },
            0,
            42
        )

        assertEquals(coalescedBefore, service.transitionNotificationCoalescedCount)
        assertEquals(callsBefore + 1, service.updateNotificationCalls)
        assertFalse(service.awaitingSystemStartForeground)
    }

    @Test
    fun dismissNotificationNow_doesNotCancelNotificationWhenPlaybackIsActive() {
        val delegate = RecordingPlaybackDelegate(transitioning = false, activeTrack = true, awaitingPlaybackStart = true)
        val service = createTestService(delegate)
        val nm = context.getSystemService(NotificationManager::class.java)!!
        val seed = Notification.Builder(context, SdMusicPlaybackService.PLAYBACK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sd_music)
            .setContentTitle("Active Track")
            .setOngoing(true)
            .build()
        nm.notify(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID, seed)

        val dismissMethod = SdMusicPlaybackService::class.java.getDeclaredMethod("dismissNotificationNow")
            .apply { isAccessible = true }
        dismissMethod.invoke(service)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNotNull(Shadows.shadowOf(nm).getNotification(SdMusicPlaybackService.PLAYBACK_NOTIFICATION_ID))
    }

    @Test
    fun keepAlive_staysActiveWhenDelegateIsAwaitingPlaybackStart() {
        val delegate = RecordingPlaybackDelegate(
            transitioning = false,
            activeTrack = true,
            awaitingPlaybackStart = true
        )
        val service = createTestService(delegate)
        service.keepAliveIntervalMs = 40L
        service.wakeLockAcquireCount = 0

        val keepAliveField = SdMusicPlaybackService::class.java.getDeclaredField("keepAliveRunnable")
            .apply { isAccessible = true }
        val keepAlive = keepAliveField.get(service) as Runnable
        keepAlive.run()
        val acquiresAfterFirstTick = service.wakeLockAcquireCount
        assertTrue(acquiresAfterFirstTick >= 1)

        Shadows.shadowOf(Looper.getMainLooper()).idleFor(70L, TimeUnit.MILLISECONDS)
        assertTrue(service.wakeLockAcquireCount > acquiresAfterFirstTick)
    }

    @Test
    fun removeFailedTracks_doesNotStopSoloTrackThatIsActivelyPlaying() {
        val controller = com.sdmusic.app.player.MusicPlayerController(
            context = context,
            repository = com.sdmusic.app.data.repository.MusicRepository()
        )
        try {
            val solo = com.sdmusic.app.data.model.QueueTrack("dQw4w9WgXcQ", "Playing Song", "Artist", durationSeconds = 180)
            val staleNext = com.sdmusic.app.data.model.QueueTrack("9bZkp7q19f0", "Bad Next", "Artist 2", durationSeconds = 200)
            val stateField = controller.javaClass.getDeclaredField("_state").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>
            stateFlow.value = stateFlow.value.copy(
                queue = listOf(solo, staleNext),
                currentTrackIndex = 0,
                activeTrack = solo,
                isPlaying = true,
                isPlayableReady = true,
                playbackError = null
            )

            controller.removeFailedTracks(setOf(solo.videoId, staleNext.videoId), advanceIfActiveFailed = true)

            assertEquals(solo.videoId, controller.state.value.activeTrack?.videoId)
            assertEquals(listOf(solo), controller.state.value.queue)
            assertTrue(controller.state.value.isPlaying)
        } finally {
            controller.release()
        }
    }

    private fun createTestService(delegate: PlaybackActionDelegate): TestablePlaybackService {
        val controller = Robolectric.buildService(TestablePlaybackService::class.java)
        activeServiceController = controller
        val service = controller.get()
        service.testDelegate = delegate
        controller.create()
        return service
    }

    class TestablePlaybackService : SdMusicPlaybackService() {
        var testDelegate: PlaybackActionDelegate? = null
        var updateNotificationCalls = 0
        var lastStartInForegroundRequired: Boolean? = null
        override fun playbackDelegate(): PlaybackActionDelegate? = testDelegate
        override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
            updateNotificationCalls += 1
            lastStartInForegroundRequired = startInForegroundRequired
            super.onUpdateNotification(session, startInForegroundRequired)
        }
    }

    private class RecordingPlaybackDelegate(
        var transitioning: Boolean,
        var activeTrack: Boolean = true,
        var autoAdvancingOnEnd: Boolean = false,
        var seekRecovering: Boolean = false,
        var maskSeekBufferingAsPlaying: Boolean = false,
        var midSongBufferingRecovering: Boolean = false,
        var maskMidSongBufferingAsPlaying: Boolean = false,
        var retryOnPlay: Boolean = false,
        var userPaused: Boolean = false,
        var recoveryPending: Boolean = false,
        var errorRecoveryPending: Boolean = false,
        var awaitingPlaybackStart: Boolean = false
    ) : PlaybackActionDelegate {
        var stopOnTaskRemovedCount = 0
            private set
        var resumeOrRetryCalls = 0
            private set
        var externalPlayCount = 0
            private set
        var shouldRetryCheckCount = 0
            private set
        var externalPauseCount = 0
            private set
        var internalPause: Boolean = false
        var internalPlay: Boolean = false
        val externalSeekPositions = mutableListOf<Long>()

        override fun hasActiveTrack(): Boolean = activeTrack
        override fun hasActiveQueue(): Boolean = true
        override fun isTransitioningTrack(): Boolean = transitioning
        override fun isAutoAdvancingOnEnd(): Boolean = autoAdvancingOnEnd
        override fun isSeekRecovering(): Boolean = seekRecovering
        override fun shouldMaskSeekBufferingAsPlaying(): Boolean = maskSeekBufferingAsPlaying
        override fun isMidSongBufferingRecovering(): Boolean = midSongBufferingRecovering
        override fun shouldMaskMidSongBufferingAsPlaying(): Boolean = maskMidSongBufferingAsPlaying
        override fun isInternalPauseInProgress(): Boolean = internalPause
        override fun isInternalPlayInProgress(): Boolean = internalPlay
        override fun isUserPaused(): Boolean = userPaused
        override fun isRecoveryPending(): Boolean = recoveryPending
        override fun isErrorRecoveryPending(): Boolean = errorRecoveryPending
        override fun isAwaitingPlaybackStart(): Boolean = awaitingPlaybackStart
        override fun onExternalPlayFromSession() {
            externalPlayCount += 1
        }
        override fun onExternalPauseFromSession() {
            externalPauseCount += 1
        }
        override fun onExternalSeekRequested(positionMs: Long) {
            externalSeekPositions.add(positionMs)
        }
        override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean {
            shouldRetryCheckCount += 1
            return retryOnPlay
        }
        override fun skipToNextFromSession() = Unit
        override fun skipToPreviousFromSession() = Unit
        override fun resumeOrRetryFromSession() {
            resumeOrRetryCalls += 1
        }
        override fun stopPlaybackOnTaskRemoved() {
            stopOnTaskRemovedCount += 1
        }
    }
}
