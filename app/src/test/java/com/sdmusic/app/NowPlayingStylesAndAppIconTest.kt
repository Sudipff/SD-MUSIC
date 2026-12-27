package com.sdmusic.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.platform.AppIconSwitcher
import com.sdmusic.app.data.model.AppIconStyle
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.data.model.QueueTrack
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

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = samplePlayerState(),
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
        composeRule.onNodeWithTag("now_playing_animated_lyrics_backdrop").assertExists()

        composeRule.runOnUiThread { animatedEnabled = false }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue(
            composeRule.onAllNodesWithTag("now_playing_animated_lyrics_backdrop")
                .fetchSemanticsNodes()
                .isEmpty()
        )
    }

    @Test
    fun appIconSwitcher_enablesOnlySelectedLauncherAlias() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager

        AppIconStyle.entries.forEach { selectedStyle ->
            AppIconSwitcher.apply(context, selectedStyle)
            AppIconStyle.entries.forEach { candidate ->
                val component = ComponentName(context.packageName, AppIconSwitcher.aliasNameFor(candidate))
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
}
