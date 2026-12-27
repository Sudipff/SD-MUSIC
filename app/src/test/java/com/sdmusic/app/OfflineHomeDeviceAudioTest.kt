package com.sdmusic.app

import android.Manifest
import android.database.MatrixCursor
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sdmusic.app.data.library.DeviceAudioScanner
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OfflineHomeDeviceAudioTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun deviceAudioScanner_usesExpectedRuntimePermissionBySdk() {
        assertEquals(
            Manifest.permission.READ_MEDIA_AUDIO,
            DeviceAudioScanner.requiredAudioPermission(Build.VERSION_CODES.TIRAMISU)
        )
        assertEquals(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            DeviceAudioScanner.requiredAudioPermission(Build.VERSION_CODES.S_V2)
        )
    }

    @Test
    fun readTracksFromCursor_filtersRingtonesShortClipsAndDuplicates() {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.IS_RINGTONE,
            MediaStore.Audio.Media.IS_NOTIFICATION,
            MediaStore.Audio.Media.IS_ALARM
        )
        val cursor = MatrixCursor(columns).apply {
            // Valid local song
            addRow(arrayOf(101L, "Rainy Evening", "rainy.mp3", "Local Artist", "Desk Tape", 7L, 185_000L, 4_000_000L, 1_700_000_000L, 0, 0, 0))
            // Duplicate of downloaded song (same title & duration)
            addRow(arrayOf(102L, "Downloaded Song", "downloaded.mp3", "App Artist", "Album", 8L, 200_000L, 3_500_000L, 1_700_000_010L, 0, 0, 0))
            // Ringtone -> excluded
            addRow(arrayOf(103L, "Phone Ring", "ring.ogg", "<unknown>", "<unknown>", 0L, 25_000L, 300_000L, 1_700_000_020L, 1, 0, 0))
            // Very short notification clip -> excluded
            addRow(arrayOf(104L, "Beep", "beep.mp3", "<unknown>", "<unknown>", 0L, 2_000L, 20_000L, 1_700_000_030L, 0, 0, 0))
        }
        val existingDownload = OfflineTrack(
            track = QueueTrack(
                videoId = "yt_dl_1",
                title = "Downloaded Song",
                artist = "App Artist",
                duration = "3:20",
                durationSeconds = 200
            ),
            localPath = "/data/user/0/com.sdmusic.app/files/offline_tracks/yt_dl_1.m4a",
            sizeBytes = 3_500_000L
        )

        val scanned = cursor.use {
            DeviceAudioScanner.readTracksFromCursor(it, listOf(existingDownload))
        }

        assertEquals(1, scanned.size)
        val item = scanned.single()
        assertEquals("local_media_101", item.track.videoId)
        assertEquals("Rainy Evening", item.track.title)
        assertEquals("Local Artist", item.track.artist)
        assertEquals("3:05", item.track.duration)
        assertTrue(item.localPath.startsWith("content://media/external/audio/media/101"))
    }

    @Test
    fun homeDiscoverScreen_offlineShowsDownloadsAndDeviceAudioThenSwitchesBackOnline() {
        val downloadTrack = OfflineTrack(
            track = QueueTrack(
                videoId = "dl_track_1",
                title = "Saved Offline Hit",
                artist = "Cloud Artist",
                duration = "3:30",
                durationSeconds = 210
            ),
            localPath = "/data/files/dl_track_1.m4a",
            sizeBytes = 3_000_000L
        )
        val deviceTrack = OfflineTrack(
            track = QueueTrack(
                videoId = "local_media_55",
                title = "Phone Storage Melody",
                artist = "Device Artist",
                duration = "2:45",
                durationSeconds = 165
            ),
            localPath = "content://media/external/audio/media/55",
            sizeBytes = 2_500_000L
        )
        val onlineSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "online_song_1",
            title = "Live Stream Anthem",
            subtitle = "Online Star",
            thumbnail = ""
        )

        var state by mutableStateOf(
            MusicBrowserUiState(
                isOffline = true,
                recLoadingInitial = false,
                deviceAudioPermissionGranted = true,
                deviceAudioTracks = listOf(deviceTrack),
                songMixes = listOf(onlineSong)
            )
        )
        var clickedOfflineId: String? = null

        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = state,
                    libraryState = UserLibraryState(
                        offlineTracks = listOf(downloadTrack),
                        offlineIds = setOf(downloadTrack.track.videoId)
                    ),
                    authUser = null,
                    activeVideoId = "local_media_55",
                    activeParentId = null,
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
                    onOfflineItemClick = { item, _ -> clickedOfflineId = item.videoId },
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

        // Offline mode shows both app downloads and phone storage audio in Home rows
        composeRule.onNodeWithTag("home_offline_downloads_header").assertIsDisplayed()
        composeRule.onNodeWithTag("home_offline_device_header").assertIsDisplayed()
        composeRule.onNodeWithText("Saved Offline Hit").assertIsDisplayed()
        composeRule.onNodeWithText("Phone Storage Melody").assertIsDisplayed()
        composeRule.onNodeWithTag("active_track_row_local_media_55").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Live Stream Anthem").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithText("Saved Offline Hit").performClick()
        assertEquals("dl_track_1", clickedOfflineId)

        // When internet returns, Home automatically shows online content again
        composeRule.runOnIdle {
            state = state.copy(isOffline = false)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Live Stream Anthem").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("home_offline_downloads_header").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("home_offline_device_header").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun homeDiscoverScreen_offlineWithoutPermissionShowsGrantButton() {
        var permissionRequested = false
        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = MusicBrowserUiState(
                        isOffline = true,
                        recLoadingInitial = false,
                        deviceAudioPermissionGranted = false
                    ),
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
                    onRetrySpotlightMetadata = {},
                    onRequestDeviceAudioPermission = { permissionRequested = true }
                )
            }
        }

        composeRule.onNodeWithTag("home_offline_permission_card").assertIsDisplayed()
        composeRule.onNodeWithTag("offline_grant_audio_permission_button").performClick()
        assertTrue(permissionRequested)
    }
}
