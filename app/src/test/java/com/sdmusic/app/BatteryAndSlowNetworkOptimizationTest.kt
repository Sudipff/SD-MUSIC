package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Binder
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.firestore.GuestSyncCorrectionMode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.ListenTogetherSessionManager
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.SdMusicPlaybackService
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
class BatteryAndSlowNetworkOptimizationTest {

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
    }

    @After
    fun tearDown() {
        serviceController?.destroy()
        serviceController = null
    }

    @Test
    fun networkMonitor_detectsSlowAndConstrainedBandwidthWithoutFalsePositivesOnFastWifi() {
        assertTrue(NetworkMonitor.isConstrainedBandwidth(downstreamKbps = 800, isMetered = false))
        assertTrue(NetworkMonitor.isConstrainedBandwidth(downstreamKbps = 2_000, isMetered = false))
        assertTrue(NetworkMonitor.isConstrainedBandwidth(downstreamKbps = 0, isMetered = true))
        assertTrue(NetworkMonitor.isConstrainedBandwidth(downstreamKbps = 4_500, isMetered = true))

        assertFalse(NetworkMonitor.isConstrainedBandwidth(downstreamKbps = 0, isMetered = false))
        assertFalse(NetworkMonitor.isConstrainedBandwidth(downstreamKbps = 25_000, isMetered = false))
        assertFalse(NetworkMonitor.isConstrainedBandwidth(downstreamKbps = 15_000, isMetered = true))
    }

    @Test
    fun positionTickerInterval_scalesDownInBackgroundToSaveBattery() {
        assertEquals(200L, MusicPlayerController.positionTickerIntervalMs(inForeground = true))
        assertEquals(1_000L, MusicPlayerController.positionTickerIntervalMs(inForeground = false))
    }

    @Test
    fun slowNetworkBackgroundCacheYield_protectsActiveAudioBufferWithoutLoweringQuality() {
        // On slow/constrained internet, wait for at least 6s audio cushion before background caching/prefetching
        assertTrue(
            MusicPlayerController.shouldYieldBackgroundCacheForSlowNetwork(
                isConstrainedNetwork = true,
                bufferedAheadMs = 1_500L,
                bufferedPercent = 0.10f
            )
        )
        assertFalse(
            MusicPlayerController.shouldYieldBackgroundCacheForSlowNetwork(
                isConstrainedNetwork = true,
                bufferedAheadMs = 6_000L,
                bufferedPercent = 0.20f
            )
        )
        assertFalse(
            MusicPlayerController.shouldYieldBackgroundCacheForSlowNetwork(
                isConstrainedNetwork = true,
                bufferedAheadMs = 1_000L,
                bufferedPercent = 0.90f
            )
        )
        // Unmetered fast internet never yields once playable
        assertFalse(
            MusicPlayerController.shouldYieldBackgroundCacheForSlowNetwork(
                isConstrainedNetwork = false,
                bufferedAheadMs = 500L,
                bufferedPercent = 0.05f
            )
        )
        // Preload budget shrinks to 256 KB on constrained networks while keeping full fast-start ExoPlayer thresholds
        assertEquals(256L * 1024L, MusicRepository.SLOW_NETWORK_PRELOAD_BYTES_PER_TRACK)
        assertEquals(500, SdMusicPlaybackService.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(15_000, SdMusicPlaybackService.MIN_BUFFER_MS)
    }

    @Test
    fun playbackService_releasesWifiLockForLocalOrFullyCachedPlaybackAndUses20sKeepAlive() {
        assertEquals(20_000L, SdMusicPlaybackService.KEEP_ALIVE_INTERVAL_MS)

        val delegate = FakeLocalAwareDelegate(localOrCached = false)
        val controller = Robolectric.buildService(TestPlaybackService::class.java)
        serviceController = controller
        val service = controller.get()
        service.testDelegate = delegate
        controller.create()

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(androidx.media3.common.MediaItem.fromUri("https://example.com/audio.mp3"))
        player.prepare()
        player.play()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue(service.wakeLockAcquireCount >= 1)
        assertTrue(service.isWifiLockHeldForTest())

        // Switch to offline/fully-cached playback and invoke keepAlive/lock acquisition
        delegate.localOrCached = true
        val acquireMethod = SdMusicPlaybackService::class.java.getDeclaredMethod("acquireBackgroundLocksSafe")
            .apply { isAccessible = true }
        acquireMethod.invoke(service)

        assertFalse(service.isWifiLockHeldForTest())
    }

    @Test
    fun playerController_isLocalOrFullyCachedPlayback_tracksOfflineAndCachedStates() {
        val repository = MusicRepository()
        val controller = MusicPlayerController(
            context = context,
            repository = repository,
            networkMonitor = null,
            offlineDownloadManager = null,
            sessionStore = null
        )
        try {
            val stateField = MusicPlayerController::class.java.getDeclaredField("_state").apply {
                isAccessible = true
            }
            @Suppress("UNCHECKED_CAST")
            val mutableState = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<MusicPlayerUiState>
            val track = QueueTrack(
                videoId = "vid_opt_1",
                title = "Track",
                artist = "Artist",
                thumbnail = "",
                durationSeconds = 180
            )

            // Remote streaming (not cached, not offline) -> false
            mutableState.value = MusicPlayerUiState(
                activeTrack = track,
                isPlayingOffline = false,
                isActiveTrackCached = false,
                streamLoading = false
            )
            assertFalse(controller.isLocalOrFullyCachedPlayback())

            // Offline playback -> true
            mutableState.value = MusicPlayerUiState(
                activeTrack = track,
                isPlayingOffline = true,
                isActiveTrackCached = false,
                streamLoading = false
            )
            assertTrue(controller.isLocalOrFullyCachedPlayback())

            // 100% cached playback with no background jobs -> true
            mutableState.value = MusicPlayerUiState(
                activeTrack = track,
                isPlayingOffline = false,
                isActiveTrackCached = true,
                streamLoading = false
            )
            assertTrue(controller.isLocalOrFullyCachedPlayback())
        } finally {
            controller.release()
        }
    }

    @Test
    fun listenTogetherDriftMonitor_usesAdaptivePollingIntervals() {
        assertEquals(
            1_000L,
            ListenTogetherSessionManager.computeGuestDriftPollIntervalMs(
                isRoomPlaying = false,
                isTrackReadyAndAligned = true,
                correctionMode = GuestSyncCorrectionMode.NONE
            )
        )
        assertEquals(
            1_000L,
            ListenTogetherSessionManager.computeGuestDriftPollIntervalMs(
                isRoomPlaying = true,
                isTrackReadyAndAligned = false,
                correctionMode = null
            )
        )
        assertEquals(
            750L,
            ListenTogetherSessionManager.computeGuestDriftPollIntervalMs(
                isRoomPlaying = true,
                isTrackReadyAndAligned = true,
                correctionMode = GuestSyncCorrectionMode.NONE
            )
        )
        assertEquals(
            350L,
            ListenTogetherSessionManager.computeGuestDriftPollIntervalMs(
                isRoomPlaying = true,
                isTrackReadyAndAligned = true,
                correctionMode = GuestSyncCorrectionMode.MICRO_SPEED
            )
        )
        assertEquals(
            350L,
            ListenTogetherSessionManager.computeGuestDriftPollIntervalMs(
                isRoomPlaying = true,
                isTrackReadyAndAligned = true,
                correctionMode = GuestSyncCorrectionMode.HARD_SEEK
            )
        )
    }

    class TestPlaybackService : SdMusicPlaybackService() {
        var testDelegate: PlaybackActionDelegate? = null
        override fun playbackDelegate(): PlaybackActionDelegate? = testDelegate
    }

    private class FakeLocalAwareDelegate(
        var localOrCached: Boolean
    ) : PlaybackActionDelegate {
        override fun hasActiveTrack(): Boolean = true
        override fun hasActiveQueue(): Boolean = true
        override fun isTransitioningTrack(): Boolean = false
        override fun isLocalOrFullyCachedPlayback(): Boolean = localOrCached
        override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean = false
        override fun skipToNextFromSession() = Unit
        override fun skipToPreviousFromSession() = Unit
        override fun resumeOrRetryFromSession() = Unit
        override fun stopPlaybackOnTaskRemoved() = Unit
    }
}
