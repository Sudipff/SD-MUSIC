package com.sdmusic.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.platform.AppIconSwitcher
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.AppIconStyle
import com.sdmusic.app.data.model.LyricsSource
import com.sdmusic.app.data.model.MusicLyricsResponse
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.SyncedLyricLine
import com.sdmusic.app.data.model.MusicArtistMetadataCard
import com.sdmusic.app.data.model.MusicHomeShelf
import com.sdmusic.app.data.model.MusicHomeShelfId
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.MusicTrackMetadataCard
import com.sdmusic.app.data.model.MusicTrackMetadataResponse
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NowPlayingStylesAndAppIconTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleTrack = QueueTrack(
        videoId = "trk_style_test",
        title = "Midnight Echo",
        artist = "Nova Pulse",
        thumbnail = "",
        duration = "3:30"
    )

    private fun samplePlayerState() = MusicPlayerUiState(
        activeTrack = sampleTrack,
        queue = listOf(sampleTrack),
        currentTrackIndex = 0,
        isPlaying = false,
        streamLoading = false,
        isBuffering = false
    )

    @Test
    fun nowPlayingStyle_defaultsToAppleMusicAndContainsAllFiveStyles() {
        assertEquals(NowPlayingStyle.APPLE_MUSIC, MusicUserPreferences().nowPlayingStyle)
        assertEquals(NowPlayingStyle.APPLE_MUSIC, NowPlayingStyle.fromValue(null))
        assertEquals(NowPlayingStyle.APPLE_MUSIC, NowPlayingStyle.fromValue("unknown_style"))
        assertEquals(
            setOf(
                NowPlayingStyle.APPLE_MUSIC,
                NowPlayingStyle.CLASSIC,
                NowPlayingStyle.MATERIAL_3,
                NowPlayingStyle.EXPRESSIVE,
                NowPlayingStyle.SOUNDCLOUD
            ),
            NowPlayingStyle.entries.toSet()
        )
    }

    @Test
    fun nowPlayingScreen_switchesImmediatelyAcrossAllFiveStyles() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 42.0, durationSec = 210.0))
        var prefsState by mutableStateOf(
            MusicUserPreferences(
                nowPlayingStyle = NowPlayingStyle.APPLE_MUSIC,
                animatedLyricsBackground = false,
                pulseToTheBeat = false
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = samplePlayerState(),
                    progressStateFlow = progressFlow,
                    prefs = prefsState,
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

        NowPlayingStyle.entries.forEach { style ->
            composeRule.runOnIdle {
                prefsState = prefsState.copy(nowPlayingStyle = style)
            }
            composeRule.onNodeWithTag("now_playing_style_${style.value}").assertIsDisplayed()
            composeRule.onNodeWithTag("now_playing_play_pause_button").assertIsDisplayed()
            composeRule.onNodeWithTag("now_playing_progress_bar").assertIsDisplayed()
        }
    }

    @Test
    fun nowPlayingScreen_animatedLyricsBackgroundToggleControlsBackdropLayer() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 20.0, durationSec = 200.0))
        var animatedEnabled by mutableStateOf(true)
        var isPlayingNow by mutableStateOf(true)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = samplePlayerState().copy(isPlaying = isPlayingNow),
                    progressStateFlow = progressFlow,
                    prefs = MusicUserPreferences(
                        animatedLyricsBackground = animatedEnabled,
                        pulseToTheBeat = false
                    ),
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

        composeRule.mainClock.advanceTimeByFrame()
        // Must NOT appear on the main Player screen
        assertTrue(
            composeRule.onAllNodesWithTag("now_playing_animated_lyrics_backdrop")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Switch to Lyrics mode while playing — animated lyrics background should appear
        composeRule.onNodeWithTag("np_mode_lyrics").performClick()
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("now_playing_animated_lyrics_backdrop").assertExists()

        // Pause playback — animated lyrics background must disappear while paused
        composeRule.runOnUiThread { isPlayingNow = false }
        composeRule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue(
            composeRule.onAllNodesWithTag("now_playing_animated_lyrics_backdrop")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Resume playback — animated lyrics background reappears
        composeRule.runOnUiThread { isPlayingNow = true }
        composeRule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("now_playing_animated_lyrics_backdrop").assertExists()

        // Toggle setting off — backdrop disappears
        composeRule.runOnUiThread { animatedEnabled = false }
        composeRule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue(
            composeRule.onAllNodesWithTag("now_playing_animated_lyrics_backdrop")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Turn setting back on — backdrop reappears in Lyrics mode
        composeRule.runOnUiThread { animatedEnabled = true }
        composeRule.runOnUiThread { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("now_playing_animated_lyrics_backdrop").assertExists()

        // Leave Lyrics mode for Queue — backdrop must disappear
        composeRule.onNodeWithTag("np_mode_queue").performClick()
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.mainClock.advanceTimeBy(450L)
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue(
            composeRule.onAllNodesWithTag("now_playing_animated_lyrics_backdrop")
                .fetchSemanticsNodes()
                .isEmpty()
        )
    }

    @Test
    fun nowPlayingScreen_lyricsHeaderCard_clicksOpenSourcePlaylist() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 180.0))
        var openedSourceCount = 0

        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = samplePlayerState().copy(
                        isPlaying = true,
                        activeParentId = "upl:my_list_1"
                    ),
                    progressStateFlow = progressFlow,
                    prefs = MusicUserPreferences(animatedLyricsBackground = false, pulseToTheBeat = false),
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
                    onOpenSourcePlaylist = { openedSourceCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("np_mode_lyrics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("np_lyrics_source_card").assertIsDisplayed().performClick()
        assertEquals(1, openedSourceCount)
    }

    @Test
    fun homeDiscoverScreen_removesNowPlayingAndArtistInformationCards() {
        val activeSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = sampleTrack.videoId,
            title = sampleTrack.title,
            subtitle = sampleTrack.artist,
            thumbnail = ""
        )
        val uiState = MusicBrowserUiState(
            recLoadingInitial = false,
            songMixes = listOf(activeSong),
            homeSections = listOf(
                MusicHomeShelf(
                    id = MusicHomeShelfId.SPEED_DIAL,
                    title = "Speed dial",
                    items = listOf(activeSong)
                )
            )
        )
        val richMetadata = MusicTrackMetadataResponse(
            videoId = sampleTrack.videoId,
            track = MusicTrackMetadataCard(
                videoId = sampleTrack.videoId,
                title = sampleTrack.title,
                subtitle = sampleTrack.artist
            ),
            artist = MusicArtistMetadataCard(
                browseId = "UC_TEST_ARTIST",
                name = sampleTrack.artist,
                description = "A detailed artist biography that should not show on Home."
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = uiState,
                    libraryState = UserLibraryState(),
                    authUser = null,
                    activeVideoId = sampleTrack.videoId,
                    activeParentId = null,
                    isPlaying = true,
                    activeTrackMetadata = richMetadata,
                    activeTrackMetadataLoading = false,
                    prefs = MusicUserPreferences(),
                    onSelectMood = {},
                    onRefreshPrepend = {},
                    onRetryDiscovery = {},
                    onLoadMore = {},
                    onLoadMoreSpotlight = {},
                    onItemClick = { _, _ -> },
                    onPlayAllMixes = {},
                    onAddToQueue = {},
                    onOpenTrackMenu = {},
                    onOpenArtist = { _, _ -> },
                    onOpenAlbum = { _, _ -> },
                    onOpenAccount = {},
                    onOpenListenTogether = {},
                    onOpenSettings = {},
                    onRetrySpotlightMetadata = {}
                )
            }
        }

        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("home_spotlight_track_card").fetchSemanticsNodes().isEmpty())
        assertTrue(
            composeRule.onAllNodes(androidx.compose.ui.test.hasText("Artist Information", substring = true))
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodes(androidx.compose.ui.test.hasText("NOW PLAYING"))
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
    fun nowPlayingScreen_syncedLyricsAnimateAdvanceSeek_andVisualizerRendersWhilePlaying() {
        val sampleLines = listOf(
            SyncedLyricLine(timeMs = 0L, timeSec = 0.0, text = "First glowing line"),
            SyncedLyricLine(timeMs = 4_000L, timeSec = 4.0, text = "Second drifting line"),
            SyncedLyricLine(timeMs = 8_000L, timeSec = 8.0, text = "Third fading line"),
            SyncedLyricLine(timeMs = 12_000L, timeSec = 12.0, text = "Fourth blurred line")
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 1.0, durationSec = 120.0))
        var lastSeekSec = -1.0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = samplePlayerState().copy(
                        isPlaying = true,
                        lyricsData = MusicLyricsResponse(
                            title = sampleTrack.title,
                            artist = sampleTrack.artist,
                            synced = true,
                            source = LyricsSource.LRCLIB,
                            lines = sampleLines,
                            plainLyrics = sampleLines.joinToString("\n") { it.text }
                        )
                    ),
                    progressStateFlow = progressFlow,
                    prefs = MusicUserPreferences(
                        animatedLyricsBackground = true,
                        pulseToTheBeat = false
                    ),
                    isLiked = false,
                    onToggleLike = {},
                    onOpenTrackMenu = {},
                    onOpenAddToPlaylist = {},
                    onBack = {},
                    onSeek = { lastSeekSec = it },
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

        composeRule.mainClock.advanceTimeByFrame()
        // Backdrop must be hidden while on the Player screen
        assertTrue(
            composeRule.onAllNodesWithTag("now_playing_animated_lyrics_backdrop")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Switch to Lyrics mode
        composeRule.onNodeWithTag("np_mode_lyrics").performClick()
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithTag("synced_lyrics_list").assertIsDisplayed()
        composeRule.onNodeWithTag("synced_lyric_line_0").assertExists()
        composeRule.onNodeWithTag("synced_lyric_line_1").assertExists()
        composeRule.onNodeWithTag("now_playing_animated_lyrics_backdrop").assertExists()

        // Advance playback to activate the next line and allow spring scroll & blur transitions to settle
        progressFlow.value = PlaybackProgressState(currentTimeSec = 5.0, durationSec = 120.0)
        composeRule.mainClock.advanceTimeBy(1_600L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("synced_lyric_line_1").assertIsDisplayed()

        // Tap a lyric line to seek
        composeRule.onNodeWithTag("synced_lyric_line_2").performClick()
        composeRule.mainClock.advanceTimeBy(150L)
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(8.0, lastSeekSec, 0.05)
    }

    @Test
    fun appIconSwitcher_enablesOnlySelectedLauncherAlias_andIsIdempotent() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        AppIconStyle.entries.forEach { selectedStyle ->
            val firstChanged = AppIconSwitcher.apply(context, selectedStyle)
            assertTrue("Expected initial switch to $selectedStyle to apply changes", firstChanged)
            assertTrue(AppIconSwitcher.isStyleActive(context, selectedStyle))

            // Re-applying the already active icon style must be a no-op to prevent duplicate shortcuts.
            val secondChanged = AppIconSwitcher.apply(context, selectedStyle)
            assertFalse("Re-applying active $selectedStyle must not re-toggle launcher components", secondChanged)

            val enabledCount = AppIconStyle.entries.count { candidate ->
                val component = AppIconSwitcher.componentNameFor(context, candidate)
                pm.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            assertEquals("Exactly one launcher alias should be enabled", 1, enabledCount)

            AppIconStyle.entries.forEach { candidate ->
                val component = AppIconSwitcher.componentNameFor(context, candidate)
                val expectedState = if (candidate == selectedStyle) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                assertEquals(
                    "Expected ${candidate.name} alias state when $selectedStyle is active",
                    expectedState,
                    pm.getComponentEnabledSetting(component)
                )
            }
        }
    }

    @Test
    fun settingsScreen_appIconDialogDisplaysVisualPreviewsNextToEachOption() {
        var selectedStyle by mutableStateOf(AppIconStyle.LIQUID_GLASS)

        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = MusicUserPreferences(appIconStyle = selectedStyle),
                    authState = AuthUiState(),
                    libraryState = UserLibraryState(),
                    hasMiniPlayer = false,
                    onBack = {},
                    onOpenAccount = {},
                    onSignOut = {},
                    onUpdateDisplayName = {},
                    onSyncLibraryNow = {},
                    onSelectSearchSource = {},
                    onToggleLanguage = {},
                    onResetLanguages = {},
                    onSelectThemeMode = {},
                    onSelectNowPlayingStyle = {},
                    onSelectAppIconStyle = { selectedStyle = it },
                    onSelectLyricsStyle = {},
                    onSetAnimatedLyricsBackground = {},
                    onSetPulseToTheBeat = {},
                    onSetEndlessQueue = {},
                    onSelectAudioQuality = {},
                    onSelectLyricsProvider = {},
                    onRefreshFeed = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasAnyDescendant(hasTestTag("settings_app_icon_row")))
        composeRule.onNodeWithTag("settings_app_icon_row").performClick()
        composeRule.waitForIdle()

        AppIconStyle.entries.forEach { style ->
            composeRule.onNodeWithTag("app_icon_option_${style.value}")
                .assertIsDisplayed()
                .assertTextContains(style.label)
            composeRule.onNodeWithTag("app_icon_preview_${style.value}", useUnmergedTree = true)
                .assertIsDisplayed()
        }

        composeRule.onNodeWithTag("app_icon_option_${AppIconStyle.INDIGO_GLOW.value}").performClick()
        composeRule.waitForIdle()
        assertEquals(AppIconStyle.INDIGO_GLOW, selectedStyle)
    }
}
