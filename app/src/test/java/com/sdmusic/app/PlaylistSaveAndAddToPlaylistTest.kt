package com.sdmusic.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.sdmusic.app.data.model.MusicAlbumTrack
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicPlaylistDetails
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.ui.components.AddToPlaylistBottomSheet
import com.sdmusic.app.ui.components.TrackOverflowMenuButton
import com.sdmusic.app.ui.screens.PlaylistDetailScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaylistSaveAndAddToPlaylistTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun playlistDetailScreen_replacesRefreshWithThreeDotMenuContainingSavePlaylist() {
        var savedTitle: String? = null
        var savedCount = 0
        val track = MusicAlbumTrack(
            videoId = "vid12345678",
            title = "Night Drive",
            artists = listOf(MusicArtistRef(name = "Synth Lab")),
            duration = "3:30",
            durationSeconds = 210,
            thumbnail = ""
        )
        val details = MusicPlaylistDetails(
            playlistId = "PL_TEST_1",
            browseId = "VLPL_TEST_1",
            title = "Road Vibes",
            author = "Curator",
            description = "Best road songs",
            thumbnail = "",
            tracks = listOf(track)
        )

        composeRule.setContent {
            SdMusicTheme {
                PlaylistDetailScreen(
                    titleHint = "Road Vibes",
                    playlistDetails = details,
                    isLoading = false,
                    isPullRefreshing = false,
                    error = null,
                    activeVideoId = null,
                    onBack = {},
                    onRetry = {},
                    onRefreshPrepend = {},
                    onPlayTracks = { _, _ -> },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> },
                    onSavePlaylist = { pl, tracks ->
                        savedTitle = pl.title
                        savedCount = tracks.size
                    }
                )
            }
        }

        assertTrue(
            composeRule.onAllNodesWithContentDescription("Fetch fresh tracks")
                .fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("playlist_detail_more_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("playlist_detail_save_playlist_item").assertIsDisplayed().performClick()

        assertEquals("Road Vibes", savedTitle)
        assertEquals(1, savedCount)
    }

    @Test
    fun trackOverflowMenu_showsAddToPlaylistOptionAndInvokesCallback() {
        var addClicked = false
        val item = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "trk98765432",
            title = "Ocean Eyes",
            subtitle = "Artist A",
            thumbnail = ""
        )

        composeRule.setContent {
            SdMusicTheme {
                TrackOverflowMenuButton(
                    item = item,
                    onPlayNow = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onAddToPlaylist = { addClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("track_overflow_menu_trk98765432").performClick()
        composeRule.onNodeWithText("Add to Playlist").assertIsDisplayed()
        composeRule.onNodeWithTag("track_menu_add_to_playlist").performClick()

        assertTrue(addClicked)
    }

    @Test
    fun addToPlaylistBottomSheet_listsSavedPlaylistsAndAddsOnClick() {
        var selectedPlaylistId: String? = null
        val track = QueueTrack(
            videoId = "trk11223344",
            title = "Starlight",
            artist = "Nova",
            thumbnail = ""
        )
        val playlists = listOf(
            UserPlaylist(id = "pl_1", name = "Favorites", tracks = emptyList()),
            UserPlaylist(id = "pl_2", name = "Gym Mix", tracks = listOf(track))
        )

        composeRule.setContent {
            SdMusicTheme {
                AddToPlaylistBottomSheet(
                    track = track,
                    playlists = playlists,
                    onDismiss = {},
                    onSelectPlaylist = { selectedPlaylistId = it.id },
                    onCreateNewPlaylist = {}
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Favorites").assertIsDisplayed()
        composeRule.onNodeWithText("Gym Mix").assertIsDisplayed()
        composeRule.onNodeWithTag("add_to_playlist_item_pl_1")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertEquals("pl_1", selectedPlaylistId)
    }

    @Test
    fun playlistDetailScreen_trackThreeDotButton_opensFullTrackMenuSheet() {
        var menuTrackId: String? = null
        val track = MusicAlbumTrack(
            videoId = "vid_pl_9999",
            title = "Midnight Rain",
            artists = listOf(MusicArtistRef(name = "Echo")),
            duration = "3:12",
            durationSeconds = 192,
            thumbnail = ""
        )
        val details = MusicPlaylistDetails(
            playlistId = "PL_MENU_TEST",
            browseId = "VLPL_MENU_TEST",
            title = "Late Night",
            author = "Curator",
            description = "",
            thumbnail = "",
            tracks = listOf(track)
        )

        composeRule.setContent {
            SdMusicTheme {
                PlaylistDetailScreen(
                    titleHint = "Late Night",
                    playlistDetails = details,
                    isLoading = false,
                    isPullRefreshing = false,
                    error = null,
                    activeVideoId = null,
                    onBack = {},
                    onRetry = {},
                    onRefreshPrepend = {},
                    onPlayTracks = { _, _ -> },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> },
                    onOpenTrackMenu = { menuTrackId = it.videoId }
                )
            }
        }

        composeRule.onNodeWithTag("playlist_track_menu_vid_pl_9999").assertIsDisplayed().performClick()
        assertEquals("vid_pl_9999", menuTrackId)
    }

    @Test
    fun playlistDetailScreen_rendersTopHeaderAboveHeroPoster() {
        val track = MusicAlbumTrack(
            videoId = "vid_hdr_1",
            title = "Midnight Drive",
            artists = listOf(MusicArtistRef(name = "Nova")),
            duration = "3:20",
            durationSeconds = 200,
            thumbnail = ""
        )
        val details = MusicPlaylistDetails(
            playlistId = "PL_HDR_TEST",
            browseId = "VLPL_HDR_TEST",
            title = "Chill Waves",
            author = "Curator",
            description = "Evening tracks",
            thumbnail = "",
            tracks = listOf(track)
        )

        composeRule.setContent {
            SdMusicTheme {
                PlaylistDetailScreen(
                    titleHint = "Chill Waves",
                    playlistDetails = details,
                    isLoading = false,
                    isPullRefreshing = false,
                    error = null,
                    activeVideoId = null,
                    onBack = {},
                    onRetry = {},
                    onRefreshPrepend = {},
                    onPlayTracks = { _, _ -> },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithTag("playlist_top_header").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_top_header_title").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_hero_poster").assertIsDisplayed()

        val headerBounds = composeRule.onNodeWithTag("playlist_top_header").getUnclippedBoundsInRoot()
        val posterBounds = composeRule.onNodeWithTag("playlist_hero_poster").getUnclippedBoundsInRoot()
        assertTrue(
            "Playlist poster should extend underneath the top header (headerTop=${headerBounds.top}, headerBottom=${headerBounds.bottom}, posterTop=${posterBounds.top}, posterBottom=${posterBounds.bottom})",
            posterBounds.top <= headerBounds.top && posterBounds.bottom > headerBounds.bottom
        )
    }

    @Test
    fun playlistDetailScreen_searchModeShowsFullScreenOverlayAndTogglesChromeCallback() {
        var searchModeActive = false
        val details = MusicPlaylistDetails(
            playlistId = "PL_SRCH_TEST",
            browseId = "VLPL_SRCH_TEST",
            title = "Night Mix",
            author = "Curator",
            description = "Late night tracks",
            thumbnail = "",
            tracks = listOf(
                MusicAlbumTrack(
                    videoId = "t1",
                    title = "Mazaa",
                    artists = listOf(MusicArtistRef("B Praak")),
                    duration = "3:30",
                    durationSeconds = 210,
                    thumbnail = ""
                ),
                MusicAlbumTrack(
                    videoId = "t2",
                    title = "Ishq Tera",
                    artists = listOf(MusicArtistRef("Guru Randhawa")),
                    duration = "3:15",
                    durationSeconds = 195,
                    thumbnail = ""
                )
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                PlaylistDetailScreen(
                    titleHint = "Night Mix",
                    playlistDetails = details,
                    isLoading = false,
                    isPullRefreshing = false,
                    error = null,
                    activeVideoId = null,
                    onBack = {},
                    onRetry = {},
                    onRefreshPrepend = {},
                    onPlayTracks = { _, _ -> },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> },
                    onSearchModeChanged = { searchModeActive = it }
                )
            }
        }

        composeRule.onNodeWithTag("playlist_detail_search_button").performClick()
        composeRule.waitForIdle()

        assertTrue(searchModeActive)
        composeRule.onNodeWithTag("playlist_search_fullscreen_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_search_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_search_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_search_result_row_t1").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_search_result_row_t2").assertIsDisplayed()

        composeRule.onNodeWithTag("playlist_in_list_search_bar").performTextInput("Mazaa")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("playlist_search_result_row_t1").assertIsDisplayed()
        composeRule.onNodeWithTag("playlist_search_result_row_t2").assertDoesNotExist()

        composeRule.onNodeWithTag("playlist_search_back_button").performClick()
        composeRule.waitForIdle()
        assertEquals(false, searchModeActive)
        composeRule.onNodeWithTag("playlist_search_fullscreen_overlay").assertDoesNotExist()
    }
}
