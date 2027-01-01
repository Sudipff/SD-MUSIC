package com.sdmusic.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.model.PlaybackOrderMode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MusicPlayerUiState
import com.sdmusic.app.player.PlaybackProgressState
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.screens.NowPlayingScreen
import com.sdmusic.app.ui.screens.audioDeviceNameExtractor
import com.sdmusic.app.ui.screens.resolveActiveOutputDevice
import com.sdmusic.app.ui.screens.resolveConnectedBluetoothAudioName
import com.sdmusic.app.ui.screens.resolveInstalledPhoneName
import com.sdmusic.app.ui.theme.SdMusicTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class NowPlayingBottomBarUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDownAudioMocks() {
        audioDeviceNameExtractor = { it.productName?.toString() }
        SdMusicPlaybackService.setPreferredAudioOutputDevice(null, null)
    }

    @Test
    fun nowPlayingBottomBar_replacesCommentWithQueue_addsModeButton_andOpensListenTogether() {
        val track = QueueTrack(
            videoId = "trk_test_1",
            title = "Test Melody",
            artist = "Test Artist",
            thumbnail = "",
            duration = "3:30",
            durationSeconds = 210
        )
        var listenTogetherClicks = 0
        var playerState by mutableStateOf(
            MusicPlayerUiState(
                activeTrack = track,
                queue = listOf(track),
                currentTrackIndex = 0,
                repeatMode = RepeatMode.OFF,
                shuffleEnabled = false
            )
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 10.0, durationSec = 210.0))

        composeTestRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = playerState,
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
                    onOpenAlbum = { _, _ -> },
                    onOpenListenTogether = { listenTogetherClicks += 1 },
                    onCyclePlaybackOrderMode = {
                        val next = PlaybackOrderMode.resolve(playerState.repeatMode, playerState.shuffleEnabled).next()
                        val (r, s) = next.toRepeatAndShuffle()
                        playerState = playerState.copy(repeatMode = r, shuffleEnabled = s)
                    }
                )
            }
        }

        // Comment/info button removed from bottom bar
        composeTestRule.onNodeWithTag("np_mode_info").assertDoesNotExist()

        // Queue icon moved inside center pill, right of Listen Together and left of playback mode button
        val listenBounds = composeTestRule.onNodeWithTag("np_mode_listen_together").assertIsDisplayed().getBoundsInRoot()
        val playerBounds = composeTestRule.onNodeWithTag("np_mode_player").assertIsDisplayed().getBoundsInRoot()
        val queueBounds = composeTestRule.onNodeWithTag("np_mode_queue").assertIsDisplayed().getBoundsInRoot()
        val modeBounds = composeTestRule.onNodeWithTag("np_mode_playback_order").assertIsDisplayed().getBoundsInRoot()
        assertTrue("Player button should be right of Listen Together", playerBounds.left > listenBounds.left)
        assertTrue("Queue button should be right of Player", queueBounds.left > playerBounds.left)
        assertTrue("Playback mode button should be right of Queue", modeBounds.left > queueBounds.left)

        // Two-people icon directly opens Listen Together
        composeTestRule.onNodeWithTag("np_mode_listen_together").performClick()
        assertEquals(1, listenTogetherClicks)

        // Rightmost mode button cycles: None -> Repeat One -> Repeat All -> Shuffle -> None
        composeTestRule.onNodeWithContentDescription("Repeat & Shuffle: Off").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Repeat: One").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Repeat: All").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Shuffle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("np_mode_playback_order").performClick()
        composeTestRule.onNodeWithContentDescription("Repeat & Shuffle: Off").assertIsDisplayed()
    }

    @Test
    fun resolveConnectedBluetoothAudioName_prioritizesA2dpAndBleOverScoAndSpeaker() {
        val speaker = AudioDeviceInfoBuilder.newBuilder()
            .setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            .build()
        val sco = AudioDeviceInfoBuilder.newBuilder()
            .setType(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            .build()
        val a2dp = AudioDeviceInfoBuilder.newBuilder()
            .setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            .build()
        val bleHeadset = AudioDeviceInfoBuilder.newBuilder()
            .setType(AudioDeviceInfo.TYPE_BLE_HEADSET)
            .build()

        audioDeviceNameExtractor = { info ->
            when (info.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone Speaker"
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Car HandsFree"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Sony WH-1000XM5"
                AudioDeviceInfo.TYPE_BLE_HEADSET -> "Pixel Buds Pro 2"
                else -> null
            }
        }

        assertNull(resolveConnectedBluetoothAudioName(arrayOf(speaker)))
        assertEquals("Sony WH-1000XM5", resolveConnectedBluetoothAudioName(arrayOf(speaker, sco, a2dp)))
        assertEquals("Pixel Buds Pro 2", resolveConnectedBluetoothAudioName(arrayOf(speaker, bleHeadset)))
    }

    @Test
    fun nowPlayingBottomBar_showsBluetoothDeviceNameWhenConnected_andSwitchesViaAudioOutputSheet() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val shadowAudioManager = Shadows.shadowOf(audioManager)
        val expectedPhoneName = resolveInstalledPhoneName(context)

        val speaker = AudioDeviceInfoBuilder.newBuilder()
            .setType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            .build()
        val btHeadset = AudioDeviceInfoBuilder.newBuilder()
            .setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            .build()

        audioDeviceNameExtractor = { info ->
            when (info.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in Speaker"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "boAt Rockerz 255"
                else -> null
            }
        }

        shadowAudioManager.setOutputDevices(listOf(speaker))
        assertFalse(resolveActiveOutputDevice(context).isBluetooth)
        assertEquals(expectedPhoneName, resolveActiveOutputDevice(context).name)

        val track = QueueTrack(
            videoId = "trk_bt_1",
            title = "Audio Route Song",
            artist = "Test Artist",
            thumbnail = "",
            duration = "3:10",
            durationSeconds = 190
        )
        val playerState = MusicPlayerUiState(
            activeTrack = track,
            queue = listOf(track),
            currentTrackIndex = 0
        )
        val progressFlow = MutableStateFlow(PlaybackProgressState(currentTimeSec = 5.0, durationSec = 190.0))

        composeTestRule.setContent {
            SdMusicTheme {
                NowPlayingScreen(
                    playerState = playerState,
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

        // Initially no Bluetooth device -> shows phone model name
        composeTestRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true)
            .assertTextEquals(expectedPhoneName)
        composeTestRule.onNodeWithContentDescription("Bluetooth audio device", useUnmergedTree = true)
            .assertDoesNotExist()

        // Connect Bluetooth audio device -> updates live to show Bluetooth device name
        composeTestRule.runOnIdle {
            shadowAudioManager.addOutputDevice(btHeadset, true)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true)
            .assertTextEquals("boAt Rockerz 255")
        composeTestRule.onNodeWithContentDescription("Bluetooth audio device", useUnmergedTree = true)
            .assertIsDisplayed()

        // Tap output device label -> opens bottom popup titled "Audio output"
        composeTestRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("audio_output_bottom_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("audio_output_sheet_title").assertTextEquals("Audio output")
        val btOptionKey = "bt_${AudioDeviceInfo.TYPE_BLUETOOTH_A2DP}_${btHeadset.id}"
        composeTestRule.onNodeWithTag("audio_output_option_$btOptionKey").assertIsDisplayed()
        composeTestRule.onNodeWithTag("audio_output_subtitle_$btOptionKey", useUnmergedTree = true)
            .assertTextEquals("Playing here")
        composeTestRule.onNodeWithTag("audio_output_selected_$btOptionKey", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("audio_output_option_phone_speaker").assertIsDisplayed()
        composeTestRule.onNodeWithTag("audio_output_subtitle_phone_speaker", useUnmergedTree = true)
            .assertTextEquals("Phone speaker")
        composeTestRule.onNodeWithTag("audio_output_volume_row").assertIsDisplayed()

        // Select Phone speaker -> switches routing & label to phone model name
        composeTestRule.onNodeWithTag("audio_output_option_phone_speaker")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("audio_output_bottom_sheet").assertDoesNotExist()
        composeTestRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true)
            .assertTextEquals(expectedPhoneName)
        composeTestRule.onNodeWithContentDescription("Bluetooth audio device", useUnmergedTree = true)
            .assertDoesNotExist()
        assertEquals("phone_speaker", SdMusicPlaybackService.preferredAudioOutputKeyFlow.value)

        // Tap again -> Phone speaker shows "Playing here", switch back to Bluetooth device
        composeTestRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("audio_output_selected_phone_speaker", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("audio_output_subtitle_phone_speaker", useUnmergedTree = true)
            .assertTextEquals("Playing here")
        composeTestRule.onNodeWithTag("audio_output_option_$btOptionKey")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true)
            .assertTextEquals("boAt Rockerz 255")
        composeTestRule.onNodeWithContentDescription("Bluetooth audio device", useUnmergedTree = true)
            .assertIsDisplayed()
        assertEquals(btOptionKey, SdMusicPlaybackService.preferredAudioOutputKeyFlow.value)

        // Disconnect Bluetooth audio device -> reverts to phone model name
        composeTestRule.runOnIdle {
            shadowAudioManager.removeOutputDevice(btHeadset, true)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("np_output_device_label", useUnmergedTree = true)
            .assertTextEquals(expectedPhoneName)
        composeTestRule.onNodeWithContentDescription("Bluetooth audio device", useUnmergedTree = true)
            .assertDoesNotExist()
    }
}
