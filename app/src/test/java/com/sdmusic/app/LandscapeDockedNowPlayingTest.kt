package com.sdmusic.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidNavigationRail
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w844dp-h390dp")
class LandscapeDockedNowPlayingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val track = QueueTrack(
        videoId = "docked_trk_1",
        title = "Saiyaara",
        artist = "Shreya Ghoshal, Arslan Nizami",
        thumbnail = "",
        duration = "3:03",
        durationSeconds = 183
    )

    private fun assertWithinPane(tag: String, paneLeft: Dp, paneRight: Dp, tolerance: Dp = 2.dp) {
        val b = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected $tag left (${b.left}) >= ${paneLeft - tolerance}",
            b.left >= paneLeft - tolerance
        )
        assertTrue(
            "Expected $tag right (${b.right}) <= ${paneRight + tolerance}",
            b.right <= paneRight + tolerance
        )
    }

    private fun verifyAllDockedControlsFit(paneWidth: Dp, paneHeight: Dp, expectCompactHeader: Boolean) {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 122.0, durationSec = 183.0))
        var closeClicks = 0

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(paneWidth, paneHeight)) {
                    NowPlayingScreen(
                        playerState = MusicPlayerUiState(
                            activeTrack = track,
                            queue = listOf(track),
                            currentTrackIndex = 0,
                            isPlaying = false
                        ),
                        progressStateFlow = progressFlow,
                        prefs = MusicUserPreferences(nowPlayingStyle = NowPlayingStyle.APPLE_MUSIC),
                        isLiked = false,
                        onToggleLike = {},
                        onOpenTrackMenu = {},
                        onOpenAddToPlaylist = {},
                        onBack = { closeClicks++ },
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
                        isDockedSidePane = true
                    )
                }
            }
        }

        val paneLeft = 0.dp
        val paneRight = paneWidth

        if (expectCompactHeader) {
            composeRule.onNodeWithTag("now_playing_compact_docked_layout").assertIsDisplayed()
            val titleBounds = composeRule.onNodeWithTag("np_docked_title", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val titleWidth = titleBounds.right - titleBounds.left
            assertTrue(
                "Expected full-width docked title width ($titleWidth) >= 180.dp on $paneWidth panel",
                titleWidth >= 180.dp
            )
            assertWithinPane("np_docked_title", paneLeft, paneRight)
            assertWithinPane("np_docked_artist", paneLeft, paneRight)
        }

        // All 3 transport buttons including Next (>>) must be displayed and unclipped inside the right pane
        listOf(
            "now_playing_prev_button",
            "now_playing_play_pause_button",
            "now_playing_next_button"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed()
            assertWithinPane(tag, paneLeft, paneRight)
        }

        // All 5 bottom mode bar controls must be displayed and unclipped inside the right pane
        listOf(
            "np_mode_lyrics",
            "np_mode_listen_together",
            "np_mode_player",
            "np_mode_queue",
            "np_mode_playback_order"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed()
            assertWithinPane(tag, paneLeft, paneRight)
        }

        // Output device label and close button must fit and close works
        assertWithinPane("np_output_device_label", paneLeft, paneRight)
        composeRule.onNodeWithTag("now_playing_docked_close_button").assertIsDisplayed().performClick()
        assertTrue("Expected close button to invoke onBack", closeClicks == 1)
    }

    @Test
    fun dockedPlayer_smallLandscapePhone_320x360_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 320.dp, paneHeight = 360.dp, expectCompactHeader = true)
    }

    @Test
    fun dockedPlayer_standardLandscapePhone_346x390_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 346.dp, paneHeight = 390.dp, expectCompactHeader = true)
    }

    @Test
    fun dockedPlayer_narrowestDockedWidth_304x360_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 304.dp, paneHeight = 360.dp, expectCompactHeader = true)
    }

    @Test
    fun dockedPlayer_tabletLandscape_460x800_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 460.dp, paneHeight = 800.dp, expectCompactHeader = false)
    }

    @Test
    fun miniPlayer_hidesWhenBigPlayerOpens_andReturnsWhenClosed() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 20.0, durationSec = 183.0))
        var isBigPlayerOpen by mutableStateOf(false)

        composeRule.setContent {
            SdMusicTheme {
                Row(modifier = Modifier.size(844.dp, 390.dp)) {
                    LiquidNavigationRail(
                        activeTab = BottomNavTab.HOME,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectLibrary = {},
                        onSelectSearch = {},
                        onSelectAnalytics = {}
                    )
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        androidx.compose.animation.AnimatedVisibility(visible = !isBigPlayerOpen) {
                            MiniPlayerBar(
                                playerState = MusicPlayerUiState(activeTrack = track, queue = listOf(track)),
                                progressStateFlow = progressFlow,
                                isLiked = false,
                                onToggleLike = {},
                                onOpenNowPlaying = { isBigPlayerOpen = true },
                                onTogglePlayPause = {},
                                onNext = {},
                                onPrevious = {},
                                isLandscape = true
                            )
                        }
                    }
                    if (isBigPlayerOpen) {
                        Box(modifier = Modifier.width(346.dp).fillMaxHeight()) {
                            NowPlayingScreen(
                                playerState = MusicPlayerUiState(activeTrack = track, queue = listOf(track)),
                                progressStateFlow = progressFlow,
                                prefs = MusicUserPreferences(),
                                isLiked = false,
                                onToggleLike = {},
                                onOpenTrackMenu = {},
                                onOpenAddToPlaylist = {},
                                onBack = { isBigPlayerOpen = false },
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
                                isDockedSidePane = true
                            )
                        }
                    }
                }
            }
        }

        // Initially MiniPlayer is visible
        composeRule.onNodeWithTag("mini_player_glass_bar").assertIsDisplayed()

        // Tap MiniPlayer -> opens big right-docked player & hides MiniPlayer
        composeRule.onNodeWithTag("mini_player_glass_bar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_compact_docked_layout").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("mini_player_glass_bar").fetchSemanticsNodes().isEmpty())

        // Close big player -> MiniPlayer returns automatically
        composeRule.onNodeWithTag("now_playing_docked_close_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mini_player_glass_bar").assertIsDisplayed()
    }
}
