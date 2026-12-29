package com.sdmusic.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.DownloadStatus
import com.sdmusic.app.data.model.DownloadTask
import com.sdmusic.app.data.model.DownloadedPlaylist
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.PlaylistDownloadState
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.computePlaylistDownloadStatus
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import kotlinx.coroutines.runBlocking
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
    fun computePlaylistDownloadStatus_coversAllStates() {
        val ids = listOf("a", "b")

        // NONE
        assertEquals(
            PlaylistDownloadState.NONE,
            computePlaylistDownloadStatus(ids, emptySet(), emptyMap()).state
        )

        // PARTIAL
        val partial = computePlaylistDownloadStatus(ids, setOf("a"), emptyMap())
        assertEquals(PlaylistDownloadState.PARTIAL, partial.state)
        assertEquals(1, partial.downloadedCount)
        assertEquals(0.5f, partial.progress, 0.01f)

        // QUEUED
        val queuedTask = DownloadTask("b", track("b"), DownloadStatus.QUEUED, progress = 0f)
        assertEquals(
            PlaylistDownloadState.QUEUED,
            computePlaylistDownloadStatus(ids, setOf("a"), mapOf("b" to queuedTask)).state
        )

        // DOWNLOADING
        val dlTask = DownloadTask("b", track("b"), DownloadStatus.DOWNLOADING, progress = 0.5f)
        val downloading = computePlaylistDownloadStatus(ids, setOf("a"), mapOf("b" to dlTask))
        assertEquals(PlaylistDownloadState.DOWNLOADING, downloading.state)
        assertEquals(0.75f, downloading.progress, 0.01f)

        // PAUSED
        val pausedTask = DownloadTask("b", track("b"), DownloadStatus.PAUSED, progress = 0.4f)
        assertEquals(
            PlaylistDownloadState.PAUSED,
            computePlaylistDownloadStatus(ids, setOf("a"), mapOf("b" to pausedTask)).state
        )

        // COMPLETED
        val done = computePlaylistDownloadStatus(ids, setOf("a", "b"), emptyMap())
        assertEquals(PlaylistDownloadState.COMPLETED, done.state)
        assertEquals(1.0f, done.progress, 0.01f)
    }

    @Test
    fun userLibraryRepository_persistsAndRemovesDownloadedPlaylists() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserLibraryRepository(context)
        val pl = DownloadedPlaylist(
            id = "pl_test_1",
            title = "Roadtrip Offline",
            author = "SD Music",
            trackIds = listOf("v1", "v2")
        )
        repo.saveDownloadedPlaylist(pl)
        assertTrue(repo.state.value.downloadedPlaylists.any { it.id == "pl_test_1" && it.title == "Roadtrip Offline" })

        val reloaded = UserLibraryRepository(context)
        reloaded.loadFromDisk()
        assertTrue(reloaded.state.value.downloadedPlaylists.any { it.id == "pl_test_1" })

        reloaded.removeDownloadedPlaylist("pl_test_1")
        assertTrue(reloaded.state.value.downloadedPlaylists.none { it.id == "pl_test_1" })
    }

    @Test
    fun downloadsTab_showsQueueControlsDownloadedPlaylistsAndConfirmationDialogs() {
        var pausedTrackId: String? = null
        var resumedTrackId: String? = null
        var cancelledTrackId: String? = null
        var pausedPlaylistId: String? = null
        var cancelledPlaylistId: String? = null
        var deletedPlaylistId: String? = null

        val offlineTrack = OfflineTrack(
            track = track("off1", "Offline Hit"),
            localPath = "/tmp/off1.m4a",
            sizeBytes = 3 * 1024 * 1024L
        )
        val dlPlaylist = DownloadedPlaylist(
            id = "pl_saved",
            title = "Saved Mix",
            author = "Your Library",
            trackIds = listOf("off1")
        )
        val tasks = mapOf(
            "q1" to DownloadTask(
                videoId = "q1",
                track = track("q1", "Active Song"),
                status = DownloadStatus.DOWNLOADING,
                progress = 0.45f,
                playlistId = "pl_q",
                playlistTitle = "Queued Album"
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
                        offlineTracks = listOf(offlineTrack),
                        downloadedPlaylists = listOf(dlPlaylist)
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
                    onPausePlaylistDownload = { pausedPlaylistId = it },
                    onCancelPlaylistDownload = { cancelledPlaylistId = it },
                    onDeleteDownloadedPlaylist = { deletedPlaylistId = it },
                    onUndoDislike = {},
                    onClearHistory = {},
                    onSyncNow = {},
                    onOpenSettings = {}
                )
            }
        }

        // Switch to Downloads tab
        composeRule.onNodeWithTag("library_filter_downloads").performClick()

        // Queue section & playlist controls
        composeRule.onNodeWithTag("download_queue_section").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_playlist_card_pl_q").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_pause_playlist_pl_q").performClick()
        assertEquals("pl_q", pausedPlaylistId)

        // Cancel playlist requires confirmation dialog
        composeRule.onNodeWithTag("queue_cancel_playlist_pl_q").performClick()
        composeRule.onNodeWithTag("confirm_cancel_playlist_dl_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_cancel_playlist_dl_button").performClick()
        assertEquals("pl_q", cancelledPlaylistId)

        // Standalone paused task controls
        composeRule.onNodeWithTag("queue_resume_track_q2").performClick()
        assertEquals("q2", resumedTrackId)
        composeRule.onNodeWithTag("queue_cancel_track_q2").performClick()
        assertEquals("q2", cancelledTrackId)

        // Downloaded playlist section & confirmation dialog
        composeRule.onNodeWithTag("downloaded_playlists_header").assertIsDisplayed()
        composeRule.onNodeWithTag("downloaded_playlist_card_pl_saved").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_downloaded_playlist_pl_saved").performClick()
        composeRule.onNodeWithTag("confirm_delete_downloaded_playlist_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_delete_downloaded_playlist_button").performClick()
        assertEquals("pl_saved", deletedPlaylistId)

        // Individual tracks section still intact
        composeRule.onNodeWithTag("download_track_row_off1").assertIsDisplayed()
        composeRule.onNodeWithText("Offline Hit").assertIsDisplayed()

        // Avoid unused warning
        assertEquals(null, pausedTrackId)
    }
}
