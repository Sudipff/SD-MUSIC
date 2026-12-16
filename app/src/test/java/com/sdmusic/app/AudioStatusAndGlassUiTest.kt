package com.sdmusic.app

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class AudioStatusAndGlassUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun streamQualityDefaultRemainsUnchangedAt64Kbps() {
        assertEquals(64, MusicUserPreferences().preferredAudioQuality)
    }

    @Test
    fun userLibraryRepository_persistsAndSyncsTrackAudioStatuses() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val client = OkHttpClient()
        val repo = UserLibraryRepository(context, client)

        repo.markTrackUnplayableLocal("vid_bad_1")
        repo.markTrackUnplayableLocal("vid_bad_2")
        assertTrue("vid_bad_1" in repo.state.value.unplayableVideoIds)
        assertTrue("vid_bad_2" in repo.state.value.unplayableVideoIds)

        val merged = repo.applyTrackAudioStatusesFromFirebase(
            statusMap = mapOf(
                "vid_bad_1" to "playable",
                "vid_cloud_bad" to "unplayable"
            ),
            ownerUid = "test-user"
        )
        assertFalse("vid_bad_1" in merged)
        assertTrue("vid_bad_2" in merged)
        assertTrue("vid_cloud_bad" in merged)

        repo.markTrackPlayableLocal("vid_bad_2")
        assertFalse("vid_bad_2" in repo.state.value.unplayableVideoIds)

        val reloadedRepo = UserLibraryRepository(context, client)
        reloadedRepo.loadFromDisk()
        assertTrue("vid_cloud_bad" in reloadedRepo.state.value.unplayableVideoIds)
        assertFalse("vid_bad_1" in reloadedRepo.state.value.unplayableVideoIds)
    }

    @Test
    fun glassNavigationHeaderAndMiniPlayer_renderWithoutGlowArtifacts() {
        val sampleTrack = QueueTrack(
            videoId = "glassTrack01",
            title = "Transparent Glass Song",
            artist = "Glass Artist"
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState())

        composeRule.setContent {
            SdMusicTheme {
                val blurState = rememberBackdropBlurState()
                Column(modifier = Modifier.fillMaxSize()) {
                    LiquidGlassTopHeaderBar(
                        backdropBlurState = blurState
                    ) {
                        Text("Header Title")
                    }
                    GlossyGlassSurface(backdropBlurState = blurState) {
                        Text("Glass Content")
                    }
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(
                            activeTrack = sampleTrack,
                            isPlaying = true
                        ),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        backdropBlurState = blurState
                    )
                    LiquidBottomNavBar(
                        activeTab = BottomNavTab.HOME,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectLibrary = {},
                        onSelectSearch = {},
                        backdropBlurState = blurState
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Header Title").assertIsDisplayed()
        composeRule.onNodeWithText("Glass Content").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_glass_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("liquid_bottom_nav_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_home").assertIsDisplayed()
    }
}
