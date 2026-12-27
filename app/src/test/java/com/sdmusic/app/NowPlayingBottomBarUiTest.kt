package com.sdmusic.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.sdmusic.app.data.model.PlaybackOrderMode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NowPlayingBottomBarUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun nowPlayingBottomBar_replacesCommentWithQueue_addsModeButton_andOpensListenTogether() {
        val track = QueueTrack(
            videoId = "trk_test_1",
            title = "Test Melody",
            artist = "Test Artist",
            thumbnail = "",
            duration = "3:30",
            durationSeconds = 210
        )
        var listenTogetherClicks = 0
        var playerState by mutableStateOf(
            MusicPlayerUiState(
                activeTrack = track,
                queue = listOf(track),
                currentTrackIndex = 0,
                repeatMode = RepeatMode.OFF,
                shuffleEnabled = false
            )
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 210.0))

        composeTestRule.setContent {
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
                    onOpenAlbum = { _, _ -> },
                    onOpenListenTogether = { listenTogetherClicks += 1 },
                    onCyclePlaybackOrderMode = {
                        val next = PlaybackOrderMode.resolve(playerState.repeatMode, playerState.shuffleEnabled).next()
                        val (r, s) = next.toRepeatAndShuffle()
                        playerState = playerState.copy(repeatMode = r, shuffleEnabled = s)
                    }
                )
            }
        }

        // Comment/info button removed from bottom bar
        composeTestRule.onNodeWithTag("np_mode_info").assertDoesNotExist()

        // Queue icon moved inside center pill, right of Listen Together and left of playback mode button
        val listenBounds = composeTestRule.onNodeWithTag("np_mode_listen_together").assertIsDisplayed().getBoundsInRoot()
        val playerBounds = composeTestRule.onNodeWithTag("np_mode_player").assertIsDisplayed().getBoundsInRoot()
        val queueBounds = composeTestRule.onNodeWithTag("np_mode_queue").assertIsDisplayed().getBoundsInRoot()
        val modeBounds = composeTestRule.onNodeWithTag("np_mode_playback_order").assertIsDisplayed().getBoundsInRoot()
        assertTrue("Player button should be right of Listen Together", playerBounds.left > listenBounds.left)
        assertTrue("Queue button should be right of Player", queueBounds.left > playerBounds.left)
        assertTrue("Playback mode button should be right of Queue", modeBounds.left > queueBounds.left)

        // Two-people icon directly opens Listen Together
        composeTestRule.onNodeWithTag("np_mode_listen_together").performClick()
        assertEquals(1, listenTogetherClicks)

        // Rightmost mode button cycles: None -> Repeat One -> Repeat All -> Shuffle -> None
        composeTestRule.onNodeWithContentDescription("Repeat & Shuffle: Off").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Repeat: One").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Repeat: All").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Shuffle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Repeat & Shuffle: Off").assertIsDisplayed()
    }
}
