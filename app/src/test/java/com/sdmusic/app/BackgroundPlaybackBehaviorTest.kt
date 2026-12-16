package com.sdmusic.app

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Binder
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.firestore.UserPreferencesDoc
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.SdMusicPlaybackService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
    fun preferenceDefaultsTrueAndPersistsTogglesAndCloudSync() = runBlocking {
        val initial = prefsRepository.preferencesFlow.first()
        assertTrue(initial.keepPlaybackWhenAppClosed)
        assertTrue(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        prefsRepository.setKeepPlaybackWhenAppClosed(false)
        val afterDisable = prefsRepository.preferencesFlow.first()
        assertFalse(afterDisable.keepPlaybackWhenAppClosed)
        assertFalse(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))

        // Cloud roundtrip preserves keepPlaybackWhenAppClosed = false
        val createMap = UserPreferencesDoc.toCreateMap(
            userId = "user_1",
            prefs = afterDisable,
            displayName = "Sudip",
            updatedAtMs = 1700000000000L
        )
        assertEquals(false, createMap["keepPlaybackWhenAppClosed"])

        val doc = UserPreferencesDoc(
            userId = "user_1",
            keepPlaybackWhenAppClosed = false
        )
        assertFalse(doc.toMusicUserPreferences().keepPlaybackWhenAppClosed)

        // Apply cloud preferences back to true and verify sync mirror
        prefsRepository.applyCloudPreferences(MusicUserPreferences(keepPlaybackWhenAppClosed = true))
        assertTrue(prefsRepository.preferencesFlow.first().keepPlaybackWhenAppClosed)
        assertTrue(MusicPreferencesRepository.isKeepPlaybackWhenAppClosedSync(context))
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
    fun onTaskRemoved_whenEnabledButPaused_stopsServiceCleanly() {
        val delegate = RecordingPlaybackDelegate(transitioning = false)
        val service = createTestService(delegate)

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.playWhenReady = false

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, true, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertEquals(0, delegate.stopOnTaskRemovedCount)
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf)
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
        override fun playbackDelegate(): PlaybackActionDelegate? = testDelegate
    }

    private class RecordingPlaybackDelegate(
        private val transitioning: Boolean
    ) : PlaybackActionDelegate {
        var stopOnTaskRemovedCount = 0
            private set

        override fun hasActiveTrack(): Boolean = true
        override fun hasActiveQueue(): Boolean = true
        override fun isTransitioningTrack(): Boolean = transitioning
        override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean = false
        override fun skipToNextFromSession() = Unit
        override fun skipToPreviousFromSession() = Unit
        override fun resumeOrRetryFromSession() = Unit
        override fun stopPlaybackOnTaskRemoved() {
            stopOnTaskRemovedCount += 1
        }
    }
}
