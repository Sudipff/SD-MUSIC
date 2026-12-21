package com.sdmusic.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.model.PlaybackError
import com.sdmusic.app.data.model.PlaybackErrorCode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class NowPlayingNoRetryBannerFlickerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun portraitNowPlaying_neverShowsRetryBanner_andHasZeroLayoutFlickerDuringErrorTransitions() {
        val track = QueueTrack(
            videoId = "noFlicker01",
            title = "Steady Playback Track",
            artist = "Test Artist",
            thumbnail = "https://lh3.googleusercontent.com/steady=w544-h544"
        )
        val initialErr = PlaybackError(
            code = PlaybackErrorCode.TIMEOUT,
            message = "Audio stream stalled while buffering. Tap Retry or skip to the next track.",
            recoverable = true
        )
        val networkErr = PlaybackError(
            code = PlaybackErrorCode.NETWORK,
            message = "No internet connection. Reconnect and tap Retry.",
            recoverable = true
        )
        val disconnectErr = PlaybackError(
            code = PlaybackErrorCode.UNKNOWN,
            message = "Audio service disconnected. Tap Retry to resume.",
            recoverable = true
        )

        var playerState by mutableStateOf(
            MusicPlayerUiState(
                activeTrack = track,
                isPlaying = false,
                isBuffering = true,
                playbackError = null
            )
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 18.0, durationSec = 200.0))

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
        val baselineArtworkBounds = composeRule.onNodeWithTag("now_playing_hero_artwork").getUnclippedBoundsInRoot()
        val baselineProgressBounds = composeRule.onNodeWithTag("now_playing_progress_bar").getUnclippedBoundsInRoot()
        val baselinePlayBounds = composeRule.onNodeWithTag("now_playing_play_pause_button").getUnclippedBoundsInRoot()

        val transitions = listOf(
            playerState.copy(isBuffering = false, playbackError = disconnectErr),
            playerState.copy(isBuffering = true, streamLoading = true, playbackError = null),
            playerState.copy(isBuffering = false, streamLoading = false, playbackError = initialErr),
            playerState.copy(isBuffering = true, playbackError = networkErr),
            playerState.copy(isBuffering = false, playbackError = null),
            playerState.copy(isBuffering = false, playbackError = initialErr)
        )

        transitions.forEach { nextState ->
            composeRule.runOnIdle {
                playerState = nextState
            }
            composeRule.waitForIdle()

            composeRule.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
            composeRule.onAllNodesWithText(initialErr.message).assertCountEquals(0)
            composeRule.onAllNodesWithText(networkErr.message).assertCountEquals(0)
            composeRule.onAllNodesWithText(disconnectErr.message).assertCountEquals(0)
            composeRule.onAllNodesWithContentDescription("Dismiss").assertCountEquals(0)

            assertEquals(
                "Hero artwork must not shift vertically when playbackError toggles",
                baselineArtworkBounds,
                composeRule.onNodeWithTag("now_playing_hero_artwork").getUnclippedBoundsInRoot()
            )
            assertEquals(
                "Progress bar must not shift vertically when playbackError toggles",
                baselineProgressBounds,
                composeRule.onNodeWithTag("now_playing_progress_bar").getUnclippedBoundsInRoot()
            )
            assertEquals(
                "Play/Pause control must not shift vertically when playbackError toggles",
                baselinePlayBounds,
                composeRule.onNodeWithTag("now_playing_play_pause_button").getUnclippedBoundsInRoot()
            )
        }

        // Switching to Queue and back while playbackError is active also shows no Retry banner
        composeRule.onNodeWithTag("np_mode_queue").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
        composeRule.onNodeWithTag("np_mode_player").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_hero_artwork").assertIsDisplayed()
        composeRule.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
    }

    @Test
    fun landscapeSplitNowPlaying_neverShowsRetryBanner_andKeepsDeckBoundsLocked() {
        val track = QueueTrack(
            videoId = "noFlickerLand01",
            title = "Landscape Steady Track",
            artist = "Test Artist",
            thumbnail = "https://lh3.googleusercontent.com/landsteady=w544-h544"
        )
        val stallErr = PlaybackError(
            code = PlaybackErrorCode.TIMEOUT,
            message = "Audio stream stalled while buffering. Tap Retry or skip to the next track.",
            recoverable = true
        )
        var playerState by mutableStateOf(
            MusicPlayerUiState(
                activeTrack = track,
                isPlaying = false,
                playbackError = null
            )
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 25.0, durationSec = 210.0))

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(width = 840.dp, height = 390.dp)) {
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
        }

        composeRule.waitForIdle()
        val baselineProgressBounds = composeRule.onNodeWithTag("now_playing_progress_bar").getUnclippedBoundsInRoot()
        val baselinePlayBounds = composeRule.onNodeWithTag("now_playing_play_pause_button").getUnclippedBoundsInRoot()

        repeat(4) { idx ->
            composeRule.runOnIdle {
                playerState = playerState.copy(playbackError = if (idx % 2 == 0) stallErr else null)
            }
            composeRule.waitForIdle()

            composeRule.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
            composeRule.onAllNodesWithText(stallErr.message).assertCountEquals(0)
            composeRule.onAllNodesWithContentDescription("Dismiss").assertCountEquals(0)
            assertEquals(
                "Landscape progress bar must not jump when playbackError toggles",
                baselineProgressBounds,
                composeRule.onNodeWithTag("now_playing_progress_bar").getUnclippedBoundsInRoot()
            )
            assertEquals(
                "Landscape play/pause button must not jump when playbackError toggles",
                baselinePlayBounds,
                composeRule.onNodeWithTag("now_playing_play_pause_button").getUnclippedBoundsInRoot()
            )
        }
    }
}
