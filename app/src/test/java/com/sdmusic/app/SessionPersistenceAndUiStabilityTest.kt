package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.os.Binder
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.model.MusicSongDetails
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PersistedPlaybackSession
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.player.PlaybackSessionStore
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.components.resolvePreferredTrackArtworkUrl
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class SessionPersistenceAndUiStabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var sessionStore: PlaybackSessionStore
    private var activeServiceController: ServiceController<SessionTestService>? = null
    private var activePlayerController: MusicPlayerController? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, SessionTestService::class.java),
            Binder()
        )
        sessionStore = PlaybackSessionStore(context)
        sessionStore.clear(commitImmediately = true)
    }

    @After
    fun tearDown() {
        activePlayerController?.release()
        activePlayerController = null
        activeServiceController?.destroy()
        activeServiceController = null
        sessionStore.clear(commitImmediately = true)
    }

    @Test
    fun sessionStore_roundTripsTrackQueueModesAndPositionAndBoundsLargeQueues() {
        val queue = (0 until 150).map { idx ->
            QueueTrack(
                videoId = "trackId_%04d".format(idx),
                title = "Track $idx",
                artist = "Artist $idx",
                thumbnail = "https://lh3.googleusercontent.com/art_$idx=w544-h544",
                duration = "03:40",
                durationSeconds = 220
            )
        }
        val active = queue[110]
        sessionStore.save(
            PersistedPlaybackSession(
                queue = queue,
                currentTrackIndex = 110,
                activeTrack = active,
                positionMs = 94_500L,
                durationMs = 220_000L,
                shuffleEnabled = true,
                repeatMode = RepeatMode.ALL
            ),
            commitImmediately = true
        )

        val loaded = sessionStore.load()
        assertNotNull(loaded)
        loaded!!
        assertEquals(active.videoId, loaded.activeTrack.videoId)
        assertEquals(active.videoId, loaded.queue[loaded.currentTrackIndex].videoId)
        assertTrue(loaded.queue.size <= 100)
        assertEquals(94_500L, loaded.positionMs)
        assertEquals(220_000L, loaded.durationMs)
        assertTrue(loaded.shuffleEnabled)
        assertEquals(RepeatMode.ALL, loaded.repeatMode)
    }

    @Test
    fun playerController_restoresSavedSessionPausedAtExactPositionAndPreservesOnTaskRemoved() {
        val t1 = QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Restored Song",
            artist = "Restored Artist",
            thumbnail = "https://lh3.googleusercontent.com/cover1=w544-h544",
            duration = "04:00",
            durationSeconds = 240
        )
        val t2 = QueueTrack(
            videoId = "9bZkp7q19f0",
            title = "Queued Second",
            artist = "Second Artist",
            thumbnail = "https://lh3.googleusercontent.com/cover2=w544-h544",
            duration = "03:20",
            durationSeconds = 200
        )
        sessionStore.save(
            PersistedPlaybackSession(
                queue = listOf(t1, t2),
                currentTrackIndex = 0,
                activeTrack = t1,
                positionMs = 83_000L,
                durationMs = 240_000L,
                shuffleEnabled = true,
                repeatMode = RepeatMode.ONE
            ),
            commitImmediately = true
        )

        val controller = MusicPlayerController(
            context = context,
            repository = MusicRepository(MusicApiClient(OkHttpClient())),
            networkMonitor = null,
            offlineDownloadManager = null,
            sessionStore = sessionStore
        )
        activePlayerController = controller

        // Restored paused at saved track, queue, modes, and exact 83s position
        val restoredState = controller.state.value
        assertEquals("dQw4w9WgXcQ", restoredState.activeTrack?.videoId)
        assertEquals(2, restoredState.queue.size)
        assertEquals(0, restoredState.currentTrackIndex)
        assertFalse(restoredState.isPlaying)
        assertTrue(restoredState.shuffleEnabled)
        assertEquals(RepeatMode.ONE, restoredState.repeatMode)
        assertEquals(83.0, controller.progressState.value.currentTimeSec, 0.2)
        assertEquals(240.0, controller.progressState.value.durationSec, 0.2)

        // Seeking while paused updates both progressState and persisted session
        controller.seekTo(125.0)
        assertEquals(125.0, controller.progressState.value.currentTimeSec, 0.2)
        assertEquals(125_000L, sessionStore.load()?.positionMs ?: -1L)

        // Swiping away app task when keepPlaybackWhenAppClosed = false clears runtime UI
        // yet retains persisted session on disk for next launch
        controller.stopPlaybackOnTaskRemoved()
        assertNull(controller.state.value.activeTrack)
        assertEquals("dQw4w9WgXcQ", sessionStore.load()?.activeTrack?.videoId)
        assertEquals(125_000L, sessionStore.load()?.positionMs)

        // Relaunching MainActivity in the same surviving process restores into Mini Player
        controller.restoreLastPlaybackSessionIfNeeded()
        assertEquals("dQw4w9WgXcQ", controller.state.value.activeTrack?.videoId)
        assertEquals(125.0, controller.progressState.value.currentTimeSec, 0.2)
        assertFalse(controller.state.value.isPlaying)

        // Explicit full dismiss clears session store
        controller.stopAndDismissPlayer(clearPersistedSession = true)
        assertNull(sessionStore.load())
    }

    @Test
    fun restoredMiniPlayer_displaysSavedTrackPausedAndClickPlayResumesFromSavedPosition() {
        val restoredTrack = QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Mini Player Restored Hit",
            artist = "Mini Artist",
            thumbnail = "https://lh3.googleusercontent.com/cover_mini=w544-h544",
            duration = "04:00",
            durationSeconds = null
        )
        sessionStore.save(
            PersistedPlaybackSession(
                queue = listOf(restoredTrack),
                currentTrackIndex = 0,
                activeTrack = restoredTrack,
                positionMs = 90_000L,
                durationMs = 0L,
                shuffleEnabled = false,
                repeatMode = RepeatMode.OFF
            ),
            commitImmediately = true
        )

        val controller = MusicPlayerController(
            context = context,
            repository = MusicRepository(MusicApiClient(OkHttpClient())),
            networkMonitor = null,
            offlineDownloadManager = null,
            sessionStore = sessionStore
        )
        activePlayerController = controller

        assertEquals(240.0, controller.progressState.value.durationSec, 0.2)
        assertEquals(90.0, controller.progressState.value.currentTimeSec, 0.2)
        assertEquals(0.375f, controller.progressState.value.progressPercent, 0.01f)

        composeRule.setContent {
            val st by controller.state.collectAsStateWithLifecycle()
            SdMusicTheme {
                com.sdmusic.app.ui.components.MiniPlayerBar(
                    playerState = st,
                    progressStateFlow = controller.progressState,
                    isLiked = false,
                    onToggleLike = {},
                    onOpenNowPlaying = {},
                    onTogglePlayPause = controller::togglePlayPause,
                    onNext = controller::playNextTrack,
                    onPrevious = controller::playPreviousTrack
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mini_player_glass_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Mini Player Restored Hit").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_play_pause_button").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Play").assertIsDisplayed()

        // Tapping Play on the Mini Player triggers resume/reload at the saved 90s timestamp without zeroing progress
        composeRule.onNodeWithTag("mini_player_play_pause_button").performClick()
        composeRule.mainClock.advanceTimeBy(100L)

        assertEquals("dQw4w9WgXcQ", controller.state.value.activeTrack?.videoId)
        assertEquals(90.0, controller.progressState.value.currentTimeSec, 0.2)
    }

    @Test
    fun playbackService_persistsSessionImmediatelyOnTaskRemoved() {
        val delegate = RecordingSessionDelegate()
        val svcController = Robolectric.buildService(SessionTestService::class.java)
        activeServiceController = svcController
        val service = svcController.get()
        service.testDelegate = delegate
        svcController.create()

        val player = SdMusicPlaybackService.activePlayerFlow.value!!
        player.setMediaItem(MediaItem.fromUri("https://example.com/song.mp3"))
        player.prepare()
        player.playWhenReady = true

        MusicPreferencesRepository.setKeepPlaybackWhenAppClosedSync(context, false, commit = true)
        service.onTaskRemoved(Intent(Intent.ACTION_MAIN))

        assertTrue(delegate.persistedCommitFlags.isNotEmpty())
        assertTrue(delegate.persistedCommitFlags.first())
        assertEquals(1, delegate.stopTaskRemovedCalls)
    }

    @Test
    fun resolvePreferredTrackArtworkUrl_preventsSecondaryDowngradeOrReload() {
        val trackArt = "https://lh3.googleusercontent.com/cover_primary=w544-h544"
        val detailsDifferentCdn = "https://i.ytimg.com/vi/abc12345678/hqdefault.jpg"
        assertEquals(trackArt, resolvePreferredTrackArtworkUrl(trackArt, detailsDifferentCdn))
        assertEquals(trackArt, resolvePreferredTrackArtworkUrl(trackArt, "https://lh3.googleusercontent.com/cover_alt=w120-h120"))
        assertEquals(trackArt, resolvePreferredTrackArtworkUrl("", trackArt))
        assertEquals(trackArt, resolvePreferredTrackArtworkUrl(detailsDifferentCdn, trackArt))
    }

    @Test
    fun nowPlayingScreen_songDetailsArrivalDoesNotTriggerDoubleCoverAnimation() {
        val track = QueueTrack(
            videoId = "singleAnim01",
            title = "Initial Track Title",
            artist = "Test Artist",
            thumbnail = "https://lh3.googleusercontent.com/initial_cover=w544-h544"
        )
        var playerState by mutableStateOf(
            MusicPlayerUiState(
                activeTrack = track,
                isPlaying = false,
                trackTransitionDirection = 1,
                trackChangeSequence = 1L
            )
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 200.0))

        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = playerState,
                    progressStateFlow = progressFlow,
                    prefs = MusicUserPreferences(),
                    isLiked = false,
                    onToggleLike = {},
                    onOpenTrackMenu = {},
                    onOpenAddToPlaylist = {},
                    onBack = {},
                    onSeek = {},
                    onTogglePlayPause = {},
                    onNext = {},
                    onPrevious = {},
                    onToggleShuffle = {},
                    onCycleRepeat = {},
                    onToggleEndlessQueue = {},
                    onSetVolume = {},
                    onToggleMute = {},
                    onRetry = {},
                    onPlayQueueIndex = {},
                    onPlayMetadataTrack = { _, _ -> },
                    onQueueMetadataTrack = {},
                    onOpenArtist = { _, _ -> },
                    onOpenAlbum = { _, _ -> }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("now_playing_hero_artwork").assertCountEquals(1)
        composeRule.onNodeWithText("Initial Track Title").assertIsDisplayed()

        // Simulate asynchronous songDetails resolution returning a different thumbnail URL
        composeRule.runOnIdle {
            playerState = playerState.copy(
                songDetails = MusicSongDetails(
                    videoId = track.videoId,
                    title = "Hydrated Track Title",
                    subtitle = "Test Artist",
                    thumbnail = "https://i.ytimg.com/vi/singleAnim01/hqdefault.jpg"
                )
            )
        }
        composeRule.mainClock.advanceTimeBy(100L)
        // Must remain a single active cover node (no second AnimatedContent exit+enter duplication)
        composeRule.onAllNodesWithTag("now_playing_hero_artwork").assertCountEquals(1)
        composeRule.onNodeWithTag("now_playing_root").assertIsDisplayed()
        composeRule.onNodeWithText("Hydrated Track Title").assertIsDisplayed()
    }

    @Test
    fun adaptiveLauncherForegroundAndMinimizeThemeStabilityAreConfigured() {
        val launcher = ContextCompat.getDrawable(context, R.mipmap.ic_launcher)
        assertTrue("Expected AdaptiveIconDrawable", launcher is AdaptiveIconDrawable)
        val foreground = (launcher as AdaptiveIconDrawable).foreground
        assertTrue(
            "Foreground should use a BitmapDrawable with fill gravity rather than fixed-dp layer-list",
            foreground is BitmapDrawable
        )

        val pkgMgr = context.packageManager
        val activityInfo = pkgMgr.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
        assertTrue(activityInfo.configChanges and ActivityInfo.CONFIG_ORIENTATION != 0)
        assertTrue(activityInfo.configChanges and ActivityInfo.CONFIG_SCREEN_SIZE != 0)
        assertTrue(activityInfo.configChanges and ActivityInfo.CONFIG_SCREEN_LAYOUT != 0)

        val typedArray = context.theme.let {
            context.setTheme(R.style.Theme_SdMusic)
            context.obtainStyledAttributes(
                intArrayOf(android.R.attr.windowLayoutInDisplayCutoutMode)
            )
        }
        val cutoutMode = typedArray.getInt(0, -1)
        typedArray.recycle()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertEquals(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, cutoutMode)
        }
    }

    @Test
    fun seekTo_locksTimelineAtTargetThroughoutBufferingUntilSettledReadyAndPlaying() {
        val track = QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Seek Lock Track",
            artist = "Test Artist",
            thumbnail = "https://lh3.googleusercontent.com/cover1=w544-h544",
            duration = "04:00",
            durationSeconds = 240
        )
        sessionStore.save(
            PersistedPlaybackSession(
                queue = listOf(track),
                currentTrackIndex = 0,
                activeTrack = track,
                positionMs = 20_000L,
                durationMs = 240_000L,
                shuffleEnabled = false,
                repeatMode = RepeatMode.OFF
            ),
            commitImmediately = true
        )

        val controller = MusicPlayerController(
            context = context,
            repository = MusicRepository(MusicApiClient(OkHttpClient())),
            networkMonitor = null,
            offlineDownloadManager = null,
            sessionStore = sessionStore
        )
        activePlayerController = controller

        // Seek far ahead of buffered region to 150s
        controller.seekTo(150.0)
        assertEquals(150.0, controller.progressState.value.currentTimeSec, 0.01)

        // Immediately while buffering (even with fluctuating raw positions), timeline stays locked
        assertEquals(
            150.0,
            controller.resolveEffectivePositionSec(
                rawPosSec = 25.0,
                playbackState = Player.STATE_BUFFERING,
                isPlaying = false,
                playWhenReady = true
            ),
            0.01
        )

        // Even after > 5s of buffering (past old 2.5s cap), timeline stays locked on 150s
        ShadowSystemClock.advanceBy(Duration.ofMillis(5_000L))
        listOf(148.0, 151.8, 25.0, 149.2).forEach { jitterRaw ->
            assertEquals(
                150.0,
                controller.resolveEffectivePositionSec(
                    rawPosSec = jitterRaw,
                    playbackState = Player.STATE_BUFFERING,
                    isPlaying = false,
                    playWhenReady = true
                ),
                0.01
            )
        }

        // Entering STATE_READY before actual playback starts still holds target steady
        assertEquals(
            150.0,
            controller.resolveEffectivePositionSec(
                rawPosSec = 148.5,
                playbackState = Player.STATE_READY,
                isPlaying = false,
                playWhenReady = true
            ),
            0.01
        )

        // Once settled in STATE_READY + playing, lock releases and follows player position
        assertEquals(
            150.4,
            controller.resolveEffectivePositionSec(
                rawPosSec = 150.4,
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playWhenReady = true
            ),
            0.01
        )
        assertEquals(
            155.0,
            controller.resolveEffectivePositionSec(
                rawPosSec = 155.0,
                playbackState = Player.STATE_READY,
                isPlaying = true,
                playWhenReady = true
            ),
            0.01
        )
    }

    class SessionTestService : SdMusicPlaybackService() {
        var testDelegate: PlaybackActionDelegate? = null
        override fun playbackDelegate(): PlaybackActionDelegate? = testDelegate
    }

    private class RecordingSessionDelegate : PlaybackActionDelegate {
        val persistedCommitFlags = mutableListOf<Boolean>()
        var stopTaskRemovedCalls = 0
            private set

        override fun hasActiveTrack(): Boolean = true
        override fun hasActiveQueue(): Boolean = true
        override fun isTransitioningTrack(): Boolean = false
        override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean = false
        override fun skipToNextFromSession() = Unit
        override fun skipToPreviousFromSession() = Unit
        override fun resumeOrRetryFromSession() = Unit
        override fun stopPlaybackOnTaskRemoved() {
            stopTaskRemovedCalls++
        }
        override fun persistPlaybackSession(commitImmediately: Boolean) {
            persistedCommitFlags.add(commitImmediately)
        }
    }
}
