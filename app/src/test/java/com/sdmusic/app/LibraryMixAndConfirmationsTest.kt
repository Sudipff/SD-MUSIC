package com.sdmusic.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.auth.AuthUser
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.screens.MixScreen
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryMixAndConfirmationsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun libraryScreen_removesAllDislikedYouTubeTabsAndSyncCard() {
        composeRule.setContent {
            SdMusicTheme {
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

        composeRule.onNodeWithTag("library_filter_playlists").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_liked").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_downloads").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_history").assertIsDisplayed()

        assertTrue(composeRule.onAllNodesWithTag("library_filter_all").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("library_filter_disliked").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("library_filter_youtube").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("library_sync_card").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun settingsScreen_relocatedCloudLibrarySyncCardLivesInsideLibrarySyncPage() {
        var syncClicked = false
        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = MusicUserPreferences(),
                    authState = AuthUiState(
                        user = AuthUser(id = "u1", email = "u1@example.com", fullName = "User One"),
                        isRestoring = false
                    ),
                    libraryState = UserLibraryState(),
                    hasMiniPlayer = false,
                    onBack = {},
                    onOpenAccount = {},
                    onSignOut = {},
                    onUpdateDisplayName = {},
                    onSyncLibraryNow = { syncClicked = true },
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

        // Not visible on main Settings page before opening Library sync
        assertTrue(composeRule.onAllNodesWithTag("library_sync_card").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("settings_library_sync_row").performClick()
        composeRule.onNodeWithTag("library_sync_card").assertIsDisplayed()
        composeRule.onNodeWithTag("library_cloud_usage_value", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("library_sync_card").performClick()
        assertTrue(syncClicked)
    }

    @Test
    fun settingsScreen_refreshDiscoveryCache_requiresConfirmation() {
        var refreshCount = 0
        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = MusicUserPreferences(),
                    authState = AuthUiState(isRestoring = false),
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
                    onRefreshFeed = { refreshCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("settings_search_field").performTextInput("Refresh discovery")
        composeRule.waitForIdle()

        // Tapping the row opens the confirmation dialog and does NOT trigger refresh immediately
        composeRule.onNodeWithTag("settings_refresh_feed_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_refresh_feed_confirm_dialog").assertIsDisplayed()
        assertEquals(0, refreshCount)

        // Cancel closes dialog without refreshing
        composeRule.onNodeWithTag("settings_refresh_feed_cancel_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("settings_refresh_feed_confirm_dialog").fetchSemanticsNodes().isEmpty())
        assertEquals(0, refreshCount)

        // Re-open and confirm -> triggers refresh once
        composeRule.onNodeWithTag("settings_refresh_feed_row").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_refresh_feed_confirm_btn").performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag("settings_refresh_feed_confirm_dialog").fetchSemanticsNodes().isEmpty())
        assertEquals(1, refreshCount)
    }

    @Test
    fun mixScreen_removesTopPromotionalBanner() {
        composeRule.setContent {
            SdMusicTheme {
                MixScreen(
                    uiState = MusicBrowserUiState(
                        recLoadingInitial = false,
                        songMixes = listOf(
                            MusicSearchItem(
                                type = MusicItemType.SONG,
                                videoId = "m1",
                                title = "Mix Song",
                                subtitle = "Artist",
                                thumbnail = ""
                            )
                        )
                    ),
                    libraryState = UserLibraryState(),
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

        assertTrue(composeRule.onAllNodesWithTag("mix_play_all_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("ENDLESS RADIO & MIXES").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Mood Radio").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Relax").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Sleep").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Energize").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Feel good").fetchSemanticsNodes().isEmpty())

    }

    @Test
    fun libraryScreen_confirmationDialogsGuardPlaylistDownloadAndHistoryActions() {
        val playlist = UserPlaylist(
            id = "pl_1",
            name = "My Chill Mix",
            createdAtMs = 1L,
            updatedAtMs = 1L,
            tracks = emptyList()
        )
        val dlTrack1 = QueueTrack(videoId = "d1", title = "Offline One", artist = "Artist A")
        val dlTrack2 = QueueTrack(videoId = "d2", title = "Offline Two", artist = "Artist B")
        val historyTrack = QueueTrack(videoId = "h1", title = "Played Once", artist = "Artist C")

        var deletedPlaylistId: String? = null
        var deletedDownloadId: String? = null
        var batchDeletedIds: List<String> = emptyList()
        var historyCleared = false

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(
                        playlists = listOf(playlist),
                        offlineTracks = listOf(
                            OfflineTrack(dlTrack1, "/tmp/d1.m4a", 1_048_576L),
                            OfflineTrack(dlTrack2, "/tmp/d2.m4a", 2_097_152L)
                        ),
                        offlineIds = setOf("d1", "d2"),
                        history = listOf(HistoryEntry(historyTrack, 1_000L, 1))
                    ),
                    downloadProgress = emptyMap(),
                    authState = AuthUiState(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    onPlayTracks = { _, _ -> },
                    onOpenTrackMenu = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = { deletedPlaylistId = it },
                    onRemoveFromPlaylist = { _, _ -> },
                    onDeleteDownload = { deletedDownloadId = it.videoId },
                    onDeleteDownloads = { batchDeletedIds = it.map { t -> t.videoId } },
                    onUndoDislike = {},
                    onClearHistory = { historyCleared = true },
                    onSyncNow = {},
                    onOpenSettings = {}
                )
            }
        }

        // 1. Delete playlist confirmation
        composeRule.onNodeWithContentDescription("Delete").performClick()
        composeRule.onNodeWithTag("confirm_delete_playlist_dialog").assertIsDisplayed()
        assertEquals(null, deletedPlaylistId)
        composeRule.onNodeWithTag("confirm_delete_playlist_button").performClick()
        assertEquals("pl_1", deletedPlaylistId)

        // 2. Single download delete confirmation
        composeRule.onNodeWithTag("library_filter_downloads").performClick()
        composeRule.onNodeWithTag("delete_download_button_d1").performClick()
        composeRule.onNodeWithTag("confirm_delete_download_dialog").assertIsDisplayed()
        assertEquals(null, deletedDownloadId)
        composeRule.onNodeWithTag("confirm_delete_download_button").performClick()
        assertEquals("d1", deletedDownloadId)

        // 3. Long-press multi-select batch delete downloads confirmation
        composeRule.onNodeWithTag("download_track_row_d1").performTouchInput { longClick() }
        composeRule.onNodeWithTag("downloads_selection_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("download_track_row_d2").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("downloads_selection_delete_button").performClick()
        composeRule.onNodeWithTag("confirm_delete_downloads_batch_dialog").assertIsDisplayed()
        assertTrue(batchDeletedIds.isEmpty())
        composeRule.onNodeWithTag("confirm_delete_downloads_batch_button").performClick()
        assertEquals(listOf("d1", "d2"), batchDeletedIds)

        // 4. Clear history confirmation
        composeRule.onNodeWithTag("library_filter_history").performClick()
        composeRule.onNodeWithTag("history_clear_button").performClick()
        composeRule.onNodeWithTag("confirm_clear_history_dialog").assertIsDisplayed()
        assertFalse(historyCleared)
        composeRule.onNodeWithTag("confirm_clear_history_button").performClick()
        assertTrue(historyCleared)
    }

    @Test
    fun libraryScreen_removeTrackFromPlaylistRequiresConfirmation() {
        val track = QueueTrack(videoId = "t1", title = "Song One", artist = "Artist One")
        val playlist = UserPlaylist(
            id = "pl_1",
            name = "Road Trip",
            createdAtMs = 1L,
            updatedAtMs = 1L,
            tracks = listOf(track)
        )
        var removed: Pair<String, String>? = null

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(playlists = listOf(playlist)),
                    downloadProgress = emptyMap(),
                    authState = AuthUiState(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    onPlayTracks = { _, _ -> },
                    onOpenTrackMenu = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onRemoveFromPlaylist = { plId, vid -> removed = plId to vid },
                    onDeleteDownload = {},
                    onUndoDislike = {},
                    onClearHistory = {},
                    onSyncNow = {},
                    onOpenSettings = {}
                )
            }
        }

        composeRule.onNodeWithText("Road Trip").performClick()
        composeRule.onNodeWithContentDescription("Remove from playlist").performClick()
        composeRule.onNodeWithTag("confirm_remove_from_playlist_dialog").assertIsDisplayed()
        assertEquals(null, removed)
        composeRule.onNodeWithTag("cancel_remove_from_playlist_button").performClick()
        assertEquals(null, removed)

        composeRule.onNodeWithContentDescription("Remove from playlist").performClick()
        composeRule.onNodeWithTag("confirm_remove_from_playlist_button").performClick()
        assertEquals("pl_1" to "t1", removed)
    }

    @Test
    fun libraryScreen_filterChipsStayStickyInTopHeaderWhenScrolling() {
        val downloads = (1..25).map { idx ->
            OfflineTrack(
                track = QueueTrack(
                    videoId = "dl_$idx",
                    title = "Downloaded Song $idx",
                    artist = "Artist $idx"
                ),
                localPath = "/tmp/dl_$idx.m4a",
                sizeBytes = 2_000_000L
            )
        }

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(offlineTracks = downloads),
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

        composeRule.onNodeWithTag("library_filter_downloads").performClick()
        composeRule.waitForIdle()

        val headerBoundsBefore = composeRule.onNodeWithTag("library_top_header").getUnclippedBoundsInRoot()
        val chipsBoundsBefore = composeRule.onNodeWithTag("library_filters_row").getUnclippedBoundsInRoot()
        assertTrue(
            "Filter chips row should sit inside the Library top header",
            chipsBoundsBefore.top >= headerBoundsBefore.top && chipsBoundsBefore.bottom <= headerBoundsBefore.bottom
        )

        composeRule.onNodeWithTag("library_lazy_column")
            .performScrollToNode(hasText("Downloaded Song 25"))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("library_filter_playlists").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_liked").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_downloads").assertIsDisplayed()
        composeRule.onNodeWithTag("library_filter_history").assertIsDisplayed()

        val chipsBoundsAfter = composeRule.onNodeWithTag("library_filters_row").getUnclippedBoundsInRoot()
        assertEquals(chipsBoundsBefore.top, chipsBoundsAfter.top)
    }

    @Test
    fun libraryScreen_swipesLeftAndRightBetweenAllFourTabs() {
        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(
                        playlists = listOf(UserPlaylist(id = "p1", name = "Road Trips")),
                        likedTracks = listOf(QueueTrack("l1", "Liked Melody", "Artist L")),
                        offlineTracks = listOf(
                            OfflineTrack(
                                track = QueueTrack("d1", "Offline Beat", "Artist D"),
                                localPath = "/tmp/d1.m4a",
                                sizeBytes = 1_500_000L
                            )
                        ),
                        history = listOf(
                            HistoryEntry(
                                track = QueueTrack("h1", "Played Track", "Artist H"),
                                playedAtMs = 1_000L
                            )
                        )
                    ),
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

        composeRule.onNodeWithText("Playlists (1)").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Liked Songs (1)").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Offline Downloads (1)").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Listening History (1)").assertIsDisplayed()

        composeRule.onNodeWithTag("library_tab_pager").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Offline Downloads (1)").assertIsDisplayed()
    }
}
