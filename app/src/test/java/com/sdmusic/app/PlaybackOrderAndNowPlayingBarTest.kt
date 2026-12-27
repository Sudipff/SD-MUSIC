package com.sdmusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.model.PlaybackOrderMode
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackOrderAndNowPlayingBarTest {

    @Test
    fun playbackOrderMode_cyclesSequentiallyWithoutOverlap() {
        var mode = PlaybackOrderMode.NONE
        assertEquals(RepeatMode.OFF to false, mode.toRepeatAndShuffle())

        mode = mode.next()
        assertEquals(PlaybackOrderMode.REPEAT_ONE, mode)
        assertEquals(RepeatMode.ONE to false, mode.toRepeatAndShuffle())

        mode = mode.next()
        assertEquals(PlaybackOrderMode.REPEAT_ALL, mode)
        assertEquals(RepeatMode.ALL to false, mode.toRepeatAndShuffle())

        mode = mode.next()
        assertEquals(PlaybackOrderMode.SHUFFLE, mode)
        assertEquals(RepeatMode.OFF to true, mode.toRepeatAndShuffle())

        mode = mode.next()
        assertEquals(PlaybackOrderMode.NONE, mode)
        assertEquals(RepeatMode.OFF to false, mode.toRepeatAndShuffle())

        assertEquals(PlaybackOrderMode.REPEAT_ONE, PlaybackOrderMode.resolve(RepeatMode.ONE, false))
        assertEquals(PlaybackOrderMode.REPEAT_ONE, PlaybackOrderMode.resolve(RepeatMode.ONE, true))
        assertEquals(PlaybackOrderMode.REPEAT_ALL, PlaybackOrderMode.resolve(RepeatMode.ALL, false))
        assertEquals(PlaybackOrderMode.REPEAT_ALL, PlaybackOrderMode.resolve(RepeatMode.ALL, true))
        assertEquals(PlaybackOrderMode.SHUFFLE, PlaybackOrderMode.resolve(RepeatMode.OFF, true))
        assertEquals(PlaybackOrderMode.NONE, PlaybackOrderMode.resolve(RepeatMode.OFF, false))
    }

    @Test
    fun resolveNextTrackIndex_andPrequeue_workForAllFourModes() {
        // 1) REPEAT_ONE: auto-end repeats same song; manual Next advances; prequeue disabled
        assertEquals(
            1,
            MusicPlayerController.resolveNextTrackIndex(3, 1, RepeatMode.ONE, false, fromAutoEnd = true)
        )
        assertEquals(
            2,
            MusicPlayerController.resolveNextTrackIndex(3, 2, RepeatMode.ONE, false, fromAutoEnd = true)
        )
        assertEquals(
            0,
            MusicPlayerController.resolveNextTrackIndex(1, 0, RepeatMode.ONE, false, fromAutoEnd = true)
        )
        assertEquals(
            2,
            MusicPlayerController.resolveNextTrackIndex(3, 1, RepeatMode.ONE, false, fromAutoEnd = false)
        )
        assertEquals(
            0,
            MusicPlayerController.resolveNextTrackIndex(3, 2, RepeatMode.ONE, false, fromAutoEnd = false)
        )
        assertNull(
            MusicPlayerController.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 1,
                repeatMode = RepeatMode.ONE,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )

        // 2) REPEAT_ALL: sequential advance and wrap around last -> 0
        assertEquals(
            1,
            MusicPlayerController.resolveNextTrackIndex(3, 0, RepeatMode.ALL, false, fromAutoEnd = true)
        )
        assertEquals(
            0,
            MusicPlayerController.resolveNextTrackIndex(3, 2, RepeatMode.ALL, false, fromAutoEnd = true)
        )
        assertEquals(
            0,
            MusicPlayerController.resolveNextTrackIndex(1, 0, RepeatMode.ALL, false, fromAutoEnd = true)
        )
        assertEquals(
            0,
            MusicPlayerController.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 2,
                repeatMode = RepeatMode.ALL,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )

        // 3) SHUFFLE: avoids repeating current track, honors valid preferred index
        val collidedNext = MusicPlayerController.resolveNextTrackIndex(
            queueSize = 4,
            currentTrackIndex = 2,
            repeatMode = RepeatMode.OFF,
            shuffleEnabled = true,
            fromAutoEnd = true,
            randomInt = { 2 }
        )
        assertNotEquals(2, collidedNext)
        assertEquals(3, collidedNext)

        val preferredNext = MusicPlayerController.resolveNextTrackIndex(
            queueSize = 4,
            currentTrackIndex = 2,
            repeatMode = RepeatMode.OFF,
            shuffleEnabled = true,
            fromAutoEnd = false,
            preferredShuffleNextIndex = 0,
            randomInt = { 1 }
        )
        assertEquals(0, preferredNext)

        val invalidPreferredFallback = MusicPlayerController.resolveNextTrackIndex(
            queueSize = 4,
            currentTrackIndex = 2,
            repeatMode = RepeatMode.OFF,
            shuffleEnabled = true,
            fromAutoEnd = true,
            preferredShuffleNextIndex = 2,
            randomInt = { 1 }
        )
        assertEquals(1, invalidPreferredFallback)

        assertNull(
            MusicPlayerController.resolveNextTrackIndex(
                queueSize = 1,
                currentTrackIndex = 0,
                repeatMode = RepeatMode.OFF,
                shuffleEnabled = true,
                fromAutoEnd = true
            )
        )
        assertEquals(
            0,
            MusicPlayerController.resolveNextTrackIndex(
                queueSize = 1,
                currentTrackIndex = 0,
                repeatMode = RepeatMode.OFF,
                shuffleEnabled = true,
                fromAutoEnd = false
            )
        )

        // 4) NONE: sequential; stops at end on auto-end; wraps on manual Next; prequeue null at end
        assertEquals(
            1,
            MusicPlayerController.resolveNextTrackIndex(3, 0, RepeatMode.OFF, false, fromAutoEnd = true)
        )
        assertNull(
            MusicPlayerController.resolveNextTrackIndex(3, 2, RepeatMode.OFF, false, fromAutoEnd = true)
        )
        assertEquals(
            0,
            MusicPlayerController.resolveNextTrackIndex(3, 2, RepeatMode.OFF, false, fromAutoEnd = false)
        )
        assertNull(
            MusicPlayerController.resolveNextTrackIndexForPrequeue(
                queueSize = 3,
                currentTrackIndex = 2,
                repeatMode = RepeatMode.OFF,
                shuffleEnabled = false,
                sleepTimerEndOfTrack = false,
                isListenTogetherGuest = false
            )
        )
    }

    @Test
    fun playerController_cyclePlaybackOrderMode_updatesStateSequentially() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.sdmusic.app.player.PlaybackSessionStore(context)
            .savePlaybackOrder(RepeatMode.OFF, false, commitImmediately = true)
        val controller = MusicPlayerController(context, MusicRepository(MusicApiClient()))
        try {
            assertEquals(RepeatMode.OFF, controller.state.value.repeatMode)
            assertFalse(controller.state.value.shuffleEnabled)

            assertEquals(PlaybackOrderMode.REPEAT_ONE, controller.cyclePlaybackOrderMode())
            assertEquals(RepeatMode.ONE, controller.state.value.repeatMode)
            assertFalse(controller.state.value.shuffleEnabled)

            assertEquals(PlaybackOrderMode.REPEAT_ALL, controller.cyclePlaybackOrderMode())
            assertEquals(RepeatMode.ALL, controller.state.value.repeatMode)
            assertFalse(controller.state.value.shuffleEnabled)

            assertEquals(PlaybackOrderMode.SHUFFLE, controller.cyclePlaybackOrderMode())
            assertEquals(RepeatMode.OFF, controller.state.value.repeatMode)
            assertTrue(controller.state.value.shuffleEnabled)

            assertEquals(PlaybackOrderMode.NONE, controller.cyclePlaybackOrderMode())
            assertEquals(RepeatMode.OFF, controller.state.value.repeatMode)
            assertFalse(controller.state.value.shuffleEnabled)
        } finally {
            controller.stopAndDismissPlayer(clearPersistedSession = false)
        }
    }

    @Test
    fun playbackOrderMode_persistsAcrossFreshStoreAndControllerAndSessionClear() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.sdmusic.app.player.PlaybackSessionStore(context)
        val modes = listOf(
            PlaybackOrderMode.REPEAT_ONE,
            PlaybackOrderMode.REPEAT_ALL,
            PlaybackOrderMode.SHUFFLE,
            PlaybackOrderMode.NONE
        )

        modes.forEach { mode ->
            val (repeat, shuffle) = mode.toRepeatAndShuffle()
            store.savePlaybackOrder(repeat, shuffle, commitImmediately = true)
            store.clear(commitImmediately = true)

            val freshStore = com.sdmusic.app.player.PlaybackSessionStore(context)
            assertEquals(repeat to shuffle, freshStore.loadPlaybackOrder())

            val freshController = MusicPlayerController(
                context = context,
                repository = MusicRepository(MusicApiClient()),
                sessionStore = freshStore
            )
            try {
                assertEquals(repeat, freshController.state.value.repeatMode)
                assertEquals(shuffle, freshController.state.value.shuffleEnabled)
            } finally {
                freshController.stopAndDismissPlayer(clearPersistedSession = false)
            }
        }
    }
}
