package com.sdmusic.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class SettingsScreenBackgroundPlaybackTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun backgroundPlaybackToggle_displaysUnderContentAndAudioAndUpdatesOnClick() {
        var latestValue: Boolean? = null
        var prefsState by mutableStateOf(MusicUserPreferences(keepPlaybackWhenAppClosed = true))

        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = prefsState,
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
                    onSelectAppIconStyle = {},
                    onSelectLyricsStyle = {},
                    onSetAnimatedLyricsBackground = {},
                    onSetPulseToTheBeat = {},
                    onSetEndlessQueue = {},
                    onSetKeepPlaybackWhenAppClosed = { enabled ->
                        latestValue = enabled
                        prefsState = prefsState.copy(keepPlaybackWhenAppClosed = enabled)
                    },
                    onSelectAudioQuality = {},
                    onSelectLyricsProvider = {},
                    onRefreshFeed = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasTestTag("settings_background_playback_toggle"))

        composeRule.onNodeWithTag("settings_background_playback_toggle")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Keep playing music when closed from Recents", substring = true)

        composeRule.onNodeWithTag("settings_background_playback_toggle")
            .performClick()

        composeRule.waitForIdle()
        assertEquals(false, latestValue)
        composeRule.onNodeWithTag("settings_background_playback_toggle")
            .assertTextContains("Stop music and close player when removed from Recents", substring = true)

        composeRule.onNodeWithTag("settings_background_playback_toggle")
            .performClick()

        composeRule.waitForIdle()
        assertEquals(true, latestValue)
    }

    @Test
    fun backgroundPlaybackToggle_matchesSettingsSearchFilter() {
        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = MusicUserPreferences(keepPlaybackWhenAppClosed = true),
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
                    onSelectAppIconStyle = {},
                    onSelectLyricsStyle = {},
                    onSetAnimatedLyricsBackground = {},
                    onSetPulseToTheBeat = {},
                    onSetEndlessQueue = {},
                    onSetKeepPlaybackWhenAppClosed = {},
                    onSelectAudioQuality = {},
                    onSelectLyricsProvider = {},
                    onRefreshFeed = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_search_field").performTextInput("close")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_background_playback_toggle")
            .assertIsDisplayed()
    }
}
