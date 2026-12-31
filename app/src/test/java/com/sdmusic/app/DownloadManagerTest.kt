package com.sdmusic.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
import com.sdmusic.app.data.model.MusicAlbumTrack
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicPlaylistDetails
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.ui.screens.LibraryScreen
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
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class DownloadManagerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun track(id: String, title: String = "Song $id") = QueueTrack(
        videoId = id,
        title = title,
        artist = "Artist $id",
        thumbnail = ""
    )

    @Test
    fun downloadsTab_showsSingleTrackQueueControlsWithoutPlaylistDownloadSections() {
        var pausedTrackId: String? = null
        var resumedTrackId: String? = null
        var cancelledTrackId: String? = null

        val offlineTrack = OfflineTrack(
            track = track("off1", "Offline Hit"),
            localPath = "/tmp/off1.m4a",
            sizeBytes = 3 * 1024 * 1024L
        )
        val tasks = mapOf(
            "q1" to DownloadTask(
                videoId = "q1",
                track = track("q1", "Active Song"),
                status = DownloadStatus.DOWNLOADING,
                progress = 0.45f
            ),
            "q2" to DownloadTask(
                videoId = "q2",
                track = track("q2", "Paused Solo"),
                status = DownloadStatus.PAUSED,
                progress = 0.30f
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(
                        offlineTracks = listOf(offlineTrack)
                    ),
                    downloadProgress = mapOf("q1" to 0.45f),
                    downloadTasks = tasks,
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
                    onPauseDownload = { pausedTrackId = it },
                    onResumeDownload = { resumedTrackId = it },
                    onCancelDownload = { cancelledTrackId = it },
                    onUndoDislike = {},
                    onClearHistory = {},
                    onSyncNow = {},
                    onOpenSettings = {}
                )
            }
        }

        // Switch to Downloads tab
        composeRule.onNodeWithTag("library_filter_downloads").performClick()

        // Single-track queue section & per-track controls exist
        composeRule.onNodeWithTag("download_queue_section").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_track_card_q1").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_track_card_q2").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_pause_track_q1").performClick()
        assertEquals("q1", pausedTrackId)

        composeRule.onNodeWithTag("queue_resume_track_q2").performClick()
        assertEquals("q2", resumedTrackId)
        composeRule.onNodeWithTag("queue_cancel_track_q2").performClick()
        assertEquals("q2", cancelledTrackId)

        // Playlist download sections do not exist
        assertTrue(composeRule.onAllNodesWithTag("downloaded_playlists_header").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Downloaded Playlists").fetchSemanticsNodes().isEmpty())

        // Individual offline tracks section remains intact
        composeRule.onNodeWithTag("download_track_row_off1").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Hit").assertIsDisplayed()
    }

    @Test
    fun playlistDetailScreen_omitsPlaylistDownloadAllWhilePreservingTrackMenu() {
        var menuTrackId: String? = null
        val details = MusicPlaylistDetails(
            playlistId = "VL_test",
            browseId = "VL_test",
            title = "Focus Beats",
            author = "SD Curator",
            trackCount = "1 song",
            thumbnail = "",
            tracks = listOf(
                MusicAlbumTrack(
                    videoId = "s1",
                    title = "Deep Focus",
                    artists = listOf(MusicArtistRef("Composer One")),
                    duration = "3:20",
                    durationSeconds = 200
                )
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                PlaylistDetailScreen(
                    titleHint = "Focus Beats",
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

        composeRule.onNodeWithText("Focus Beats").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("playlist_download_all_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Download All").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("All Downloaded").fetchSemanticsNodes().isEmpty())

        // Single-track overflow menu trigger remains available
        composeRule.onNodeWithTag("playlist_track_menu_s1").performClick()
        assertEquals("s1", menuTrackId)
    }
}
