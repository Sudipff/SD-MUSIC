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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
import org.junit.Assert.assertEquals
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
            val handleBounds = composeRule.onNodeWithTag("now_playing_drag_handle", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val pillBounds = composeRule.onNodeWithTag("now_playing_drag_handle_pill", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val titleBounds = composeRule.onNodeWithTag("np_docked_title", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val closeBounds = composeRule.onNodeWithTag("now_playing_docked_close_button", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val titleWidth = titleBounds.right - titleBounds.left
            assertTrue(
                "Expected full-width docked title ($titleWidth) >= 160.dp on $paneWidth panel",
                titleWidth >= 160.dp
            )
            assertTrue(
                "Expected song title top (${titleBounds.top}) strictly below top bar bottom (${handleBounds.bottom})",
                titleBounds.top >= handleBounds.bottom
            )
            val pillCenterY = (pillBounds.top + pillBounds.bottom) / 2f
            val closeCenterY = (closeBounds.top + closeBounds.bottom) / 2f
            assertTrue(
                "Expected close arrow centerY ($closeCenterY) aligned straight with drag pill centerY ($pillCenterY)",
                kotlin.math.abs(closeCenterY.value - pillCenterY.value) <= 2f
            )
            assertTrue(
                "Expected close arrow on the right side of the drag pill (${closeBounds.left} > ${pillBounds.right})",
                closeBounds.left >= pillBounds.right
            )
            assertWithinPane("np_docked_title", paneLeft, paneRight)
            assertWithinPane("np_docked_artist", paneLeft, paneRight)
            assertWithinPane("now_playing_docked_close_button", paneLeft, paneRight)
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

        // Device model label must be unclipped, centered horizontally, and positioned BELOW the mode bar (matching portrait mode)
        val modeBounds = composeRule.onNodeWithTag("np_mode_player", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val outputBounds = composeRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertWithinPane("np_output_device_label", paneLeft, paneRight)
        assertTrue(
            "Expected device model label top (${outputBounds.top}) below mode bar bottom (${modeBounds.bottom})",
            outputBounds.top >= modeBounds.bottom - 2.dp
        )
        // Pinned bottom footer keeps mode bar and device model label strictly inside paneHeight on real & Robolectric layouts.
        assertTrue(
            "Expected mode bar bottom (${modeBounds.bottom}) strictly inside $paneHeight",
            modeBounds.bottom <= paneHeight
        )
        assertTrue(
            "Expected device model label bottom (${outputBounds.bottom}) strictly inside $paneHeight",
            outputBounds.bottom <= paneHeight + 2.dp
        )
        val outputCenterX = (outputBounds.left + outputBounds.right) / 2f
        val paneCenterX = (paneLeft + paneRight) / 2f
        val centerDelta = kotlin.math.abs(outputCenterX.value - paneCenterX.value)
        assertTrue(
            "Expected device model label centered near $paneCenterX (actual center=$outputCenterX)",
            centerDelta <= 16f
        )

        composeRule.onNodeWithTag("now_playing_docked_close_button").assertIsDisplayed().performClick()
        assertTrue("Expected close button to invoke onBack", closeClicks == 1)
    }

    @Test
    fun dockedPlayer_smallLandscapePhone_269x360_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 269.dp, paneHeight = 360.dp, expectCompactHeader = true)
    }

    @Test
    fun dockedPlayer_standardLandscapePhone_287x390_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 287.dp, paneHeight = 390.dp, expectCompactHeader = true)
    }

    @Test
    fun dockedPlayer_narrowestDockedWidth_264x360_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 264.dp, paneHeight = 360.dp, expectCompactHeader = true)
    }

    @Test
    fun dockedPlayer_tabletLandscape_371x800_noClipping() {
        verifyAllDockedControlsFit(paneWidth = 371.dp, paneHeight = 800.dp, expectCompactHeader = false)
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
                        Box(modifier = Modifier.width(287.dp).fillMaxHeight()) {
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

    @Test
    fun inlineLyricTicker_showsAboveProgressBar_advancesWithPlayback_andOpensLyrics() {
        val syncedLyrics = com.sdmusic.app.data.model.MusicLyricsResponse(
            title = track.title,
            artist = track.artist,
            synced = true,
            source = com.sdmusic.app.data.model.LyricsSource.LRCLIB,
            lines = listOf(
                com.sdmusic.app.data.model.SyncedLyricLine(44_000L, 44.0, "Har ek mausam mein"),
                com.sdmusic.app.data.model.SyncedLyricLine(49_000L, 49.0, "Ab itne imtihaan bhi")
            )
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 46.0, durationSec = 183.0))

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(412.dp, 860.dp)) {
                    NowPlayingScreen(
                        playerState = MusicPlayerUiState(
                            activeTrack = track,
                            queue = listOf(track),
                            currentTrackIndex = 0,
                            isPlaying = true,
                            lyricsData = syncedLyrics
                        ),
                        progressStateFlow = progressFlow,
                        prefs = MusicUserPreferences(nowPlayingStyle = NowPlayingStyle.APPLE_MUSIC),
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

        val lyricBounds = composeRule.onNodeWithTag("np_inline_lyric_ticker", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val progressBounds = composeRule.onNodeWithTag("now_playing_progress_bar", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected inline lyric ticker (${lyricBounds.bottom}) strictly above progress bar (${progressBounds.top})",
            lyricBounds.bottom <= progressBounds.top + 2.dp
        )
        assertTrue(
            "Expected small gap between inline lyric ticker (${lyricBounds.bottom}) and progress bar (${progressBounds.top})",
            progressBounds.top - lyricBounds.bottom <= 4.dp
        )

        // Advance playback to line 2
        progressFlow.value = PlaybackProgressState(currentTimeSec = 50.0, durationSec = 183.0)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("np_inline_lyric_ticker").assertIsDisplayed()

        // Tapping the inline lyric line switches to full Lyrics mode
        composeRule.onNodeWithTag("np_inline_lyric_ticker").performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Expected inline lyric ticker to hide after entering full Lyrics mode",
            composeRule.onAllNodesWithTag("np_inline_lyric_ticker").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun dockedPlayer_queueAndLyricsTabs_hideUpperSection_keepBottomBarVisible() {
        val queueTracks = (1..6).map { idx ->
            QueueTrack(
                videoId = "q_trk_$idx",
                title = "Queue Song $idx",
                artist = "Artist $idx",
                thumbnail = "",
                duration = "3:00",
                durationSeconds = 180
            )
        }
        val syncedLyrics = com.sdmusic.app.data.model.MusicLyricsResponse(
            title = queueTracks.first().title,
            artist = queueTracks.first().artist,
            synced = true,
            source = com.sdmusic.app.data.model.LyricsSource.LRCLIB,
            lines = listOf(
                com.sdmusic.app.data.model.SyncedLyricLine(0L, 0.0, "Line one of the song"),
                com.sdmusic.app.data.model.SyncedLyricLine(5_000L, 5.0, "Line two of the song"),
                com.sdmusic.app.data.model.SyncedLyricLine(10_000L, 10.0, "Line three of the song")
            )
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 2.0, durationSec = 180.0))
        val paneWidth = 287.dp
        val paneHeight = 390.dp

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(paneWidth, paneHeight)) {
                    NowPlayingScreen(
                        playerState = MusicPlayerUiState(
                            activeTrack = queueTracks.first(),
                            queue = queueTracks,
                            currentTrackIndex = 0,
                            isPlaying = true,
                            lyricsData = syncedLyrics
                        ),
                        progressStateFlow = progressFlow,
                        prefs = MusicUserPreferences(nowPlayingStyle = NowPlayingStyle.APPLE_MUSIC),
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
                        isDockedSidePane = true
                    )
                }
            }
        }

        // Start on Player view
        composeRule.onNodeWithTag("now_playing_compact_docked_layout").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_progress_bar", useUnmergedTree = true).assertIsDisplayed()

        // Tap Queue icon -> hides upper header & playback deck, Queue fills top area, bottom bar & device model stay visible
        composeRule.onNodeWithTag("np_mode_queue", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("now_playing_compact_docked_layout").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("now_playing_progress_bar", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("now_playing_play_pause_button", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        val queueTopPill = composeRule.onNodeWithTag("queue_pill_info", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("Expected queue pills right below top 48dp bar (actual top=${queueTopPill.top})", queueTopPill.top <= 64.dp)
        val queueModeBottom = composeRule.onNodeWithTag("np_mode_queue", useUnmergedTree = true).getUnclippedBoundsInRoot().bottom
        val queueOutputBottom = composeRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true).getUnclippedBoundsInRoot().bottom
        assertTrue("Expected bottom mode bar visible in Queue mode ($queueModeBottom <= $paneHeight)", queueModeBottom <= paneHeight)
        assertTrue("Expected device model visible in Queue mode ($queueOutputBottom <= $paneHeight)", queueOutputBottom <= paneHeight + 2.dp)

        // Tap Lyrics icon -> hides upper header & playback deck, Lyrics fills pane, bottom bar & device model stay visible
        composeRule.onNodeWithTag("np_mode_lyrics", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("now_playing_progress_bar", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("now_playing_play_pause_button", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        val lyricsModeBottom = composeRule.onNodeWithTag("np_mode_lyrics", useUnmergedTree = true).getUnclippedBoundsInRoot().bottom
        val lyricsOutputBottom = composeRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true).getUnclippedBoundsInRoot().bottom
        assertTrue("Expected bottom mode bar visible in Lyrics mode ($lyricsModeBottom <= $paneHeight)", lyricsModeBottom <= paneHeight)
        assertTrue("Expected device model visible in Lyrics mode ($lyricsOutputBottom <= $paneHeight)", lyricsOutputBottom <= paneHeight + 2.dp)

        // Tap Headphones/Player icon -> restores full compact docked Player controls
        composeRule.onNodeWithTag("np_mode_player", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("now_playing_compact_docked_layout").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_progress_bar", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun dockedPlayer_audioOutputSheet_staysConfinedInsidePlayerPane() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 180.0))
        val paneWidth = 287.dp
        val fullWidth = 844.dp
        val fullHeight = 390.dp
        val paneLeft = fullWidth - paneWidth

        composeRule.setContent {
            SdMusicTheme {
                Row(modifier = Modifier.size(fullWidth, fullHeight)) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight())
                    Box(modifier = Modifier.width(paneWidth).fillMaxHeight()) {
                        NowPlayingScreen(
                            playerState = MusicPlayerUiState(
                                activeTrack = track,
                                queue = listOf(track),
                                currentTrackIndex = 0,
                                isPlaying = true
                            ),
                            progressStateFlow = progressFlow,
                            prefs = MusicUserPreferences(nowPlayingStyle = NowPlayingStyle.APPLE_MUSIC),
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
                            isDockedSidePane = true
                        )
                    }
                }
            }
        }

        // Open audio output popup from the bottom device label
        composeRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        val sheetBounds = composeRule.onNodeWithTag("audio_output_docked_sheet", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected docked audio output sheet left (${sheetBounds.left}) >= player pane left ($paneLeft)",
            sheetBounds.left >= paneLeft - 1.dp
        )
        assertTrue(
            "Expected docked audio output sheet right (${sheetBounds.right}) <= fullWidth ($fullWidth)",
            sheetBounds.right <= fullWidth + 1.dp
        )
        assertTrue(
            "Expected docked audio output sheet bottom (${sheetBounds.bottom}) <= fullHeight ($fullHeight)",
            sheetBounds.bottom <= fullHeight + 1.dp
        )

        // Tap the scrim inside the player pane to dismiss
        composeRule.onNodeWithTag("audio_output_bottom_sheet_scrim", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Expected docked audio output sheet to close after tapping scrim",
            composeRule.onAllNodesWithTag("audio_output_docked_sheet", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun miniPlayerBar_landscapeTapWithThumbWobble_stillOpensNowPlaying() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 180.0))
        var openCount = 0
        var nextCount = 0
        var prevCount = 0

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.width(460.dp)) {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = track, isPlaying = true),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = { openCount++ },
                        onTogglePlayPause = {},
                        onNext = { nextCount++ },
                        onPrevious = { prevCount++ },
                        isLandscape = true
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val miniBar = composeRule.onNodeWithTag("mini_player_glass_bar")
        miniBar.performTouchInput {
            val wobblePx = 12.dp.toPx()
            val start = Offset(width * 0.25f, centerY)
            down(start)
            moveBy(Offset(wobblePx, 2f))
            up()
        }
        composeRule.waitForIdle()

        assertEquals("Expected tap with 12dp thumb wobble to open Now Playing", 1, openCount)
        assertEquals(0, nextCount)
        assertEquals(0, prevCount)
    }

    @Test
    fun miniPlayerBar_landscape460dp_hidesSkipButtonsForWideTapTarget() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 180.0))

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.width(460.dp)) {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = track, isPlaying = true),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        isLandscape = true
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mini_player_glass_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_like_button").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_play_pause_button").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_close_button").assertIsDisplayed()
        assertTrue(
            "Expected skip-prev button hidden at 460dp so title/artwork tap target stays wide",
            composeRule.onAllNodesWithTag("mini_player_prev_button").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "Expected skip-next button hidden at 460dp so title/artwork tap target stays wide",
            composeRule.onAllNodesWithTag("mini_player_next_button").fetchSemanticsNodes().isEmpty()
        )
    }
}
