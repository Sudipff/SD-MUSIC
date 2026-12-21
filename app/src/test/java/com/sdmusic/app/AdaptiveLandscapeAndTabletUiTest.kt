package com.sdmusic.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.LiquidNavigationRail
import com.sdmusic.app.ui.components.MiniPlayerBar
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.ListenTogetherScreen
import com.sdmusic.app.ui.theme.LocalUseNavigationRail
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.theme.SdWidthClass
import com.sdmusic.app.ui.theme.calculateResponsiveSpec
import com.sdmusic.app.ui.theme.rememberBackdropBlurState
import com.sdmusic.app.ui.viewmodel.ListenTogetherUiState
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
@Config(sdk = [35], qualifiers = "w915dp-h411dp")
class AdaptiveLandscapeAndTabletUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun responsiveSpec_adaptsAcrossPhoneLandscapeFoldableAndTablet() {
        val narrowPortrait = calculateResponsiveSpec(320.dp, 640.dp)
        assertEquals(SdWidthClass.NARROW, narrowPortrait.widthClass)
        assertFalse(narrowPortrait.useNavigationRail)
        assertEquals(1, narrowPortrait.trackColumns)

        val compactPortrait = calculateResponsiveSpec(411.dp, 915.dp)
        assertEquals(SdWidthClass.COMPACT, compactPortrait.widthClass)
        assertFalse(compactPortrait.isLandscape)
        assertFalse(compactPortrait.useNavigationRail)
        assertEquals(1, compactPortrait.trackColumns)

        val compactLandscape = calculateResponsiveSpec(800.dp, 360.dp)
        assertTrue(compactLandscape.isLandscape)
        assertTrue(compactLandscape.isLandscapeCompactPhone)
        assertTrue(compactLandscape.useNavigationRail)
        assertEquals(2, compactLandscape.trackColumns)

        val mediumFoldable = calculateResponsiveSpec(700.dp, 900.dp)
        assertEquals(SdWidthClass.MEDIUM, mediumFoldable.widthClass)
        assertTrue(mediumFoldable.useNavigationRail)
        assertEquals(2, mediumFoldable.trackColumns)

        val expandedTablet = calculateResponsiveSpec(1280.dp, 800.dp)
        assertEquals(SdWidthClass.EXPANDED, expandedTablet.widthClass)
        assertTrue(expandedTablet.useNavigationRail)
        assertEquals(3, expandedTablet.trackColumns)
        assertEquals(1320.dp, expandedTablet.contentMaxWidth)
    }

    @Test
    fun landscapeNavigationRailAndFloatingMiniPlayer_renderAllTabsWithoutClipping() {
        var selectedTab by mutableStateOf(BottomNavTab.HOME)
        val track = QueueTrack(
            videoId = "landTrack1",
            title = "Landscape Song",
            artist = "Test Artist"
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 24.0, durationSec = 180.0))

        composeRule.setContent {
            SdMusicTheme {
                val blurState = rememberBackdropBlurState()
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        LiquidNavigationRail(
                            activeTab = selectedTab,
                            onSelectHome = { selectedTab = BottomNavTab.HOME },
                            onSelectMix = { selectedTab = BottomNavTab.MIX },
                            onSelectLibrary = { selectedTab = BottomNavTab.LIBRARY },
                            onSelectSearch = { selectedTab = BottomNavTab.SEARCH }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            MiniPlayerBar(
                                playerState = MusicPlayerUiState(
                                    activeTrack = track,
                                    isPlaying = true
                                ),
                                progressStateFlow = progressFlow,
                                isLiked = false,
                                onToggleLike = {},
                                onOpenNowPlaying = {},
                                onTogglePlayPause = {},
                                onNext = {},
                                onPrevious = {},
                                backdropBlurState = blurState,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("liquid_navigation_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_logo").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_home").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_mix").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_library").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_rail_search").performScrollTo().assertIsDisplayed()

        val railBounds = composeRule.onNodeWithTag("liquid_navigation_rail").getUnclippedBoundsInRoot()
        val miniPlayerBounds = composeRule.onNodeWithTag("mini_player_glass_bar").getUnclippedBoundsInRoot()
        assertTrue(
            "MiniPlayer should sit to the right of the vertical Navigation Rail",
            miniPlayerBounds.left >= railBounds.right
        )

        composeRule.onNodeWithTag("nav_rail_mix").performClick()
        assertEquals(BottomNavTab.MIX, selectedTab)
        composeRule.onNodeWithTag("nav_rail_library").performClick()
        assertEquals(BottomNavTab.LIBRARY, selectedTab)
        composeRule.onNodeWithTag("nav_rail_search").performScrollTo().performClick()
        assertEquals(BottomNavTab.SEARCH, selectedTab)
    }

    @Test
    fun portraitBottomBar_doesNotShowNavigationRail() {
        var selectedTab by mutableStateOf(BottomNavTab.HOME)
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(width = 411.dp, height = 915.dp)) {
                    val responsive = calculateResponsiveSpec(411.dp, 915.dp)
                    if (responsive.useNavigationRail) {
                        LiquidNavigationRail(
                            activeTab = selectedTab,
                            onSelectHome = { selectedTab = BottomNavTab.HOME },
                            onSelectMix = { selectedTab = BottomNavTab.MIX },
                            onSelectLibrary = { selectedTab = BottomNavTab.LIBRARY },
                            onSelectSearch = { selectedTab = BottomNavTab.SEARCH }
                        )
                    } else {
                        LiquidBottomNavBar(
                            activeTab = selectedTab,
                            backdropBlurState = rememberBackdropBlurState(),
                            onSelectHome = { selectedTab = BottomNavTab.HOME },
                            onSelectMix = { selectedTab = BottomNavTab.MIX },
                            onSelectLibrary = { selectedTab = BottomNavTab.LIBRARY },
                            onSelectSearch = { selectedTab = BottomNavTab.SEARCH },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("liquid_bottom_nav_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("liquid_navigation_rail").assertDoesNotExist()
    }

    @Test
    fun homeDiscoverScreen_tabletLandscape_rendersMixesInTwoColumnsSideBySide() {
        val sampleMixes = (1..4).map { idx ->
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "mix_$idx",
                title = "Mix Track $idx",
                subtitle = "Artist $idx",
                artists = listOf(MusicArtistRef("Artist $idx"))
            )
        }
        val uiState = MusicBrowserUiState(
            songMixes = sampleMixes
        )

        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides true) {
                    Box(modifier = Modifier.size(width = 1100.dp, height = 720.dp)) {
                        HomeDiscoverScreen(
                            uiState = uiState,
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

        composeRule.onNodeWithText("Mix Track 1").assertIsDisplayed()
        composeRule.onNodeWithText("Mix Track 2").assertIsDisplayed()

        val firstBounds = composeRule.onNodeWithText("Mix Track 1").getUnclippedBoundsInRoot()
        val secondBounds = composeRule.onNodeWithText("Mix Track 2").getUnclippedBoundsInRoot()
        assertTrue(
            "In landscape/tablet, second mix track should appear side-by-side to the right of the first",
            secondBounds.left > firstBounds.left
        )
    }

    @Test
    fun listenTogetherLobby_landscapeTablet_placesCreateAndJoinSideBySide() {
        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(width = 960.dp, height = 540.dp)) {
                    ListenTogetherScreen(
                        uiState = ListenTogetherUiState(displayName = "Sudip"),
                        authState = AuthUiState(),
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
        }

        val createBounds = composeRule.onNodeWithTag("listen_together_create_room_button").getUnclippedBoundsInRoot()
        val joinBounds = composeRule.onNodeWithTag("listen_together_join_room_button").getUnclippedBoundsInRoot()
        assertTrue(
            "Join room column should appear to the right of Create room column in landscape/tablet",
            joinBounds.left > createBounds.right
        )
    }

    @Test
    fun homeDiscoverScreen_landscape_headerIsCompactAndPositionedHigherThanPortrait() {
        var useLandscapeSize by mutableStateOf(false)
        val sampleMixes = (1..2).map { idx ->
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "hdr_mix_$idx",
                title = "Header Mix $idx",
                subtitle = "Artist $idx",
                artists = listOf(MusicArtistRef("Artist $idx"))
            )
        }
        val uiState = MusicBrowserUiState(songMixes = sampleMixes)

        composeRule.setContent {
            SdMusicTheme {
                CompositionLocalProvider(LocalUseNavigationRail provides useLandscapeSize) {
                    Box(
                        modifier = if (useLandscapeSize) {
                            Modifier.size(width = 915.dp, height = 411.dp)
                        } else {
                            Modifier.size(width = 411.dp, height = 915.dp)
                        }
                    ) {
                        HomeDiscoverScreen(
                            uiState = uiState,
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

        val portraitOverlay = composeRule.onNodeWithTag("home_header_gradient_overlay").getUnclippedBoundsInRoot()
        val portraitAvatar = composeRule.onNodeWithTag("home_avatar_button").getUnclippedBoundsInRoot()
        val portraitAll = composeRule.onNodeWithTag("home_pill_all").getUnclippedBoundsInRoot()
        val portraitMood = composeRule.onNodeWithTag("home_pill_mood").getUnclippedBoundsInRoot()
        val portraitAdd = composeRule.onNodeWithTag("home_header_add_button").getUnclippedBoundsInRoot()
        val portraitSettings = composeRule.onNodeWithTag("home_header_settings_button").getUnclippedBoundsInRoot()

        useLandscapeSize = true
        composeRule.waitForIdle()

        val landscapeOverlay = composeRule.onNodeWithTag("home_header_gradient_overlay").getUnclippedBoundsInRoot()
        val landscapeAvatar = composeRule.onNodeWithTag("home_avatar_button").getUnclippedBoundsInRoot()
        val landscapeAll = composeRule.onNodeWithTag("home_pill_all").getUnclippedBoundsInRoot()
        val landscapeMood = composeRule.onNodeWithTag("home_pill_mood").getUnclippedBoundsInRoot()
        val landscapeAdd = composeRule.onNodeWithTag("home_header_add_button").getUnclippedBoundsInRoot()
        val landscapeSettings = composeRule.onNodeWithTag("home_header_settings_button").getUnclippedBoundsInRoot()

        composeRule.onNodeWithTag("home_avatar_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pill_all").assertIsDisplayed()
        composeRule.onNodeWithTag("home_pill_mood").assertIsDisplayed()
        composeRule.onNodeWithTag("home_header_add_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_header_settings_button").assertIsDisplayed()

        assertTrue(
            "Landscape header container should be shorter than portrait header container",
            (landscapeOverlay.bottom - landscapeOverlay.top) < (portraitOverlay.bottom - portraitOverlay.top)
        )
        assertTrue(
            "Landscape avatar should sit higher than portrait avatar",
            landscapeAvatar.top < portraitAvatar.top
        )
        assertTrue(
            "Landscape All pill should sit higher than portrait All pill",
            landscapeAll.top < portraitAll.top
        )
        assertTrue(
            "Landscape Mood pill should sit higher than portrait Mood pill",
            landscapeMood.top < portraitMood.top
        )
        assertTrue(
            "Landscape + button should sit higher than portrait + button",
            landscapeAdd.top < portraitAdd.top
        )
        assertTrue(
            "Landscape Settings button should sit higher than portrait Settings button",
            landscapeSettings.top < portraitSettings.top
        )
    }
}
