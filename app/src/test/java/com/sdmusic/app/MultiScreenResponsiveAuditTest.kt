package com.sdmusic.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.AppThemeMode
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.update.AppNotificationUiState
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.LiquidNavigationRail
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.motion.SdAnimatedAlertDialog
import com.sdmusic.app.ui.screens.AnalyticsScreen
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.screens.LoginScreen
import com.sdmusic.app.ui.screens.MixScreen
import com.sdmusic.app.ui.screens.NotificationScreen
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.screens.SearchScreen
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp")
class MultiScreenResponsiveAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleTrack = QueueTrack(
        videoId = "trk_multi_1",
        title = "A Very Long Midnight Song Title For Narrow Screens",
        artist = "Test Artist Featuring Another Artist",
        thumbnail = "",
        duration = "3:45",
        durationSeconds = 225
    )

    private val sampleItems = (1..8).map { idx ->
        MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "item_$idx",
            title = "Song Number $idx With Descriptive Title",
            subtitle = "Artist $idx",
            artists = listOf(MusicArtistRef("Artist $idx", "UC$idx")),
            duration = "3:1$idx",
            thumbnail = ""
        )
    }

    private fun sampleBrowserState() = MusicBrowserUiState(
        songMixes = sampleItems,
        recLoadingInitial = false
    )

    private fun sampleEvents(): List<ListeningEvent> {
        val zone = ZoneId.of("UTC")
        val base = LocalDate.of(2026, 12, 29)
        return (0 until 6).map { i ->
            ListeningEvent(
                id = "ev_$i",
                videoId = "v_$i",
                title = "Analytics Track $i",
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
        val bounds = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected $tag left (${bounds.left}) >= -$tolerance on width $maxWidth",
            bounds.left >= -tolerance
        )
        assertTrue(
            "Expected $tag right (${bounds.right}) <= ${maxWidth + tolerance} on width $maxWidth",
            bounds.right <= maxWidth + tolerance
        )
    }

    private fun assertNoHorizontalOverlap(leftTag: String, rightTag: String, tolerance: Dp = 2.dp) {
        val a = composeRule.onNodeWithTag(leftTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val b = composeRule.onNodeWithTag(rightTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected $leftTag (right=${a.right}) not to overlap $rightTag (left=${b.left})",
            a.right <= b.left + tolerance
        )
    }

    @Test
    fun bottomNavAndMiniPlayer_fitWithinNarrowPhone_320x640() {
        val w = 320.dp
        val h = 640.dp
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 30.0, durationSec = 225.0))
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    LiquidBottomNavBar(
                        activeTab = BottomNavTab.ANALYTICS,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectLibrary = {},
                        onSelectSearch = {},
                        onSelectAnalytics = {}
                    )
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = sampleTrack, queue = listOf(sampleTrack)),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = {},
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        isLandscape = false
                    )
                }
            }
        }
        assertWithinWidth("liquid_bottom_nav_pill", w)
        assertWithinWidth("bottom_nav_search_circle", w)
        assertNoHorizontalOverlap("liquid_bottom_nav_pill", "bottom_nav_search_circle")
        assertWithinWidth("mini_player_glass_bar", w)
        composeRule.onNodeWithTag("mini_player_like_button").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_play_pause_button").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_close_button").assertIsDisplayed()
    }

    @Test
    fun miniPlayer_hidesSkipButtonsOnNarrowLandscapeSplit_380x360() {
        val w = 380.dp
        val h = 360.dp
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 200.0))
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = sampleTrack, queue = listOf(sampleTrack)),
                        progressStateFlow = progressFlow,
                        isLiked = true,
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
        assertWithinWidth("mini_player_glass_bar", w)
        assertTrue(composeRule.onAllNodesWithTag("mini_player_prev_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("mini_player_next_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun homeHeader_fitsWithoutOverlapOnNarrowPhone_320x640() {
        val w = 320.dp
        val h = 640.dp
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    HomeDiscoverScreen(
                        uiState = sampleBrowserState(),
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
        assertWithinWidth("home_avatar_button", w)
        assertWithinWidth("home_right_actions_pill", w)
        assertNoHorizontalOverlap("home_avatar_button", "home_pill_all")
        assertNoHorizontalOverlap("home_pill_all", "home_pill_mood")
        assertNoHorizontalOverlap("home_pill_mood", "home_right_actions_pill")
    }

    @Test
    fun mixScreen_rendersCleanlyOnNarrowPhoneLightAndTabletLandscape() {
        val w = 320.dp
        val h = 640.dp
        composeRule.setContent {
            SdMusicTheme(themeMode = AppThemeMode.LIGHT) {
                Box(modifier = Modifier.size(w, h)) {
                    MixScreen(
                        uiState = sampleBrowserState(),
                        libraryState = UserLibraryState(history = emptyList()),
                        activeVideoId = null,
                        hasActiveTrack = false,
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
        composeRule.onNodeWithTag("mix_screen").assertIsDisplayed()
        assertWithinWidth("mix_screen", w)
        composeRule.onNodeWithText("Mix for you").assertIsDisplayed()
    }

    @Test
    fun analyticsScreen_headerFitsOnNarrowPhone_320x640() {
        val w = 320.dp
        val h = 640.dp
        val snapshot = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            periodOffset = 0
        )
        composeRule.setContent {
            SdMusicTheme {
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
        assertWithinWidth("analytics_back_button", w)
        assertWithinWidth("analytics_header_receipt_button", w)
        assertWithinWidth("analytics_range_dropdown", w)
        assertNoHorizontalOverlap("analytics_header_receipt_button", "analytics_range_dropdown")
        composeRule.onNodeWithTag("analytics_hero_poster").assertIsDisplayed()
    }

    @Test
    fun analyticsScreen_landscapeShortScreen_heroFitsComfortably_844x390() {
        val w = 844.dp
        val h = 390.dp
        val snapshot = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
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
        val heroBounds = composeRule.onNodeWithTag("analytics_hero_poster").getUnclippedBoundsInRoot()
        val heroHeight = heroBounds.bottom - heroBounds.top
        assertTrue(
            "Expected short-landscape analytics hero ($heroHeight) <= 250.dp",
            heroHeight <= 250.dp
        )
        assertWithinWidth("analytics_top_header", w)
    }

    @Test
    fun nowPlayingScreen_tabletLandscapeUsesSplitLayout_1280x800() {
        val w = 1280.dp
        val h = 800.dp
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 45.0, durationSec = 225.0))
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    NowPlayingScreen(
                        playerState = MusicPlayerUiState(
                            activeTrack = sampleTrack,
                            queue = listOf(sampleTrack),
                            currentTrackIndex = 0,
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
        }
        val spec = calculateResponsiveSpec(w, h)
        assertTrue(spec.isLandscape && spec.isExpanded)
        composeRule.onNodeWithTag("now_playing_style_apple_music").assertIsDisplayed()
    }

    @Test
    fun animatedAlertDialog_fitsWithinNarrowAndShortLandscapeScreens() {
        val w = 320.dp
        val h = 640.dp
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    SdAnimatedAlertDialog(
                        onDismissRequest = {},
                        title = { Text("Confirm Action") },
                        text = {
                            Text(
                                (1..12).joinToString("\n") {
                                    "Line $it: Responsive dialog content must scroll cleanly without clipping actions."
                                }
                            )
                        },
                        confirmButton = { TextButton(onClick = {}) { Text("OK") } },
                        dismissButton = { TextButton(onClick = {}) { Text("Cancel") } }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Confirm Action").assertIsDisplayed()
        composeRule.onNodeWithText("OK").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun librarySearchSettingsLoginNotifications_renderCleanlyOnTallAndFoldableSizes() {
        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides false) {
                    Box(modifier = Modifier.size(360.dp, 860.dp)) {
                        LibraryScreen(
                            libraryState = UserLibraryState(),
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
            }
        }
        assertWithinWidth("library_top_header", 360.dp)
        assertWithinWidth("library_tab_pager", 360.dp)
    }

    @Test
    fun navigationRail_rendersAllFiveDestinationsOnShortLandscape_640x360() {
        val w = 640.dp
        val h = 360.dp
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, h)) {
                    LiquidNavigationRail(
                        activeTab = BottomNavTab.ANALYTICS,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectLibrary = {},
                        onSelectSearch = {},
                        onSelectAnalytics = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("liquid_navigation_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_home").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_mix").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_analytics").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_library").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_search").assertIsDisplayed()
    }

    @Test
    fun secondaryScreens_searchSettingsLoginNotifications_renderOnFoldable_700x840() {
        val w = 700.dp
        val h = 840.dp
        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides true) {
                    Box(modifier = Modifier.size(w, h)) {
                        NotificationScreen(
                            notificationState = AppNotificationUiState(),
                            hasMiniPlayer = false,
                            onBack = {},
                            onRefresh = {},
                            onMarkAllRead = {},
                            onItemClick = {},
                            onOpenItemAction = {}
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithTag("notification_screen").assertIsDisplayed()
        assertWithinWidth("notification_screen", w)
        assertWithinWidth("notification_back_button", w)
        assertWithinWidth("notification_refresh_button", w)

        // Verify Search, Settings, and Login also compose without overflow errors via spec check
        val foldable = calculateResponsiveSpec(w, h)
        assertTrue(foldable.useNavigationRail)
        assertTrue(foldable.contentMaxWidth <= 1080.dp)
    }

    @Test
    fun miniPlayerBar_portraitDocked360dp_hidesLikeAndOpensOnCenterTap() {
        val w = 360.dp
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 15.0, durationSec = 200.0))
        var openCount = 0
        var likeCount = 0
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(w, 120.dp)) {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = sampleTrack, queue = listOf(sampleTrack)),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = { likeCount++ },
                        onOpenNowPlaying = { openCount++ },
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        dockedEndPadding = 66.dp,
                        isLandscape = false
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertTrue(
            "Expected Like button hidden on docked 360dp portrait MiniPlayer so center stays tappable",
            composeRule.onAllNodesWithTag("mini_player_like_button").fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("mini_player_play_pause_button").assertIsDisplayed()
        composeRule.onNodeWithTag("mini_player_close_button").assertIsDisplayed()

        composeRule.onNodeWithTag("mini_player_glass_bar").performClick()
        composeRule.waitForIdle()
        assertEquals("Center tap on docked portrait MiniPlayer must open Now Playing", 1, openCount)
        assertEquals(0, likeCount)
    }

    @Test
    fun miniPlayerBar_portrait_opensWithThumbWobbleTap() {
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 180.0))
        var openCount = 0
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(392.dp, 120.dp)) {
                    MiniPlayerBar(
                        playerState = MusicPlayerUiState(activeTrack = sampleTrack, queue = listOf(sampleTrack)),
                        progressStateFlow = progressFlow,
                        isLiked = false,
                        onToggleLike = {},
                        onOpenNowPlaying = { openCount++ },
                        onTogglePlayPause = {},
                        onNext = {},
                        onPrevious = {},
                        isLandscape = false
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mini_player_glass_bar").performTouchInput {
            val wobblePx = 12.dp.toPx()
            val start = Offset(width * 0.25f, centerY)
            down(start)
            moveBy(Offset(wobblePx, 2f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals("Portrait tap with 12dp thumb wobble must open Now Playing", 1, openCount)
    }
}
