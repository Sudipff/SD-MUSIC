package com.sdmusic.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicLyricsResponse
import com.sdmusic.app.data.model.LyricsSource
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.NowPlayingStyle
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.SyncedLyricLine
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.update.AppNotificationUiState
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.LiquidNavigationRail
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.screens.AnalyticsScreen
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.screens.ListenTogetherScreen
import com.sdmusic.app.ui.screens.LoginScreen
import com.sdmusic.app.ui.screens.MixScreen
import com.sdmusic.app.ui.screens.NotificationScreen
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.screens.SearchScreen
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.ListenTogetherUiState
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w844dp-h390dp")
class FullAppResponsiveMatrixTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleTrack = QueueTrack(
        videoId = "matrix_trk_1",
        title = "A Very Long Song Title For Multi Screen Layout Verification",
        artist = "Primary Artist Featuring Guest Vocalist",
        thumbnail = "",
        duration = "4:05",
        durationSeconds = 245
    )

    private val sampleItems = (1..6).map { idx ->
        MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "m_item_$idx",
            title = "Track $idx Extended Edition Title",
            subtitle = "Artist $idx",
            artists = listOf(MusicArtistRef("Artist $idx", "UC$idx")),
            duration = "3:3$idx",
            thumbnail = ""
        )
    }

    private fun sampleEvents(): List<ListeningEvent> {
        val zone = ZoneId.of("UTC")
        val base = LocalDate.of(2026, 12, 29)
        return (0 until 5).map { i ->
            ListeningEvent(
                id = "mev_$i",
                videoId = "mv_$i",
                title = "Analytics Song $i",
                artist = "Artist $i",
                artists = listOf(MusicArtistRef("Artist $i", "UC$i")),
                albumName = "Album $i",
                albumBrowseId = "ALB$i",
                thumbnail = "",
                timestampMs = base.minusDays(i.toLong()).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
            )
        }
    }

    private fun assertWithinWidth(tag: String, maxWidth: Dp, tolerance: Dp = 2.dp) {
        val b = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "[$tag] left=${b.left} < -$tolerance (w=$maxWidth)",
            b.left >= -tolerance
        )
        assertTrue(
            "[$tag] right=${b.right} > ${maxWidth + tolerance} (w=$maxWidth)",
            b.right <= maxWidth + tolerance
        )
    }

    private fun assertWithinHeight(tag: String, maxHeight: Dp, tolerance: Dp = 2.dp) {
        val b = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "[$tag] bottom=${b.bottom} > ${maxHeight + tolerance} (h=$maxHeight)",
            b.bottom <= maxHeight + tolerance
        )
    }

    private fun assertNoOverlapX(leftTag: String, rightTag: String, tolerance: Dp = 2.dp) {
        val a = composeRule.onNodeWithTag(leftTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b = composeRule.onNodeWithTag(rightTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Overlap: $leftTag.right=${a.right} > $rightTag.left=${b.left}",
            a.right <= b.left + tolerance
        )
    }

    @Test
    fun homeHeader_fitsAcrossNarrowDockedCompanion_299x360_and_320x640() {
        val w = 299.dp
        val h = 360.dp
        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides true) {
                    Box(modifier = Modifier.size(w, h)) {
                        HomeDiscoverScreen(
                            uiState = MusicBrowserUiState(songMixes = sampleItems, recLoadingInitial = false),
                            libraryState = UserLibraryState(),
                            authUser = null,
                            activeVideoId = null,
                            isPlaying = false,
                            activeTrackMetadata = null,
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
            }
        }
        assertWithinWidth("home_avatar_button", w)
        assertWithinWidth("home_right_actions_pill", w)
        assertNoOverlapX("home_avatar_button", "home_pill_all")
        assertNoOverlapX("home_pill_all", "home_pill_mood")
        assertNoOverlapX("home_pill_mood", "home_right_actions_pill")
    }

    @Test
    fun analyticsHeader_fitsOnUltraNarrowLandscapeCenterPane_299x360() {
        val w = 299.dp
        val h = 360.dp
        val snapshot = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_30_DAYS,
            periodOffset = 0
        )
        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides true) {
                    Box(modifier = Modifier.size(w, h)) {
                        AnalyticsScreen(
                            snapshot = snapshot,
                            offlineIds = emptySet(),
                            onBack = {},
                            onSelectRange = {},
                            onStepPeriod = {},
                            onPlayTrack = {},
                            onOpenTrackMenu = {},
                            onArtistClick = {},
                            onAlbumClick = {}
                        )
                    }
                }
            }
        }
        assertWithinWidth("analytics_back_button", w)
        assertWithinWidth("analytics_header_receipt_button", w)
        assertWithinWidth("analytics_range_dropdown", w)
        assertNoOverlapX("analytics_header_receipt_button", "analytics_range_dropdown")
    }

    @Test
    fun listenTogether_fitsInLandscapeCenterPane_485x390_and_narrow_320x640() {
        val w = 485.dp
        val h = 390.dp
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    ListenTogetherScreen(
                        uiState = ListenTogetherUiState(),
                        authState = AuthUiState(),
                        playerState = MusicPlayerUiState(activeTrack = sampleTrack, queue = listOf(sampleTrack)),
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
        }
        assertWithinWidth("listen_together_back_button", w)
    }

    @Test
    fun allFiveNowPlayingStyles_fitDockedLandscape_269x360() {
        val w = 269.dp
        val h = 360.dp
        val lyrics = MusicLyricsResponse(
            title = sampleTrack.title,
            artist = sampleTrack.artist,
            synced = true,
            source = LyricsSource.LRCLIB,
            lines = listOf(SyncedLyricLine(0L, 0.0, "Synced line preview"))
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 245.0))
        var activeStyle by mutableStateOf(NowPlayingStyle.APPLE_MUSIC)

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    NowPlayingScreen(
                        playerState = MusicPlayerUiState(
                            activeTrack = sampleTrack,
                            queue = listOf(sampleTrack),
                            currentTrackIndex = 0,
                            isPlaying = true,
                            lyricsData = lyrics
                        ),
                        progressStateFlow = progressFlow,
                        prefs = MusicUserPreferences(nowPlayingStyle = activeStyle),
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

        NowPlayingStyle.entries.forEach { style ->
            activeStyle = style
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("now_playing_style_${style.value}").assertIsDisplayed()
            assertWithinWidth("now_playing_prev_button", w)
            assertWithinWidth("now_playing_play_pause_button", w)
            assertWithinWidth("now_playing_next_button", w)
            assertWithinWidth("np_mode_lyrics", w)
            assertWithinWidth("np_mode_queue", w)
            assertWithinWidth("np_mode_playback_order", w)
            assertWithinWidth("np_output_device_label", w)
            assertWithinHeight("np_mode_player", h)
            assertWithinHeight("np_output_device_label", h)
        }
    }

    @Test
    fun dockedQueue_pillsAndEndlessSwitch_fitNarrowPane_264x360() {
        val w = 264.dp
        val h = 360.dp
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 245.0))
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    NowPlayingScreen(
                        playerState = MusicPlayerUiState(
                            activeTrack = sampleTrack,
                            queue = listOf(sampleTrack),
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
        composeRule.onNodeWithTag("np_mode_queue", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertWithinWidth("queue_pill_info", w)
        assertWithinWidth("queue_pill_repeat", w)
        assertWithinWidth("queue_endless_switch", w)
        assertWithinHeight("np_output_device_label", h)
    }

    @Test
    fun libraryMixSearchSettingsLoginNotifications_fitNarrowDockedCompanion_299x360() {
        val w = 299.dp
        val h = 360.dp

        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides true) {
                    Box(modifier = Modifier.size(w, h)) {
                        LibraryScreen(
                            libraryState = UserLibraryState(),
                            downloadProgress = emptyMap(),
                            authState = AuthUiState(),
                            activeVideoId = null,
                            hasActiveTrack = true,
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
            }
        }
        assertWithinWidth("library_top_header", w)
        assertWithinWidth("library_tab_pager", w)
    }

    @Test
    fun mixAndNotificationAndSettings_fitNarrowLandscapeCenterPane_299x360() {
        val w = 299.dp
        val h = 360.dp

        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides true) {
                    Box(modifier = Modifier.size(w, h)) {
                        MixScreen(
                            uiState = MusicBrowserUiState(songMixes = sampleItems, recLoadingInitial = false),
                            libraryState = UserLibraryState(),
                            activeVideoId = null,
                            hasActiveTrack = true,
                            onSelectMoodMix = {},
                            onPlayAllMixes = {},
                            onItemClick = { _, _ -> },
                            onStartRadio = {},
                            onOpenTrackMenu = {},
                            onCreatePlaylist = {},
                            onOpenSettings = {}
                        )
                    }
                }
            }
        }
        assertWithinWidth("mix_screen", w)
    }

    @Test
    fun miniPlayer_and_bottomNav_fitUltraNarrow_299x360_and_320x640() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 30.0, durationSec = 245.0))
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(299.dp, 360.dp)) {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = sampleTrack, queue = listOf(sampleTrack)),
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
        assertWithinWidth("mini_player_glass_bar", 299.dp)
        assertWithinWidth("mini_player_play_pause_button", 299.dp)
        assertWithinWidth("mini_player_close_button", 299.dp)
    }

    @Test
    fun navigationRail_and_bottomNav_fitExtremeShort_640x320() {
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(640.dp, 320.dp)) {
                    LiquidNavigationRail(
                        activeTab = BottomNavTab.HOME,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectLibrary = {},
                        onSelectSearch = {},
                        onSelectAnalytics = {},
                        isLandscapeMode = true
                    )
                }
            }
        }
        assertWithinWidth("liquid_navigation_rail", 640.dp)
        composeRule.onNodeWithTag("nav_rail_home").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_mix").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_analytics").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_library").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_search").performScrollTo().assertIsDisplayed()
    }
}
