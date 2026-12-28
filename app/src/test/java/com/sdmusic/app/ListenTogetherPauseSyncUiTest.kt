package com.sdmusic.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.auth.AuthUser
import com.sdmusic.app.data.firestore.ListenTogetherParticipant
import com.sdmusic.app.data.firestore.ListenTogetherRole
import com.sdmusic.app.data.firestore.ListenTogetherRoomDoc
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.ui.screens.ListenTogetherScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.ListenTogetherUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class ListenTogetherPauseSyncUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleRoom(): ListenTogetherRoomDoc = ListenTogetherRoomDoc(
        id = "AB3K9M2P",
        roomCode = "AB3K9M2P",
        hostUid = "host_1",
        hostName = "HostUser",
        status = "active",
        playing = true,
        positionMs = 45_000L,
        syncEpochMs = 1_700_000_000_000L,
        playbackSpeed = 1.0,
        syncSeq = 5L,
        lastAction = "play",
        trackVideoId = "hostVid123",
        trackTitle = "Host Song",
        trackArtist = "Host Artist",
        trackThumbnail = ""
    )

    @Test
    fun guestCanTogglePauseSyncAndResumeSyncWithoutLeavingRoom() {
        var pauseClicks = 0
        var resumeClicks = 0
        val room = sampleRoom()
        var uiState by mutableStateOf(
            ListenTogetherUiState(
                displayName = "Listener",
                roomCode = "AB3K9M2P",
                role = ListenTogetherRole.GUEST,
                roomDoc = room,
                isGuestSyncPaused = false
            )
        )
        val localTrack = QueueTrack(
            videoId = "localVid999",
            title = "My Local Song",
            artist = "Local Artist",
            thumbnail = ""
        )

        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = uiState,
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "guest_1",
                            email = "listener@example.com",
                            fullName = "Listener",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(
                        activeTrack = if (uiState.isGuestSyncPaused) localTrack else room.toTrackOrNull(),
                        isPlaying = true
                    ),
                    progressState = PlaybackProgressState(currentTimeSec = 45.0, durationSec = 180.0),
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
                    onPauseGuestSync = {
                        pauseClicks++
                        uiState = uiState.copy(isGuestSyncPaused = true)
                    },
                    onResumeGuestSync = {
                        resumeClicks++
                        uiState = uiState.copy(isGuestSyncPaused = false)
                    },
                    onOpenNowPlaying = {},
                    onBrowseMusic = {},
                    onCopyCodeNotice = {}
                )
            }
        }

        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Pause Sync", substring = true)
            .performClick()

        composeRule.waitForIdle()
        assertEquals(1, pauseClicks)
        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .assertTextContains("Resume Sync", substring = true)
        composeRule.onNodeWithText("Connected · Sync paused").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("SYNC PAUSED").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Host is playing: Host Song").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .performClick()

        composeRule.waitForIdle()
        assertEquals(1, resumeClicks)
        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .assertTextContains("Pause Sync", substring = true)
    }

    @Test
    fun hostDoesNotSeePauseSyncButton() {
        val room = sampleRoom()
        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "HostUser",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.ADMIN,
                        roomDoc = room
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "host_1",
                            email = "host@example.com",
                            fullName = "HostUser",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(activeTrack = room.toTrackOrNull(), isPlaying = true),
                    progressState = PlaybackProgressState(currentTimeSec = 45.0, durationSec = 180.0),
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

        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button").assertDoesNotExist()
    }

    @Test
    fun guestPauseSync_worksWithoutActiveTrackAndUnlocksControlsWhenTrackPresent() {
        val emptyRoom = sampleRoom().copy(
            playing = false,
            trackVideoId = null,
            trackTitle = null,
            trackArtist = null
        )
        var uiState by mutableStateOf(
            ListenTogetherUiState(
                displayName = "Listener",
                roomCode = "AB3K9M2P",
                role = ListenTogetherRole.GUEST,
                roomDoc = emptyRoom,
                isGuestSyncPaused = false
            )
        )
        var playPauseClicks = 0
        var browseClicks = 0
        val localTrack = QueueTrack(
            videoId = "localVid1",
            title = "Local Track",
            artist = "Local Artist",
            thumbnail = ""
        )

        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = uiState,
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "guest_1",
                            email = "listener@example.com",
                            fullName = "Listener",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(
                        activeTrack = if (uiState.isGuestSyncPaused) localTrack else null,
                        isPlaying = uiState.isGuestSyncPaused
                    ),
                    progressState = PlaybackProgressState(currentTimeSec = 10.0, durationSec = 180.0),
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
                    onTogglePlayPause = { playPauseClicks++ },
                    onNextTrack = {},
                    onPreviousTrack = {},
                    onSeekToSeconds = {},
                    onResyncGuest = {},
                    onPauseGuestSync = { uiState = uiState.copy(isGuestSyncPaused = true) },
                    onResumeGuestSync = { uiState = uiState.copy(isGuestSyncPaused = false) },
                    onOpenNowPlaying = {},
                    onBrowseMusic = { browseClicks++ },
                    onCopyCodeNotice = {}
                )
            }
        }

        // Before host plays anything, guest still sees Pause Sync and no transport buttons
        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Pause Sync", substring = true)
        composeRule.onNodeWithTag("listen_together_host_prev_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_next_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button").assertDoesNotExist()

        // Tap Pause Sync -> guest still must NEVER see Previous / Play-Pause / Next on the card,
        // while Choose another song to play is available
        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_host_prev_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_next_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(0, playPauseClicks)
        assertEquals(1, browseClicks)

        // Tap Resume Sync -> button switches back and choose-song button hides again
        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .assertTextContains("Resume Sync", substring = true)
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_host_prev_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_next_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .assertTextContains("Pause Sync", substring = true)
    }

    @Test
    fun guestPauseSync_withHostTrack_neverShowsPreviousPlayPauseNextButtons() {
        val room = sampleRoom()
        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "Listener",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.GUEST,
                        roomDoc = room,
                        isGuestSyncPaused = true
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "guest_1",
                            email = "listener@example.com",
                            fullName = "Listener",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(
                        activeTrack = room.toTrackOrNull(),
                        isPlaying = true
                    ),
                    progressState = PlaybackProgressState(currentTimeSec = 30.0, durationSec = 180.0),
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
                    onPauseGuestSync = {},
                    onResumeGuestSync = {},
                    onOpenNowPlaying = {},
                    onBrowseMusic = {},
                    onCopyCodeNotice = {}
                )
            }
        }

        composeRule.onNodeWithText("SYNC PAUSED").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_host_prev_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_next_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_pause_resume_sync_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Resume Sync", substring = true)
    }

    @Test
    fun hostRoomControls_endButtonListenersPopupAndCollapsibleQrCard() {
        var endClicks = 0
        val room = sampleRoom().copy(
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin"),
                mapOf("uid" to "guest_1", "displayName" to "Alice", "role" to "guest")
            )
        )
        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "HostUser",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.ADMIN,
                        roomDoc = room
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "host_1",
                            email = "host@example.com",
                            fullName = "HostUser",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(activeTrack = room.toTrackOrNull(), isPlaying = true),
                    progressState = PlaybackProgressState(currentTimeSec = 30.0, durationSec = 180.0),
                    hasMiniPlayer = false,
                    onBack = {},
                    onConnect = {},
                    onDisplayNameChange = {},
                    onJoinCodeChange = {},
                    onCreateRoom = {},
                    onJoinRoom = {},
                    onLeaveRoom = { endClicks++ },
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

        // Top-right End room icon-only button is present without visible text, old header End button is gone, and bottom listeners card/subtitle are removed
        composeRule.onNodeWithTag("listen_together_leave_room_button")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("End room")
        composeRule.onNodeWithText("End room").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_header_leave_button").assertDoesNotExist()
        composeRule.onNodeWithText("You are Host").assertDoesNotExist()
        composeRule.onNodeWithText("Connected · Host").assertIsDisplayed()
        composeRule.onNodeWithText("Room AB3K9M2P · 0 listening").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_participants_card").assertDoesNotExist()

        // Clicking top-right End room opens confirmation dialog; cancel keeps room active, confirm invokes onLeaveRoom
        composeRule.onNodeWithTag("listen_together_leave_room_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_end_room_dialog").assertIsDisplayed()
        assertEquals(0, endClicks)

        composeRule.onNodeWithTag("listen_together_cancel_end_room_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_end_room_dialog").assertDoesNotExist()
        assertEquals(0, endClicks)

        composeRule.onNodeWithTag("listen_together_leave_room_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_confirm_end_room_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, endClicks)

        // Room code card starts collapsed; expanding shows QR code, copy, and share buttons
        composeRule.onNodeWithTag("listen_together_share_room_button").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_room_card_toggle")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_active_code_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_copy_code_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_share_room_button").performScrollTo().assertIsDisplayed()

        // Clicking listener icon opens popup with participant list
        composeRule.onNodeWithTag("listen_together_listeners_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_listeners_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_listeners_dialog").assertDoesNotExist()
    }

    @Test
    fun hostSeesRemoveButtonForListenerInCardAndPopup_andInvokesCallback() {
        var removedUid: String? = null
        var removedName: String? = null
        var promotedUid: String? = null
        var promotedName: String? = null
        val room = sampleRoom().copy(
            participantUids = listOf("host_1", "guest_1"),
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin"),
                mapOf("uid" to "guest_1", "displayName" to "Alice", "role" to "guest")
            )
        )
        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "HostUser",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.ADMIN,
                        roomDoc = room
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "host_1",
                            email = "host@example.com",
                            fullName = "HostUser",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(activeTrack = room.toTrackOrNull(), isPlaying = true),
                    progressState = PlaybackProgressState(currentTimeSec = 30.0, durationSec = 180.0),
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
                    onRemoveParticipant = { uid, name ->
                        removedUid = uid
                        removedName = name
                    },
                    onPromoteToHost = { uid, name ->
                        promotedUid = uid
                        promotedName = name
                    },
                    onOpenNowPlaying = {},
                    onBrowseMusic = {},
                    onCopyCodeNotice = {}
                )
            }
        }

        // Bottom listeners card is removed; participants, Make Host, and Remove actions live inside Listeners popup dialog
        composeRule.onNodeWithTag("listen_together_participants_card").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_listeners_button")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_listeners_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_remove_participant_host_1").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_promote_participant_host_1").assertDoesNotExist()
        composeRule.onNodeWithText("Host").assertIsDisplayed()
        composeRule.onNodeWithText("Listener").assertDoesNotExist()

        // One-click Make Host invokes onPromoteToHost directly
        composeRule.onNodeWithTag("listen_together_promote_participant_guest_1")
            .assertIsDisplayed()
            .assertTextContains("Make Host", substring = true)
            .performClick()
        assertEquals("guest_1", promotedUid)
        assertEquals("Alice", promotedName)

        // Remove action requires confirmation dialog before invoking callback
        composeRule.onNodeWithTag("listen_together_remove_participant_guest_1")
            .assertIsDisplayed()
            .assertTextContains("Remove", substring = true)
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_remove_participant_dialog").assertIsDisplayed()
        assertEquals(null, removedUid)
        composeRule.onNodeWithTag("listen_together_cancel_remove_participant_button").performClick()
        composeRule.waitForIdle()
        assertEquals(null, removedUid)

        composeRule.onNodeWithTag("listen_together_remove_participant_guest_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_confirm_remove_participant_button").performClick()
        composeRule.waitForIdle()
        assertEquals("guest_1", removedUid)
        assertEquals("Alice", removedName)
    }

    @Test
    fun guestSeesListenerLabelInsteadOfRemoveButton_andSteadyHintWhileBuffering() {
        val room = sampleRoom().copy(
            participantUids = listOf("host_1", "guest_1"),
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin"),
                mapOf("uid" to "guest_1", "displayName" to "Alice", "role" to "guest")
            )
        )
        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "Alice",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.GUEST,
                        roomDoc = room,
                        isGuestSyncPaused = false
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "guest_1",
                            email = "alice@example.com",
                            fullName = "Alice",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(
                        activeTrack = room.toTrackOrNull(),
                        isPlaying = true,
                        isBuffering = true,
                        streamLoading = false
                    ),
                    progressState = PlaybackProgressState(currentTimeSec = 45.0, durationSec = 180.0),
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

        // Steady single-line hint stays unchanged during buffering (no flicker on host seek)
        composeRule.onNodeWithText("Only the Host controls playback.")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Buffering Host's track...").assertDoesNotExist()
        composeRule.onNodeWithText("Room AB3K9M2P · 2 listening").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_participants_card").assertDoesNotExist()

        // Guest sees "Listener" badge in popup dialog and never sees "Remove"
        composeRule.onNodeWithTag("listen_together_listeners_button")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("listen_together_listeners_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_remove_participant_guest_1").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_remove_participant_host_1").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_promote_participant_guest_1").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_promote_participant_host_1").assertDoesNotExist()
        composeRule.onNodeWithText("Listener").assertIsDisplayed()
    }

    @Test
    fun hostPlaybackCard_isDimmedAndDisabledWithoutListeners_andActivatesWhenListenerJoins() {
        var playPauseClicks = 0
        var nextClicks = 0
        var prevClicks = 0
        var browseClicks = 0

        val soloHostRoom = sampleRoom().copy(
            participantUids = listOf("host_1"),
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin")
            )
        )
        var roomState by mutableStateOf(soloHostRoom)

        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "HostUser",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.ADMIN,
                        roomDoc = roomState
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "host_1",
                            email = "host@example.com",
                            fullName = "HostUser",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(activeTrack = roomState.toTrackOrNull(), isPlaying = true),
                    progressState = PlaybackProgressState(currentTimeSec = 30.0, durationSec = 180.0),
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
                    onTogglePlayPause = { playPauseClicks++ },
                    onNextTrack = { nextClicks++ },
                    onPreviousTrack = { prevClicks++ },
                    onSeekToSeconds = {},
                    onResyncGuest = {},
                    onOpenNowPlaying = {},
                    onBrowseMusic = { browseClicks++ },
                    onCopyCodeNotice = {}
                )
            }
        }

        // With 0 listeners: controls stay visible in dimmed/disabled state with waiting message
        composeRule.onNodeWithText("WAITING FOR LISTENERS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_host_waiting_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_seek_slider").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("listen_together_host_prev_button").performScrollTo().assertIsNotEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").performScrollTo().assertIsNotEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_next_button").performScrollTo().assertIsNotEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button").performScrollTo().assertIsNotEnabled().performClick()
        assertEquals(0, prevClicks)
        assertEquals(0, playPauseClicks)
        assertEquals(0, nextClicks)
        assertEquals(0, browseClicks)

        // When a listener joins the room: waiting message disappears and controls activate
        roomState = soloHostRoom.copy(
            participantUids = listOf("host_1", "guest_1"),
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin"),
                mapOf("uid" to "guest_1", "displayName" to "Alice", "role" to "guest")
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("NOW SYNCING").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_host_waiting_message").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_seek_slider").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag("listen_together_host_prev_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_next_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, prevClicks)
        assertEquals(1, playPauseClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, browseClicks)
    }

    @Test
    fun hostEmptyPlaybackCard_browseButtonDisabledWithoutListeners_andEnabledWithListener() {
        var browseClicks = 0
        val emptySoloRoom = sampleRoom().copy(
            playing = false,
            trackVideoId = null,
            trackTitle = null,
            trackArtist = null,
            participantUids = listOf("host_1"),
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin")
            )
        )
        var roomState by mutableStateOf(emptySoloRoom)

        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "HostUser",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.ADMIN,
                        roomDoc = roomState
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "host_1",
                            email = "host@example.com",
                            fullName = "HostUser",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(activeTrack = null, isPlaying = false),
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
                    onBrowseMusic = { browseClicks++ },
                    onCopyCodeNotice = {}
                )
            }
        }

        composeRule.onNodeWithTag("listen_together_host_waiting_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_host_browse_button").performScrollTo().assertIsNotEnabled().performClick()
        assertEquals(0, browseClicks)

        roomState = emptySoloRoom.copy(
            participantUids = listOf("host_1", "guest_1"),
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin"),
                mapOf("uid" to "guest_1", "displayName" to "Alice", "role" to "guest")
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("listen_together_host_waiting_message").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_host_browse_button").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, browseClicks)
    }

    @Test
    fun listenTogetherParticipant_syncPausedRoundTripsForGuestAndNeverForAdmin() {
        val pausedGuest = ListenTogetherParticipant(
            uid = "guest_1",
            displayName = "Alice",
            role = "guest",
            joinedAtMs = 1234L,
            syncPaused = true
        )
        val parsedGuest = ListenTogetherParticipant.fromRawMap(pausedGuest.toFirestoreMap())
        assertEquals(true, parsedGuest?.syncPaused)
        assertEquals("guest", parsedGuest?.role)

        val adminAttemptPaused = ListenTogetherParticipant(
            uid = "host_1",
            displayName = "HostUser",
            role = "admin",
            joinedAtMs = 1234L,
            syncPaused = true
        )
        assertEquals(false, adminAttemptPaused.toFirestoreMap()["syncPaused"])
        val parsedAdmin = ListenTogetherParticipant.fromRawMap(
            mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin", "syncPaused" to true)
        )
        assertEquals(false, parsedAdmin?.syncPaused)
    }

    @Test
    fun hostPlaybackCard_disabledWhenAllListenersPauseSync_andEnabledWhenOneResumes() {
        var playPauseClicks = 0
        var nextClicks = 0
        var prevClicks = 0
        var browseClicks = 0
        val allPausedRoom = sampleRoom().copy(
            participantUids = listOf("host_1", "guest_1", "guest_2"),
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin", "syncPaused" to false),
                mapOf("uid" to "guest_1", "displayName" to "Alice", "role" to "guest", "syncPaused" to true),
                mapOf("uid" to "guest_2", "displayName" to "Bob", "role" to "guest", "syncPaused" to true)
            )
        )
        var roomState by mutableStateOf(allPausedRoom)

        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "HostUser",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.ADMIN,
                        roomDoc = roomState
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "host_1",
                            email = "host@example.com",
                            fullName = "HostUser",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(activeTrack = roomState.toTrackOrNull(), isPlaying = true),
                    progressState = PlaybackProgressState(currentTimeSec = 30.0, durationSec = 180.0),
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
                    onTogglePlayPause = { playPauseClicks++ },
                    onNextTrack = { nextClicks++ },
                    onPreviousTrack = { prevClicks++ },
                    onSeekToSeconds = {},
                    onResyncGuest = {},
                    onOpenNowPlaying = {},
                    onBrowseMusic = { browseClicks++ },
                    onCopyCodeNotice = {}
                )
            }
        }

        // All listeners paused sync -> host controls disabled with paused message
        composeRule.onNodeWithText("LISTENERS PAUSED SYNC").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_host_waiting_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_seek_slider").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("listen_together_host_prev_button").performScrollTo().assertIsNotEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").performScrollTo().assertIsNotEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_next_button").performScrollTo().assertIsNotEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button").performScrollTo().assertIsNotEnabled().performClick()
        assertEquals(0, prevClicks)
        assertEquals(0, playPauseClicks)
        assertEquals(0, nextClicks)
        assertEquals(0, browseClicks)

        // Open listeners dialog and confirm paused label appears
        composeRule.onNodeWithTag("listen_together_listeners_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("listen_together_listeners_dialog").assertIsDisplayed()
        composeRule.onAllNodesWithText("Sync paused").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()

        // One listener resumes sync while the other stays paused -> host controls immediately re-enable
        roomState = allPausedRoom.copy(
            participants = listOf(
                mapOf("uid" to "host_1", "displayName" to "HostUser", "role" to "admin", "syncPaused" to false),
                mapOf("uid" to "guest_1", "displayName" to "Alice", "role" to "guest", "syncPaused" to false),
                mapOf("uid" to "guest_2", "displayName" to "Bob", "role" to "guest", "syncPaused" to true)
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("NOW SYNCING").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("listen_together_host_waiting_message").assertDoesNotExist()
        composeRule.onNodeWithTag("listen_together_seek_slider").performScrollTo().assertIsEnabled()
        composeRule.onNodeWithTag("listen_together_host_prev_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_play_pause_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_next_button").performScrollTo().assertIsEnabled().performClick()
        composeRule.onNodeWithTag("listen_together_host_choose_song_button").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, prevClicks)
        assertEquals(1, playPauseClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, browseClicks)
    }

    @Test
    fun guestJoiningRoom_rendersHostTrackImmediately_andKeepsSliderSlotLockedBeforeDurationResolves() {
        val room = sampleRoom().copy(
            positionMs = 42_000L,
            trackDurationSeconds = null
        )
        val staleLocalTrack = QueueTrack(
            videoId = "staleLocal777",
            title = "Old Local Song",
            artist = "Old Local Artist",
            thumbnail = "",
            durationSeconds = 200
        )

        composeRule.setContent {
            SdMusicTheme {
                ListenTogetherScreen(
                    uiState = ListenTogetherUiState(
                        displayName = "Listener",
                        roomCode = "AB3K9M2P",
                        role = ListenTogetherRole.GUEST,
                        roomDoc = room,
                        isGuestSyncPaused = false
                    ),
                    authState = AuthUiState(
                        user = AuthUser(
                            id = "guest_1",
                            email = "listener@example.com",
                            fullName = "Listener",
                            avatarUrl = ""
                        )
                    ),
                    playerState = MusicPlayerUiState(
                        activeTrack = staleLocalTrack,
                        isPlaying = true,
                        streamLoading = true
                    ),
                    progressState = PlaybackProgressState(currentTimeSec = 123.0, durationSec = 200.0),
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

        // Icon-only leave button for guest has accessibility label and no visible text
        composeRule.onNodeWithTag("listen_together_leave_room_button")
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Leave room")
        composeRule.onNodeWithText("Leave room").assertDoesNotExist()

        // Active synced guest immediately shows Host Song (never flashes Old Local Song)
        composeRule.onNodeWithText("Host Song").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Old Local Song").assertDoesNotExist()

        // Seek slider and placeholder timestamps stay mounted so card height never jumps once duration resolves
        composeRule.onNodeWithTag("listen_together_seek_slider").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("--:--").performScrollTo().assertIsDisplayed()
    }
}
