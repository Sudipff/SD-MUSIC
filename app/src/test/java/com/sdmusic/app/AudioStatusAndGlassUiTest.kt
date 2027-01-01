package com.sdmusic.app

import android.content.Context
import android.os.VibrationEffect
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ApplicationProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.auth.AuthUser
import com.sdmusic.app.data.cache.StorageCacheManager
import com.sdmusic.app.data.firestore.ListenTogetherParticipant
import com.sdmusic.app.data.firestore.ListenTogetherRole
import com.sdmusic.app.data.firestore.ListenTogetherRoomDoc
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicAudioStreamOption
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.MusicStreamResponse
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.screens.ListenTogetherScreen
import com.sdmusic.app.ui.screens.LoginScreen
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.viewmodel.ListenTogetherUiState
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import com.sdmusic.app.ui.theme.AppHapticFeedback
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

    @Test
    fun miniPlayerBar_positionsLikeLeftPlayMiddleCloseRightWithEqualSpacingAndDismisses() {
        val sampleTrack = QueueTrack(
            videoId = "miniClose01",
            title = "Midnight Song",
            artist = "Test Artist"
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState())
        var dismissedCount = 0

        composeRule.setContent {
            SdMusicTheme {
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
                    onDismiss = { dismissedCount++ }
                )
            }
        }

        composeRule.waitForIdle()
        val likeNode = composeRule.onNodeWithTag("mini_player_like_button")
        val playNode = composeRule.onNodeWithTag("mini_player_play_pause_button")
        val closeNode = composeRule.onNodeWithTag("mini_player_close_button")

        likeNode.assertIsDisplayed()
        playNode.assertIsDisplayed()
        closeNode.assertIsDisplayed()

        val likeBounds = likeNode.getUnclippedBoundsInRoot()
        val playBounds = playNode.getUnclippedBoundsInRoot()
        val closeBounds = closeNode.getUnclippedBoundsInRoot()

        val likeCenterX = (likeBounds.left + likeBounds.right).value / 2f
        val playCenterX = (playBounds.left + playBounds.right).value / 2f
        val closeCenterX = (closeBounds.left + closeBounds.right).value / 2f

        assertTrue("Like must be left of Play/Pause", likeCenterX < playCenterX)
        assertTrue("Play/Pause must be left of Close", playCenterX < closeCenterX)
        assertEquals(
            "Like->Play and Play->Close spacing should be equal",
            playCenterX - likeCenterX,
            closeCenterX - playCenterX,
            2f
        )
        assertEquals(0, dismissedCount)
        closeNode.performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissedCount)
    }

    @Test
    fun userLibraryRepository_capsListeningHistoryAt100AndDeletesOldestEntries() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserLibraryRepository(context, OkHttpClient())
        repo.clearHistory(null)

        for (i in 1..105) {
            repo.recordHistory(
                track = QueueTrack(
                    videoId = "hist_$i",
                    title = "Song $i",
                    artist = "Artist $i"
                ),
                session = null
            )
        }

        val history = repo.state.value.history
        assertEquals(100, history.size)
        assertEquals("hist_105", history.first().track.videoId)
        assertEquals("hist_6", history.last().track.videoId)
        val ids = history.map { it.track.videoId }.toSet()
        for (evicted in 1..5) {
            assertFalse("hist_$evicted should have been removed", "hist_$evicted" in ids)
        }

        val cloudEntries = (1..115).map { idx ->
            HistoryEntry(
                track = QueueTrack(
                    videoId = "cloud_$idx",
                    title = "Cloud Song $idx",
                    artist = "Cloud Artist"
                ),
                playedAtMs = idx.toLong() * 1_000L,
                playCount = 1
            )
        }
        repo.replaceHistoryFromFirebase(cloudEntries, ownerUid = "test-user")
        assertEquals(100, repo.state.value.history.size)
        assertEquals("cloud_115", repo.state.value.history.first().track.videoId)
        assertEquals("cloud_16", repo.state.value.history.last().track.videoId)

        val reloaded = UserLibraryRepository(context, OkHttpClient())
        reloaded.loadFromDisk()
        assertEquals(100, reloaded.state.value.history.size)
        assertEquals("cloud_115", reloaded.state.value.history.first().track.videoId)
    }

    @Test
    fun libraryScreen_displaysAllListeningHistoryUpTo100WithoutEightSongCutoff() {
        val entries = (1..25).map { idx ->
            HistoryEntry(
                track = QueueTrack(
                    videoId = "lib_hist_$idx",
                    title = "History Track $idx",
                    artist = "History Artist"
                ),
                playedAtMs = (100 - idx).toLong() * 1_000L,
                playCount = 1
            )
        }

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(history = entries),
                    downloadProgress = emptyMap(),
                    authState = AuthUiState(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    onPlayTracks = { _, _ -> },
                    onOpenTrackMenu = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onRemoveFromPlaylist = { _, _ -> },
                    onDeleteDownload = {},
                    onUndoDislike = {},
                    onClearHistory = {},
                    onSyncNow = {},
                    onOpenSettings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_filter_history").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_lazy_column")
            .performScrollToNode(hasText("Listening History (25)"))
        composeRule.onNodeWithText("Listening History (25)").assertIsDisplayed()
        composeRule.onNodeWithTag("library_lazy_column")
            .performScrollToNode(hasText("History Track 25"))
        composeRule.onNodeWithText("History Track 25").assertIsDisplayed()
    }

    @Test
    fun settingsScreen_liquidGlassStartsCollapsedAndExpandsOnDropdownClick() {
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
            .performScrollToNode(hasAnyDescendant(hasTestTag("settings_liquid_glass_row")))

        composeRule.onNodeWithTag("settings_liquid_glass_row").assertIsDisplayed()
        composeRule.onNodeWithText("Liquid Glass Look").assertIsDisplayed()
        composeRule.onNodeWithText("Make the glass clearer or more tinted").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_liquid_glass_dropdown").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_liquid_glass_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_liquid_glass_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_liquid_glass_opacity_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_liquid_glass_reset").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_liquid_glass_dropdown").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_liquid_glass_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_liquid_glass_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_liquid_glass_opacity_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_liquid_glass_reset").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_liquid_glass_value").assertTextEquals("50%")

        composeRule.onNodeWithTag("settings_liquid_glass_dropdown").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_liquid_glass_preview").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_liquid_glass_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_liquid_glass_opacity_slider").assertDoesNotExist()

        // Verify unified slider mapping preserves current default appearance at 50%
        assertEquals(
            0.5f,
            com.sdmusic.app.ui.screens.liquidGlassLookFromPair(
                MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY,
                MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY
            ),
            0.001f
        )
        val defaultPair = com.sdmusic.app.ui.screens.liquidGlassLookToPair(0.5f)
        assertEquals(MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_INTENSITY, defaultPair.first, 0.001f)
        assertEquals(MusicPreferencesRepository.DEFAULT_LIQUID_GLASS_OPACITY, defaultPair.second, 0.001f)
        val clearPair = com.sdmusic.app.ui.screens.liquidGlassLookToPair(0.0f)
        assertEquals(0f, clearPair.first, 0.001f)
        assertEquals(0f, clearPair.second, 0.001f)
        val tintedPair = com.sdmusic.app.ui.screens.liquidGlassLookToPair(1.0f)
        assertEquals(1.5f, tintedPair.first, 0.001f)
        assertEquals(1.0f, tintedPair.second, 0.001f)
    }

    @Test
    fun nowPlayingScreen_bufferBarDoesNotSnapBackwardAfterScrubRelease() {
        val sampleTrack = QueueTrack(
            videoId = "scrubSmooth01",
            title = "Smooth Seek Song",
            artist = "Seek Artist"
        )
        val progressFlow = MutableStateFlow(
            PlaybackProgressState(
                currentTimeSec = 20.0,
                durationSec = 200.0,
                bufferedPercent = 0.25f
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = MusicPlayerUiState(
                        activeTrack = sampleTrack,
                        isPlaying = true
                    ),
                    progressStateFlow = progressFlow,
                    prefs = MusicUserPreferences(),
                    isLiked = false,
                    onToggleLike = {},
                    onOpenTrackMenu = {},
                    onOpenAddToPlaylist = {},
                    onBack = {},
                    onSeek = { sec ->
                        progressFlow.value = progressFlow.value.copy(
                            currentTimeSec = sec,
                            bufferedPercent = maxOf(progressFlow.value.bufferedPercent, (sec / 200.0).toFloat())
                        )
                    },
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
        val progressBar = composeRule.onNodeWithTag("now_playing_progress_bar")
        progressBar.performTouchInput {
            swipeRight(startX = width * 0.15f, endX = width * 0.80f, durationMillis = 120L)
        }
        composeRule.waitForIdle()

        val initialWidthAfterRelease = composeRule.onNodeWithTag("now_playing_buffer_bar")
            .getUnclippedBoundsInRoot().let { it.right - it.left }.value

        // Advance past the old 180ms tween window (~130ms snap-back threshold) and ensure no backward snap
        composeRule.mainClock.advanceTimeBy(140L)
        composeRule.waitForIdle()
        val midWidth = composeRule.onNodeWithTag("now_playing_buffer_bar")
            .getUnclippedBoundsInRoot().let { it.right - it.left }.value

        assertTrue(
            "Buffer bar must never snap backward after finger release ($midWidth vs $initialWidthAfterRelease)",
            midWidth >= initialWidthAfterRelease - 0.5f
        )
    }

    @Test
    fun libraryScreen_displaysPerUserCloudUsageTotalAboveCloudLibrarySyncCard() {
        val sampleTracks = (1..8).map { idx ->
            QueueTrack(
                videoId = "cloud_usage_$idx",
                title = "Cloud Usage Track $idx",
                artist = "Cloud Artist $idx",
                thumbnail = "https://example.com/thumb_$idx.jpg"
            )
        }
        val stateWithData = UserLibraryState(
            likedTracks = sampleTracks,
            likedIds = sampleTracks.mapTo(HashSet()) { it.videoId },
            playlists = listOf(
                UserPlaylist(
                    id = "pl_cloud_1",
                    name = "Favorites Mix",
                    createdAtMs = 1_000L,
                    updatedAtMs = 2_000L,
                    tracks = sampleTracks.take(4)
                )
            ),
            history = sampleTracks.mapIndexed { i, t ->
                HistoryEntry(track = t, playedAtMs = 10_000L - i, playCount = i + 1)
            }
        )

        assertEquals(0L, UserLibraryRepository.estimateUserCloudUsageBytes(null, stateWithData))
        assertEquals(0L, UserLibraryRepository.estimateUserCloudUsageBytes("", stateWithData))

        val baseUserBytes = UserLibraryRepository.estimateUserCloudUsageBytes("user_a", UserLibraryState())
        val populatedUserBytes = UserLibraryRepository.estimateUserCloudUsageBytes("user_a", stateWithData)
        assertTrue("Signed-in user must have positive base cloud usage", baseUserBytes > 0L)
        assertTrue(
            "Populated library must increase cloud usage ($populatedUserBytes vs $baseUserBytes)",
            populatedUserBytes > baseUserBytes
        )

        var authState by mutableStateOf(AuthUiState(user = null, isRestoring = false))
        var libraryState by mutableStateOf(stateWithData)

        composeRule.setContent {
            SdMusicTheme {
                com.sdmusic.app.ui.screens.SettingsScreen(
                    prefs = com.sdmusic.app.data.prefs.MusicUserPreferences(),
                    authState = authState,
                    libraryState = libraryState,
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
        composeRule.onNodeWithTag("settings_library_sync_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("library_cloud_usage_row").assertDoesNotExist()
        composeRule.onNodeWithText("Cloud storage used").assertDoesNotExist()
        composeRule.onNodeWithTag("library_cloud_usage_value", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("0 B").assertIsDisplayed()

        val usageBounds = composeRule.onNodeWithTag("library_cloud_usage_value", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val actionBounds = composeRule.onNodeWithTag("library_sync_action_text", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val syncCardBounds = composeRule.onNodeWithTag("library_sync_card").getUnclippedBoundsInRoot()
        assertTrue(
            "Cloud usage value must sit inside the Cloud Library Sync card to the left of Sign in / Sync",
            usageBounds.top >= syncCardBounds.top &&
                usageBounds.bottom <= syncCardBounds.bottom &&
                usageBounds.right <= actionBounds.left
        )

        authState = AuthUiState(
            user = AuthUser(id = "user_a", email = "usera@example.com", fullName = "User A"),
            isRestoring = false
        )
        composeRule.waitForIdle()

        val expectedFormatted = StorageCacheManager.formatSize(populatedUserBytes)
        assertTrue(
            "Formatted size should be in KB/MB/GB/B: $expectedFormatted",
            expectedFormatted.endsWith("KB") || expectedFormatted.endsWith("MB") || expectedFormatted.endsWith("GB")
        )
        composeRule.onNodeWithText(expectedFormatted).assertIsDisplayed()
        val signedInUsageBounds = composeRule.onNodeWithTag("library_cloud_usage_value", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val syncTextBounds = composeRule.onNodeWithTag("library_sync_action_text", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Cloud usage value must sit to the left of Sync",
            signedInUsageBounds.right <= syncTextBounds.left
        )
    }

    @Test
    fun listenTogetherScreen_showsInlineListenersCardWithoutTopRightConnectPopup() {
        val participants = listOf(
            ListenTogetherParticipant(uid = "host_1", displayName = "Sayan", role = "admin", joinedAtMs = 1_000L),
            ListenTogetherParticipant(uid = "guest_2", displayName = "Aritra", role = "guest", joinedAtMs = 2_000L)
        )
        val roomDoc = ListenTogetherRoomDoc(
            id = "AB3K9M2P",
            roomCode = "AB3K9M2P",
            hostUid = "host_1",
            hostName = "Sayan",
            status = "active",
            playing = true,
            positionMs = 12_000L,
            syncEpochMs = 100_000L,
            playbackSpeed = 1.0,
            syncSeq = 2L,
            lastAction = "play",
            participantUids = listOf("host_1", "guest_2"),
            participants = participants.map { it.toFirestoreMap() }
        )

        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "Sayan",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.ADMIN,
                        roomDoc = roomDoc
                    ),
                    authState = AuthUiState(
                        user = AuthUser(id = "host_1", email = "sayan@example.com", fullName = "Sayan"),
                        isRestoring = false
                    ),
                    playerState = MusicPlayerUiState(),
                    progressState = PlaybackProgressState(),
                    hasMiniPlayer = false,
                    onBack = {},
                    onConnect = {},
                    onDisplayNameChange = {},
                    onJoinCodeChange = {},
                    onCreateRoom = {},
                    onJoinRoom = {},
                    onLeaveRoom = {},
                    onOpenQrScanner = {},
                    onDismissQrScanner = {},
                    onQrCodeScanned = {},
                    onTogglePlayPause = {},
                    onNextTrack = {},
                    onPreviousTrack = {},
                    onSeekToSeconds = {},
                    onResyncGuest = {},
                    onOpenNowPlaying = {},
                    onBrowseMusic = {},
                    onCopyCodeNotice = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_room_card").assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_room_connect_icon").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_connect_popup").assertDoesNotExist()
        composeRule.onNodeWithText("Connected · Host").assertIsDisplayed()
        composeRule.onNodeWithText("Room AB3K9M2P · 2 listening").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_participants_card").assertDoesNotExist()

        composeRule.onNodeWithTag("listen_together_listeners_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_listeners_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Listeners (2/8)").assertIsDisplayed()
        composeRule.onNodeWithText("Sayan (You)").assertIsDisplayed()
        composeRule.onNodeWithText("Aritra").assertIsDisplayed()
    }

    @Test
    fun loginScreen_signOutRequiresConfirmation() {
        var signOutClicks = 0
        composeRule.setContent {
            SdMusicTheme {
                LoginScreen(
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "user_1",
                            email = "user@example.com",
                            fullName = "Test User",
                            provider = "google"
                        )
                    ),
                    hasMiniPlayer = false,
                    onBack = {},
                    onGoogleSignIn = {},
                    onSignOut = { signOutClicks++ }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sign_out_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_sign_out_confirm_dialog").assertIsDisplayed()
        assertEquals(0, signOutClicks)

        composeRule.onNodeWithTag("login_cancel_sign_out_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_sign_out_confirm_dialog").assertDoesNotExist()
        assertEquals(0, signOutClicks)

        composeRule.onNodeWithTag("sign_out_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_confirm_sign_out_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, signOutClicks)
    }

    @Test
    fun miniPlayerAndSearchButton_useCompactWidthAndTouchSafeSizes() {
        val sampleTrack = QueueTrack(
            videoId = "compactMini01",
            title = "Compact Mini Player Song",
            artist = "Test Artist"
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 100.0))

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.width(400.dp)) {
                    Column {
                        MiniPlayerBar(
                            playerState = MusicPlayerUiState(activeTrack = sampleTrack, isPlaying = false),
                            progressStateFlow = progressFlow,
                            isLiked = false,
                            onToggleLike = {},
                            onOpenNowPlaying = {},
                            onTogglePlayPause = {},
                            onNext = {},
                            onPrevious = {},
                            onDismiss = {}
                        )
                        LiquidBottomNavBar(
                            activeTab = BottomNavTab.HOME,
                            onSelectHome = {},
                            onSelectMix = {},
                            onSelectLibrary = {},
                            onSelectSearch = {}
                        )
                    }
                }
            }
        }

        composeRule.waitForIdle()
        val miniBounds = composeRule.onNodeWithTag("mini_player_glass_bar").getUnclippedBoundsInRoot()
        val miniWidthDp = (miniBounds.right - miniBounds.left).value
        val miniHeightDp = (miniBounds.bottom - miniBounds.top).value
        // 400.dp container minus 2 * 14.dp restored outer horizontal padding = 372.dp
        assertTrue("MiniPlayer width should match restored wider width (~372dp) on a 400dp screen (was $miniWidthDp)", miniWidthDp in 368f..376f)
        // More compact height (min 50dp, ~54dp on device; taller under Robolectric stub line metrics)
        assertTrue("MiniPlayer height should be >= 50dp (was $miniHeightDp)", miniHeightDp >= 50f)

        val navPillBounds = composeRule.onNodeWithTag("liquid_bottom_nav_pill").getUnclippedBoundsInRoot()
        val searchCircleBounds = composeRule.onNodeWithTag("bottom_nav_search_circle").getUnclippedBoundsInRoot()
        val navHeightDp = (navPillBounds.bottom - navPillBounds.top).value
        val searchSizeDp = (searchCircleBounds.right - searchCircleBounds.left).value
        assertEquals("Nav pill height should match screenshot 64dp", 64f, navHeightDp, 1f)
        assertEquals("Search circle diameter should be slightly smaller 56dp", 56f, searchSizeDp, 1f)
    }

    @Test
    fun homeHeaderFilterChip_selectsCategoryIntoCompactPillWithoutBlockingTopActions() {
        var selectedMood by mutableStateOf("all")
        var addClicks = 0
        var settingsClicks = 0
        val sampleMixes = (1..4).map { idx ->
            MusicSearchItem(
                videoId = "mix_$idx",
                title = "Mix Song $idx",
                subtitle = "Artist $idx",
                type = MusicItemType.SONG,
                artists = listOf(MusicArtistRef("Artist $idx"))
            )
        }

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(width = 411.dp, height = 915.dp)) {
                    HomeDiscoverScreen(
                        uiState = MusicBrowserUiState(
                            selectedMood = selectedMood,
                            songMixes = sampleMixes,
                            recLoadingInitial = false
                        ),
                        libraryState = UserLibraryState(),
                        authUser = null,
                        activeVideoId = null,
                        isPlaying = false,
                        activeTrackMetadata = null,
                        activeTrackMetadataLoading = false,
                        prefs = MusicUserPreferences(),
                        onSelectMood = { selectedMood = it },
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
                        onOpenListenTogether = { addClicks++ },
                        onOpenSettings = { settingsClicks++ },
                        onRetrySpotlightMetadata = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        // Initially collapsed showing "All", "Mood", and right action buttons (+ and Settings)
        composeRule.onNodeWithTag("home_pill_all").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pill_mood").assertIsDisplayed()
        composeRule.onNodeWithTag("home_header_add_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_header_settings_button").assertIsDisplayed()

        val rightActionsBoundsInitial = composeRule.onNodeWithTag("home_right_actions_pill").getUnclippedBoundsInRoot()

        // Expand mood rail -> + and Settings hide with animation and mood rail opens across the full space
        composeRule.onNodeWithTag("home_pill_mood").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_expanded_mood_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("home_right_actions_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("home_header_add_button").assertDoesNotExist()
        composeRule.onNodeWithTag("home_header_settings_button").assertDoesNotExist()
        val expandedRailBounds = composeRule.onNodeWithTag("home_expanded_mood_rail").getUnclippedBoundsInRoot()
        assertTrue(
            "Expanded mood rail should span across the full space vacated by right action capsule",
            expandedRailBounds.right >= rightActionsBoundsInitial.right - 2.dp
        )

        // Select a category ("Relax") -> collapses back into a compact pill next to "All" and restores + and Settings
        composeRule.onNodeWithTag("home_mood_chip_relax").performClick()
        composeRule.waitForIdle()
        assertEquals("relax", selectedMood)
        composeRule.onNodeWithTag("home_expanded_mood_rail").assertDoesNotExist()
        composeRule.onNodeWithTag("home_pill_mood").assertIsDisplayed()
        composeRule.onNodeWithTag("home_right_actions_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("home_header_add_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_header_settings_button").assertIsDisplayed()
        composeRule.onNodeWithText("Relax").assertIsDisplayed()

        val allBounds = composeRule.onNodeWithTag("home_pill_all").getUnclippedBoundsInRoot()
        val compactCategoryBounds = composeRule.onNodeWithTag("home_pill_mood").getUnclippedBoundsInRoot()
        val rightActionsBounds = composeRule.onNodeWithTag("home_right_actions_pill").getUnclippedBoundsInRoot()
        assertTrue("Selected category pill should sit next to All", compactCategoryBounds.left >= allBounds.right)
        assertTrue(
            "Selected category pill must keep breathing room before + and Settings actions",
            compactCategoryBounds.right < rightActionsBounds.left
        )

        // Top action icons stay accessible and clickable
        composeRule.onNodeWithTag("home_header_add_button").performClick()
        composeRule.onNodeWithTag("home_header_settings_button").performClick()
        assertEquals(1, addClicks)
        assertEquals(1, settingsClicks)

        // Tapping All switches back cleanly to "Mood"
        composeRule.onNodeWithTag("home_pill_all").performClick()
        composeRule.waitForIdle()
        assertEquals("all", selectedMood)
        composeRule.onNodeWithText("Mood").assertIsDisplayed()
    }

    @Test
    fun liquidBottomNavBar_whenScrollDocked_showsLeftHomeCircleBesideMiniPlayerAndHidesOtherTabsAndSearch() {
        val sampleTrack = QueueTrack(
            videoId = "dockTrack01",
            title = "Scroll Docked Track",
            artist = "Test Artist"
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState())
        var homeClicked = false

        composeRule.setContent {
            SdMusicTheme {
                Box(
                    modifier = Modifier.size(width = 400.dp, height = 100.dp),
                    contentAlignment = androidx.compose.ui.Alignment.BottomCenter
                ) {
                    LiquidBottomNavBar(
                        activeTab = BottomNavTab.MIX,
                        onSelectHome = { homeClicked = true },
                        onSelectMix = {},
                        onSelectAnalytics = {},
                        onSelectLibrary = {},
                        onSelectSearch = {},
                        navPillHideProgress = 1f
                    )
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = sampleTrack, isPlaying = false),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        onDismiss = {},
                        dockedStartPadding = 66.dp,
                        modifier = Modifier.padding(bottom = 13.dp)
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("liquid_bottom_nav_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_nav_search_circle").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_nav_docked_home_circle").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_glass_bar").assertIsDisplayed()

        val homeBounds = composeRule.onNodeWithTag("bottom_nav_docked_home_circle").getUnclippedBoundsInRoot()
        val miniBounds = composeRule.onNodeWithTag("mini_player_glass_bar").getUnclippedBoundsInRoot()
        assertTrue(
            "Docked MiniPlayer should sit to the right of left Home circle without overlapping (homeRight=${homeBounds.right}, miniLeft=${miniBounds.left})",
            miniBounds.left >= homeBounds.right + 8.dp
        )

        composeRule.onNodeWithTag("bottom_nav_docked_home_circle").performClick()
        assertTrue(homeClicked)
    }

    @Test
    fun liquidBottomNavBar_whenScrollHiddenWithoutActiveTrack_keepsSearchOnHomeAndShowsHomeOnOtherTabs() {
        var keepSearchOnDock by mutableStateOf(true)
        var activeTab by mutableStateOf(BottomNavTab.HOME)

        composeRule.setContent {
            SdMusicTheme {
                Box(
                    modifier = Modifier.size(width = 400.dp, height = 100.dp),
                    contentAlignment = androidx.compose.ui.Alignment.BottomCenter
                ) {
                    LiquidBottomNavBar(
                        activeTab = activeTab,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectAnalytics = {},
                        onSelectLibrary = {},
                        onSelectSearch = {},
                        navPillHideProgress = 1f,
                        keepSearchOnScrollDock = keepSearchOnDock
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("liquid_bottom_nav_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_nav_search_circle").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_docked_home_circle").assertDoesNotExist()

        keepSearchOnDock = false
        activeTab = BottomNavTab.LIBRARY
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("liquid_bottom_nav_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_nav_search_circle").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_nav_docked_home_circle").assertIsDisplayed()
    }

    @Test
    fun liquidGlassTopHeaderBar_ignoresLiquidGlassSliderCompositionLocals() {
        var intensity by mutableStateOf(0f)
        var opacity by mutableStateOf(0f)
        composeRule.setContent {
            SdMusicTheme(
                liquidGlassIntensity = intensity,
                liquidGlassOpacity = opacity
            ) {
                val blurState = rememberBackdropBlurState()
                LiquidGlassTopHeaderBar(
                    backdropBlurState = blurState,
                    modifier = Modifier.testTag("static_header_under_test")
                ) {
                    Text("Static Header")
                }
            }
        }
        composeRule.waitForIdle()
        val initialBounds = composeRule.onNodeWithTag("static_header_under_test").getUnclippedBoundsInRoot()
        composeRule.onNodeWithText("Static Header").assertIsDisplayed()

        intensity = 1.5f
        opacity = 1.0f
        composeRule.waitForIdle()
        val updatedBounds = composeRule.onNodeWithTag("static_header_under_test").getUnclippedBoundsInRoot()
        assertEquals(initialBounds, updatedBounds)
        composeRule.onNodeWithText("Static Header").assertIsDisplayed()
    }

    @Test
    fun miniPlayerBar_swipeRightGoesNextAndSwipeLeftGoesPrevious() {
        var nextClicks = 0
        var prevClicks = 0
        val sampleTrack = QueueTrack(
            videoId = "miniSwipe01",
            title = "Swipe Direction Track",
            artist = "Test Artist",
            durationSeconds = 200
        )
        val progressFlow = MutableStateFlow(
            PlaybackProgressState(currentTimeSec = 30.0, durationSec = 200.0)
        )

        composeRule.setContent {
            SdMusicTheme {
                MiniPlayerBar(
                    playerState = MusicPlayerUiState(activeTrack = sampleTrack, isPlaying = true),
                    progressStateFlow = progressFlow,
                    isLiked = false,
                    onToggleLike = {},
                    onOpenNowPlaying = {},
                    onTogglePlayPause = {},
                    onNext = { nextClicks++ },
                    onPrevious = { prevClicks++ }
                )
            }
        }

        composeRule.waitForIdle()
        val miniBar = composeRule.onNodeWithTag("mini_player_glass_bar")

        miniBar.performTouchInput {
            swipeRight(startX = width * 0.25f, endX = width * 0.75f, durationMillis = 100L)
        }
        composeRule.waitForIdle()
        assertEquals(1, nextClicks)
        assertEquals(0, prevClicks)

        miniBar.performTouchInput {
            swipeLeft(startX = width * 0.75f, endX = width * 0.25f, durationMillis = 100L)
        }
        composeRule.waitForIdle()
        assertEquals(1, nextClicks)
        assertEquals(1, prevClicks)
    }

    @Test
    fun miniPlayerBar_holdDragRightVibratesAndFastForwardsThenResumesOnRelease() {
        var nextClicks = 0
        var prevClicks = 0
        var seekedSec: Double? = null
        var isPlayingState by mutableStateOf(true)
        val recordedHaptics = mutableListOf<HapticFeedbackType>()
        val fakeHaptic = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                recordedHaptics.add(hapticFeedbackType)
            }
        }
        val sampleTrack = QueueTrack(
            videoId = "miniScrubFwd01",
            title = "Hold Scrub Forward",
            artist = "Test Artist",
            durationSeconds = 200
        )
        val progressFlow = MutableStateFlow(
            PlaybackProgressState(currentTimeSec = 50.0, durationSec = 200.0)
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides fakeHaptic) {
                SdMusicTheme {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(
                            activeTrack = sampleTrack,
                            isPlaying = isPlayingState
                        ),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = {},
                        onTogglePlayPause = { isPlayingState = !isPlayingState },
                        onNext = { nextClicks++ },
                        onPrevious = { prevClicks++ },
                        onSeek = { sec ->
                            seekedSec = sec
                            progressFlow.value = progressFlow.value.copy(currentTimeSec = sec)
                        }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val miniBar = composeRule.onNodeWithTag("mini_player_glass_bar")

        composeRule.mainClock.autoAdvance = false
        miniBar.performTouchInput {
            down(Offset(width * 0.25f, centerY))
            moveBy(Offset(width * 0.35f, 0f))
        }
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.mainClock.advanceTimeByFrame()

        assertTrue(
            "Holding right past threshold should trigger LongPress vibration",
            HapticFeedbackType.LongPress in recordedHaptics
        )
        composeRule.onNodeWithTag("mini_player_scrub_indicator", useUnmergedTree = true).assertIsDisplayed()

        miniBar.performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        assertEquals(0, nextClicks)
        assertEquals(0, prevClicks)
        assertTrue(
            "Releasing hold-drag right should fast-forward past 50s (got $seekedSec)",
            (seekedSec ?: 0.0) > 51.0
        )
        assertTrue("Playback should resume when releasing scrub", isPlayingState)
    }

    @Test
    fun miniPlayerBar_holdDragLeftVibratesAndRewindsThenResumesOnRelease() {
        var nextClicks = 0
        var prevClicks = 0
        var seekedSec: Double? = null
        var isPlayingState by mutableStateOf(true)
        val recordedHaptics = mutableListOf<HapticFeedbackType>()
        val fakeHaptic = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                recordedHaptics.add(hapticFeedbackType)
            }
        }
        val sampleTrack = QueueTrack(
            videoId = "miniScrubRev01",
            title = "Hold Scrub Rewind",
            artist = "Test Artist",
            durationSeconds = 200
        )
        val progressFlow = MutableStateFlow(
            PlaybackProgressState(currentTimeSec = 100.0, durationSec = 200.0)
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides fakeHaptic) {
                SdMusicTheme {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(
                            activeTrack = sampleTrack,
                            isPlaying = isPlayingState
                        ),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = {},
                        onTogglePlayPause = { isPlayingState = !isPlayingState },
                        onNext = { nextClicks++ },
                        onPrevious = { prevClicks++ },
                        onSeek = { sec ->
                            seekedSec = sec
                            progressFlow.value = progressFlow.value.copy(currentTimeSec = sec)
                        }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        val miniBar = composeRule.onNodeWithTag("mini_player_glass_bar")

        composeRule.mainClock.autoAdvance = false
        miniBar.performTouchInput {
            down(Offset(width * 0.75f, centerY))
            moveBy(Offset(-width * 0.35f, 0f))
        }
        composeRule.mainClock.advanceTimeBy(700L)
        composeRule.mainClock.advanceTimeByFrame()

        assertTrue(
            "Holding left past threshold should trigger LongPress vibration",
            HapticFeedbackType.LongPress in recordedHaptics
        )
        composeRule.onNodeWithTag("mini_player_scrub_indicator", useUnmergedTree = true).assertIsDisplayed()

        miniBar.performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        assertEquals(0, nextClicks)
        assertEquals(0, prevClicks)
        assertTrue(
            "Releasing hold-drag left should rewind below 100s (got $seekedSec)",
            (seekedSec ?: 200.0) < 99.0
        )
        assertTrue("Playback should resume when releasing scrub", isPlayingState)
    }

    @Test
    fun settingsScreen_vibrationToggleAndExpandableSliderAdjustsIntensityAndResets() {
        var enabledState by mutableStateOf(true)
        var intensityState by mutableStateOf(MusicPreferencesRepository.DEFAULT_VIBRATION_INTENSITY)

        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = MusicUserPreferences(
                        vibrationEnabled = enabledState,
                        vibrationIntensity = intensityState
                    ),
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
                    onSetVibrationEnabled = { enabledState = it },
                    onSetVibrationIntensity = { intensityState = it },
                    onRefreshFeed = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasAnyDescendant(hasTestTag("settings_vibration_row")))

        composeRule.onNodeWithTag("settings_vibration_row").assertIsDisplayed()
        composeRule.onNodeWithText("App vibration").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_vibration_dropdown").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_vibration_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_vibration_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_vibration_reset").assertDoesNotExist()

        // Expand dropdown slider and check 60% thoughtful default
        composeRule.onNodeWithTag("settings_vibration_dropdown").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasAnyDescendant(hasTestTag("settings_vibration_slider")))
        composeRule.onNodeWithTag("settings_vibration_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_vibration_reset").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_vibration_value").assertTextEquals("60%")

        // Reset from custom intensity restores default 60%
        composeRule.runOnIdle { intensityState = 0.90f }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_vibration_value").assertTextEquals("90%")

        composeRule.onNodeWithTag("settings_vibration_reset").performClick()
        composeRule.waitForIdle()
        assertEquals(MusicPreferencesRepository.DEFAULT_VIBRATION_INTENSITY, intensityState, 0.001f)
        composeRule.onNodeWithTag("settings_vibration_value").assertTextEquals("60%")

        // Master switch turns off app-wide vibration
        composeRule.onNodeWithTag("settings_vibration_switch").performClick()
        composeRule.waitForIdle()
        assertFalse(enabledState)
        composeRule.onNodeWithText("Vibration is turned off across the app").assertIsDisplayed()
    }

    @Test
    fun appHapticFeedback_respectsEnabledStateAndScalesEffectByIntensity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gentleEffect = AppHapticFeedback.buildVibrationEffect(
            hapticFeedbackType = HapticFeedbackType.TextHandleMove,
            intensity = 0.10f,
            supportsAmplitudeControl = true
        )
        val strongEffect = AppHapticFeedback.buildVibrationEffect(
            hapticFeedbackType = HapticFeedbackType.TextHandleMove,
            intensity = 1.00f,
            supportsAmplitudeControl = true
        )
        val longPressStrong = AppHapticFeedback.buildVibrationEffect(
            hapticFeedbackType = HapticFeedbackType.LongPress,
            intensity = 1.00f,
            supportsAmplitudeControl = true
        )

        assertTrue(gentleEffect.toString() != strongEffect.toString())
        assertTrue(longPressStrong.toString() != strongEffect.toString())
        assertEquals(0.60f, MusicPreferencesRepository.DEFAULT_VIBRATION_INTENSITY, 0.001f)
        assertEquals(0.60f, MusicUserPreferences().vibrationIntensity, 0.001f)
        assertTrue(MusicUserPreferences().vibrationEnabled)

        var fallbackViewCalls = 0
        val spyView = object : View(context) {
            override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                fallbackViewCalls++
                return true
            }
        }
        val mutedHaptics = AppHapticFeedback(
            context = context,
            view = spyView,
            enabledProvider = { false },
            intensityProvider = { 1.0f }
        )
        mutedHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
        mutedHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        assertEquals(0, fallbackViewCalls)
    }
}
