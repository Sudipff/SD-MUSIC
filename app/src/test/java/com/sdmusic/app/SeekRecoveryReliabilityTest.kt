package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Binder
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.SdMusicPlaybackService
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SeekRecoveryReliabilityTest {

    private lateinit var context: Context
    private var controller: MusicPlayerController? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        val httpClient = OkHttpClient.Builder().build()
        val api = MusicApiClient(httpClient = httpClient, apiBaseUrl = "")
        val repository = MusicRepository(api)
        val libraryRepo = UserLibraryRepository(context, httpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, httpClient, repository, libraryRepo)
        controller = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
    }

    @After
    fun tearDown() {
        controller?.release()
        controller = null
    }

    @Test
    fun clampSeekSeconds_prefersRealPlayerDurationAndStaysBeforeEof() {
        // Real player duration (198s) is shorter than inflated metadata duration (210s)
        val clampedToRealEof = MusicPlayerController.clampSeekSeconds(
            requestedSeconds = 205.0,
            playerDurationSec = 198.0,
            fallbackDurationSec = 210.0
        )
        assertEquals(197.5, clampedToRealEof, 0.01)

        // When player duration is unset (0.0), falls back safely to metadata duration minus 0.5s
        val clampedToFallback = MusicPlayerController.clampSeekSeconds(
            requestedSeconds = 300.0,
            playerDurationSec = 0.0,
            fallbackDurationSec = 180.0
        )
        assertEquals(179.5, clampedToFallback, 0.01)

        // Negative values clamp to 0.0
        assertEquals(
            0.0,
            MusicPlayerController.clampSeekSeconds(-10.0, playerDurationSec = 120.0, fallbackDurationSec = 120.0),
            0.01
        )
    }

    @Test
    fun expiredUrlRefresh_allowsRepeatedRefreshesAfterCooldownAndCapsConsecutiveAttempts() {
        val ctrl = controller!!
        val t0 = 1_000L

        assertTrue(ctrl.canAttemptExpiredUrlRefresh(nowElapsedMs = t0))
        ctrl.markExpiredUrlRefreshAttempted(nowElapsedMs = t0)

        // Blocked during cooldown
        assertFalse(ctrl.canAttemptExpiredUrlRefresh(nowElapsedMs = t0 + 5_000L))
        // Allowed again once cooldown expires (so later seeks in a long song can recover)
        val t1 = t0 + MusicPlayerController.EXPIRED_URL_REFRESH_COOLDOWN_MS + 100L
        assertTrue(ctrl.canAttemptExpiredUrlRefresh(nowElapsedMs = t1))
        ctrl.markExpiredUrlRefreshAttempted(nowElapsedMs = t1)

        val t2 = t1 + MusicPlayerController.EXPIRED_URL_REFRESH_COOLDOWN_MS + 100L
        assertTrue(ctrl.canAttemptExpiredUrlRefresh(nowElapsedMs = t2))
        ctrl.markExpiredUrlRefreshAttempted(nowElapsedMs = t2)

        // Capped after MAX_EXPIRED_URL_REFRESHES_PER_TRACK attempts
        val t3 = t2 + MusicPlayerController.EXPIRED_URL_REFRESH_COOLDOWN_MS + 100L
        assertFalse(ctrl.canAttemptExpiredUrlRefresh(nowElapsedMs = t3))
    }

    @Test
    fun seekWatchdog_staysAliveAcrossTransientReadyStateAfterSeek() {
        val ctrl = controller!!
        val track = QueueTrack("dQw4w9WgXcQ", "Seek Test", "Artist", durationSeconds = 200)
        // Invoke seekTo while no active player is attached won't set pending; verify helper directly
        // and verify STATE_READY with playWhenReady=true cancels when no seek is pending.
        assertTrue(
            ctrl.shouldCancelWatchdogOnSync(
                actualPlaying = false,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                rawPosMs = 10_000L
            )
        )
        assertFalse(
            ctrl.shouldCancelWatchdogOnSync(
                actualPlaying = false,
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                rawPosMs = 10_000L
            )
        )
        // Ensure seekTo updates progress safely within duration
        ctrl.loadAndPlayTrack(track)
        ctrl.seekTo(999.0)
        assertEquals(199.5, ctrl.progressState.value.currentTimeSec, 0.2)
    }

    @Test
    fun seekWatchdog_doesNotCancelOnTransientReadyWhilePendingSeekIsActive() {
        val ctrl = controller!!
        val isPendingField = MusicPlayerController::class.java.getDeclaredField("isSeekRecoveryPending").apply {
            isAccessible = true
        }
        val targetField = MusicPlayerController::class.java.getDeclaredField("seekRecoveryTargetMs").apply {
            isAccessible = true
        }
        val startedField = MusicPlayerController::class.java.getDeclaredField("seekRecoveryStartedElapsedMs").apply {
            isAccessible = true
        }

        isPendingField.setBoolean(ctrl, true)
        targetField.set(ctrl, 120_000L)
        startedField.setLong(ctrl, 5_000L)

        // Transient STATE_READY while playWhenReady=true must NOT cancel watchdog during seek
        assertFalse(
            ctrl.shouldCancelWatchdogOnSync(
                actualPlaying = false,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                rawPosMs = 10_000L,
                nowElapsedMs = 5_100L
            )
        )
        // Still playing briefly at the OLD position (10s) must NOT cancel watchdog
        assertFalse(
            ctrl.shouldCancelWatchdogOnSync(
                actualPlaying = true,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                rawPosMs = 10_000L,
                nowElapsedMs = 5_100L
            )
        )
        // Playing near the target position (120s) DOES cancel watchdog
        assertTrue(
            ctrl.shouldCancelWatchdogOnSync(
                actualPlaying = true,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                rawPosMs = 119_200L,
                nowElapsedMs = 5_400L
            )
        )
        // Pausing while in STATE_READY cancels watchdog cleanly
        assertTrue(
            ctrl.shouldCancelWatchdogOnSync(
                actualPlaying = false,
                playbackState = Player.STATE_READY,
                playWhenReady = false,
                rawPosMs = 10_000L,
                nowElapsedMs = 5_100L
            )
        )
        // Playing steadily for >= 1.5s (e.g. keyframe-aligned seek offset) also clears watchdog
        assertTrue(
            ctrl.shouldCancelWatchdogOnSync(
                actualPlaying = true,
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                rawPosMs = 115_000L,
                nowElapsedMs = 6_600L
            )
        )
    }

    @Test
    fun watchdogInitialBufferedPosition_preventsStalePreSeekProgressExtensions() {
        // Stale pre-seek bufferedPosition (30s) when seeking forward to 120s must start baseline at 120s
        assertEquals(
            120_000L,
            MusicPlayerController.initialWatchdogBufferedPositionMs(
                targetPositionMs = 120_000L,
                rawBufferedPositionMs = 30_000L
            )
        )
        // If ExoPlayer already cached beyond target (145s), baseline uses 145s
        assertEquals(
            145_000L,
            MusicPlayerController.initialWatchdogBufferedPositionMs(
                targetPositionMs = 120_000L,
                rawBufferedPositionMs = 145_000L
            )
        )
    }
}
