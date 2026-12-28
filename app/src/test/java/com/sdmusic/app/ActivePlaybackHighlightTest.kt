package com.sdmusic.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.ActiveSourceKeys
import com.sdmusic.app.data.model.MusicHomeShelf
import com.sdmusic.app.data.model.MusicHomeShelfId
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.screens.MixScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivePlaybackHighlightTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun homeDiscoverScreen_highlightsActiveTrackAndParentPlaylistCardAndMoodChip() {
        val activeSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "abc123def45",
            title = "Midnight Echo",
            subtitle = "Neon Drift",
            thumbnail = ""
        )
        val activePlaylist = MusicSearchItem(
            type = MusicItemType.PLAYLIST,
            playlistId = "PL_ROADTRIP",
            browseId = "VLPL_ROADTRIP",
            title = "Road Trip Essentials",
            subtitle = "Playlist",
            thumbnail = ""
        )
        val uiState = MusicBrowserUiState(
            selectedMood = "focus",
            recLoadingInitial = false,
            songMixes = listOf(activeSong),
            homeSections = listOf(
                MusicHomeShelf(
                    id = MusicHomeShelfId.SPEED_DIAL,
                    title = "Speed dial",
                    items = listOf(activePlaylist)
                )
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = uiState,
                    libraryState = UserLibraryState(),
                    authUser = null,
                    activeVideoId = "abc123def45",
                    activeParentId = ActiveSourceKeys.playlist("PL_ROADTRIP"),
                    isPlaying = true,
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

        composeRule.onNodeWithTag("active_track_row_abc123def45").assertIsDisplayed()
        composeRule.onNodeWithTag("active_parent_card_PL_ROADTRIP").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("PLAYING").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("ACTIVE").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("PAUSED").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun mixScreen_hidesTextBadgesOnHeroAndTrackItems() {
        val activeSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "xyz987uvw65",
            title = "Quiet Focus",
            subtitle = "Lo-Fi Lab",
            thumbnail = ""
        )
        val uiState = MusicBrowserUiState(
            selectedMood = "focus",
            recLoadingInitial = false,
            songMixes = listOf(activeSong)
        )

        composeRule.setContent {
            SdMusicTheme {
                MixScreen(
                    uiState = uiState,
                    libraryState = UserLibraryState(),
                    activeVideoId = "xyz987uvw65",
                    activeParentId = ActiveSourceKeys.mix("focus"),
                    isPlaying = false,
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

        composeRule.onNodeWithTag("active_seed_card_xyz987uvw65").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("active_mood_pill_focus").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("PAUSED").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("ACTIVE").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("PLAYING").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun libraryScreen_highlightsOnlyActiveTrackRowWithoutBadgesOrParentHighlight() {
        val track = QueueTrack(
            videoId = "trk11122233",
            title = "Sunset Boulevard",
            artist = "City Waves",
            thumbnail = "",
            duration = "4:02"
        )
        val playlist = UserPlaylist(
            id = "upl_1",
            name = "Evening Drive",
            tracks = listOf(track)
        )
        val libraryState = UserLibraryState(
            playlists = listOf(playlist),
            likedTracks = listOf(track)
        )

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = libraryState,
                    downloadProgress = emptyMap(),
                    authState = AuthUiState(),
                    activeVideoId = "trk11122233",
                    hasActiveTrack = true,
                    activeParentId = ActiveSourceKeys.userPlaylist("upl_1"),
                    isPlaying = true,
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

        composeRule.onNodeWithTag("active_parent_card_upl:upl_1").assertIsDisplayed()
        composeRule.onNodeWithText("Evening Drive").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_liked").performClick()
        composeRule.onNodeWithTag("active_track_row_trk11122233").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("ACTIVE").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("PLAYING").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("PAUSED").fetchSemanticsNodes().isEmpty())
    }
}
