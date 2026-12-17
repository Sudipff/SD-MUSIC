package com.sdmusic.app

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.screens.LoginScreen
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.theme.GlossyGlassSurface
import com.sdmusic.app.ui.theme.LiquidGlassTopHeaderBar
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun playerSupportsWideRangeOfAdaptiveAndProgressiveAudioFormats() {
        // Adaptive manifests (HLS, DASH, SmoothStreaming)
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            MusicPlayerController.resolveAdaptiveManifestMimeType("application/vnd.apple.mpegurl", "https://cdn.example/live/master")
        )
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            MusicPlayerController.resolveAdaptiveManifestMimeType("audio/mp4", "https://cdn.example/audio.m3u8?token=abc")
        )
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            MusicPlayerController.resolveAdaptiveManifestMimeType("", "https://cdn.example/stream.mpd")
        )
        assertEquals(
            MimeTypes.APPLICATION_SS,
            MusicPlayerController.resolveAdaptiveManifestMimeType("", "https://cdn.example/track.ism/Manifest")
        )
        // Progressive streams stay null so DefaultExtractorsFactory sniffs exact audio container bytes
        assertNull(MusicPlayerController.resolveAdaptiveManifestMimeType("audio/flac", "https://cdn.example/track.flac"))
        assertNull(MusicPlayerController.resolveAdaptiveManifestMimeType("audio/mpeg", "https://cdn.example/track.mp3"))
        assertNull(MusicPlayerController.resolveAdaptiveManifestMimeType("audio/ogg", "https://cdn.example/track.ogg"))
        assertNull(MusicPlayerController.resolveAdaptiveManifestMimeType("audio/wav", "https://cdn.example/track.wav"))

        // Local file extension -> MIME inference
        assertEquals(MimeTypes.AUDIO_FLAC, MusicPlayerController.inferAudioMimeTypeFromPath("song.flac"))
        assertEquals(MimeTypes.AUDIO_WAV, MusicPlayerController.inferAudioMimeTypeFromPath("song.wav"))
        assertEquals(MimeTypes.AUDIO_OPUS, MusicPlayerController.inferAudioMimeTypeFromPath("song.opus"))
        assertEquals(MimeTypes.AUDIO_OGG, MusicPlayerController.inferAudioMimeTypeFromPath("song.ogg"))
        assertEquals(MimeTypes.AUDIO_MPEG, MusicPlayerController.inferAudioMimeTypeFromPath("song.mp3"))
        assertEquals(MimeTypes.AUDIO_WEBM, MusicPlayerController.inferAudioMimeTypeFromPath("song.webm"))
        assertEquals(MimeTypes.AUDIO_MATROSKA, MusicPlayerController.inferAudioMimeTypeFromPath("song.mka"))
        assertEquals(MimeTypes.AUDIO_AMR, MusicPlayerController.inferAudioMimeTypeFromPath("song.amr"))
        assertEquals(MimeTypes.AUDIO_MP4, MusicPlayerController.inferAudioMimeTypeFromPath("song.m4a"))

        // Verify DefaultMediaSourceFactory with CBR-seeking extractors creates sources for HLS, DASH, SS, RTSP, and progressive audio
        val context = ApplicationProvider.getApplicationContext<Context>()
        val factory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context),
            DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        )
        listOf(
            "https://example.com/audio.m3u8" to MimeTypes.APPLICATION_M3U8,
            "https://example.com/audio.mpd" to MimeTypes.APPLICATION_MPD,
            "https://example.com/audio.ism/Manifest" to MimeTypes.APPLICATION_SS,
            "rtsp://example.com/audio" to MimeTypes.APPLICATION_RTSP,
            "https://example.com/audio.flac" to null,
            "https://example.com/audio.mp3" to null,
            "https://example.com/audio.ogg" to null,
            "https://example.com/audio.wav" to null
        ).forEach { (uri, mime) ->
            val item = MediaItem.Builder().setUri(uri).apply { if (mime != null) setMimeType(mime) }.build()
            assertNotNull("Expected MediaSource for $uri", factory.createMediaSource(item))
        }
    }

    @Test
    fun nowPlayingScreen_displaysContainedHeroArtworkInsideFrameWithBlurredBackdrop() {
        val sampleTrack = QueueTrack(
            videoId = "heroArt01",
            title = "Album Fit Song",
            artist = "Cover Artist",
            thumbnail = "https://example.com/cover.jpg"
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState())

        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = MusicPlayerUiState(
                        activeTrack = sampleTrack,
                        isPlaying = false
                    ),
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
        composeRule.onNodeWithTag("now_playing_root").assertIsDisplayed()
        composeRule.onNodeWithTag("now_playing_hero_artwork").assertIsDisplayed()
        composeRule.onNodeWithText("Album Fit Song").assertIsDisplayed()
    }

    @Test
    fun loginScreen_displaysUpdatedAppIcon() {
        composeRule.setContent {
            SdMusicTheme {
                LoginScreen(
                    authState = AuthUiState(),
                    hasMiniPlayer = false,
                    onBack = {},
                    onGoogleSignIn = {},
                    onSignOut = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_app_icon").assertIsDisplayed()
        composeRule.onNodeWithText("SD MUSIC").assertIsDisplayed()
    }

    @Test
    fun settingsScreen_displaysUpdatedAppIconOnIconAndUpdateRows() {
        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = MusicUserPreferences(),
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
                    onSelectAudioQuality = {},
                    onSelectLyricsProvider = {},
                    onRefreshFeed = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasAnyDescendant(hasTestTag("settings_app_icon_row")))
        composeRule.onNodeWithTag("settings_app_icon_preview", useUnmergedTree = true)
            .assertIsDisplayed()

        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasAnyDescendant(hasTestTag("settings_updates_row")))
        composeRule.onNodeWithTag("settings_about_app_icon", useUnmergedTree = true)
            .assertIsDisplayed()
    }
}
