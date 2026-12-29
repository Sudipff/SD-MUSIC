package com.sdmusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FieldValue
import com.sdmusic.app.data.firestore.GuestSyncCorrectionMode
import com.sdmusic.app.data.firestore.ListenTogetherPlaybackSnapshot
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.firestore.ListenTogetherRole
import com.sdmusic.app.data.firestore.ListenTogetherRoomDoc
import com.sdmusic.app.data.firestore.ListenTogetherSessionStore
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.player.ListenTogetherSessionManager
import com.sdmusic.app.ui.components.QrCodeGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ListenTogetherTest {

    @Test
    fun roomCodeGenerationAndNormalizationMatchContract() {
        repeat(12) {
            val code = ListenTogetherRoomDoc.generateRoomCode()
            assertEquals(8, code.length)
            assertTrue("Generated code should match [A-Z0-9]{8}: $code", ListenTogetherRoomDoc.isValidRoomCode(code))
        }
        assertEquals("AB3K9M2P", ListenTogetherRoomDoc.normalizeRoomCodeInput("ab3k-9m2p xyz"))
        assertFalse(ListenTogetherRoomDoc.isValidRoomCode("SHORT"))
    }

    @Test
    fun qrCodePayloadParserExtractsDeepLinksAndPlainCodes() {
        assertEquals("AB3K9M2P", ListenTogetherRoomDoc.extractRoomCodeFromQr("sdmusic://listen/ab3k9m2p"))
        assertEquals("XY7Z2Q4R", ListenTogetherRoomDoc.extractRoomCodeFromQr("https://sdmusic.app/join?code=xy7z2q4r"))
        assertEquals("K9M2P4T8", ListenTogetherRoomDoc.extractRoomCodeFromQr("  k9m2p4t8  "))
        assertNull(ListenTogetherRoomDoc.extractRoomCodeFromQr("https://example.com/no-code"))
        assertNull(ListenTogetherRoomDoc.extractRoomCodeFromQr(""))
    }

    @Test
    fun createMapAndHostSyncMapPreserveSchemaParityAndDeleteStaleDuration() {
        val trackWithoutDuration = QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Sample Song",
            artist = "Sample Artist",
            thumbnail = "https://example.com/thumb.jpg",
            duration = null,
            durationSeconds = null
        )

        val createMap = ListenTogetherRoomDoc.toCreateMap(
            roomCode = "ab3k9m2p",
            hostUid = "host_uid_1",
            hostName = "Sayan",
            initialTrack = trackWithoutDuration,
            playing = true,
            positionMs = 15_000L,
            playbackSpeed = 1.0f,
            nowEpochMs = 1_700_000_000_000L
        )
        assertFalse("Create map must never include DocumentId 'id'", createMap.containsKey("id"))
        assertEquals("AB3K9M2P", createMap["roomCode"])
        assertEquals("host_uid_1", createMap["hostUid"])
        assertEquals("active", createMap["status"])
        assertEquals(true, createMap["playing"])
        assertFalse(createMap.containsKey("trackDuration"))
        assertFalse(createMap.containsKey("trackDurationSeconds"))

        val syncMap = ListenTogetherRoomDoc.toHostSyncMap(
            track = trackWithoutDuration,
            playing = false,
            positionMs = 42_000L,
            playbackSpeed = 1.25f,
            syncSeq = 5L,
            action = "pause",
            nowEpochMs = 1_700_000_010_000L
        )
        assertFalse("Update map must never include DocumentId 'id'", syncMap.containsKey("id"))
        assertEquals(false, syncMap["playing"])
        assertEquals(42_000L, syncMap["positionMs"])
        assertEquals(5L, syncMap["syncSeq"])
        assertEquals("pause", syncMap["lastAction"])
        assertEquals(FieldValue.delete(), syncMap["trackDuration"])
        assertEquals(FieldValue.delete(), syncMap["trackDurationSeconds"])
    }

    @Test
    fun playbackSnapshotEstimatesLiveDriftWhenPlaying() {
        val track = QueueTrack(
            videoId = "abc12345678",
            title = "Track",
            artist = "Artist",
            thumbnail = ""
        )
        val playingSnapshot = ListenTogetherPlaybackSnapshot(
            track = track,
            playing = true,
            positionMs = 20_000L,
            syncEpochMs = 100_000L,
            playbackSpeed = 1.5,
            syncSeq = 3L,
            lastAction = "play"
        )
        assertEquals(23_000L, playingSnapshot.estimateLivePositionMs(nowEpochMs = 102_000L))

        val pausedSnapshot = playingSnapshot.copy(playing = false)
        assertEquals(20_000L, pausedSnapshot.estimateLivePositionMs(nowEpochMs = 105_000L))
    }

    @Test
    fun qrCodeGeneratorProducesValidBitmap() {
        val bmp = QrCodeGenerator.generateBitmap(
            content = ListenTogetherRoomDoc.buildSharePayload("AB3K9M2P"),
            sizePx = 256
        )
        assertNotNull(bmp)
        assertEquals(256, bmp!!.width)
        assertEquals(256, bmp.height)
    }

    @Test
    fun guestSyncCorrectionAndClockOffsetEliminateOneSecondDrift() {
        val track = QueueTrack(
            videoId = "abc12345678",
            title = "Sync Track",
            artist = "Sync Artist",
            thumbnail = ""
        )
        val snap = ListenTogetherPlaybackSnapshot(
            track = track,
            playing = true,
            positionMs = 30_000L,
            syncEpochMs = 100_000L,
            playbackSpeed = 1.0,
            syncSeq = 4L,
            lastAction = "heartbeat"
        )

        // Small drift (150ms..700ms) during steady playback uses smooth micro-speed catch-up
        val behindCorrection = snap.computeGuestSyncCorrection(
            localPositionMs = 29_600L,
            targetPositionMs = 30_000L,
            baseSpeed = 1.0f,
            fromExplicitSeekOrReady = false
        )
        assertEquals(GuestSyncCorrectionMode.MICRO_SPEED, behindCorrection.mode)
        assertEquals(1.06f, behindCorrection.effectiveSpeed, 0.001f)

        val aheadCorrection = snap.computeGuestSyncCorrection(
            localPositionMs = 30_350L,
            targetPositionMs = 30_000L,
            baseSpeed = 1.0f,
            fromExplicitSeekOrReady = false
        )
        assertEquals(GuestSyncCorrectionMode.MICRO_SPEED, aheadCorrection.mode)
        assertEquals(0.94f, aheadCorrection.effectiveSpeed, 0.001f)

        // Post-buffering READY transition (>240ms drift) or large (>750ms) drift triggers hard seek immediately
        val readyDrift = snap.computeGuestSyncCorrection(
            localPositionMs = 29_100L,
            targetPositionMs = 30_000L,
            baseSpeed = 1.0f,
            fromExplicitSeekOrReady = true
        )
        assertEquals(GuestSyncCorrectionMode.HARD_SEEK, readyDrift.mode)
        assertEquals(30_000L, readyDrift.targetPositionMs)

        // Normal delivery latency (120ms) keeps clock offset at 0ms
        val (minNormal, offsetNormal) = ListenTogetherPlaybackSnapshot.updateObservedClockOffsetMs(
            previousMinSampleMs = null,
            syncEpochMs = 100_000L,
            localArrivalMs = 100_120L
        )
        assertEquals(120L, minNormal)
        assertEquals(0L, offsetNormal)

        // If Guest clock lags Host by 1000ms (arrival reads 99_100 when real delivery is +100ms),
        // clock offset estimation neutralizes the 1-second lag cleanly.
        val (_, offsetLaggingGuest) = ListenTogetherPlaybackSnapshot.updateObservedClockOffsetMs(
            previousMinSampleMs = null,
            syncEpochMs = 100_000L,
            localArrivalMs = 99_100L
        )
        assertEquals(-980L, offsetLaggingGuest)
        val estimatedPos = snap.estimateLivePositionMsWithClockOffset(
            nowEpochMs = 99_100L,
            guestMinusHostClockMs = offsetLaggingGuest
        )
        assertEquals(30_080L, estimatedPos)
    }

    @Test
    fun guestStartupInitialPositionMs_andShouldApplyGuestSeekCorrection_preventStartupAndBufferingReSeeks() {
        assertEquals(0L, com.sdmusic.app.ui.viewmodel.MusicViewModel.guestStartupInitialPositionMs(-500L))
        assertEquals(0L, com.sdmusic.app.ui.viewmodel.MusicViewModel.guestStartupInitialPositionMs(1_500L))
        assertEquals(2_000L, com.sdmusic.app.ui.viewmodel.MusicViewModel.guestStartupInitialPositionMs(2_000L))
        assertEquals(42_500L, com.sdmusic.app.ui.viewmodel.MusicViewModel.guestStartupInitialPositionMs(42_500L))

        assertEquals(false, com.sdmusic.app.ui.viewmodel.MusicViewModel.shouldApplyGuestSeekCorrection(streamLoading = true, isBuffering = false))
        assertEquals(false, com.sdmusic.app.ui.viewmodel.MusicViewModel.shouldApplyGuestSeekCorrection(streamLoading = false, isBuffering = true))
        assertEquals(true, com.sdmusic.app.ui.viewmodel.MusicViewModel.shouldApplyGuestSeekCorrection(streamLoading = false, isBuffering = false))
    }

    @Test
    fun sessionStore_persistsNormalizesAndClearsActiveRoom() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ListenTogetherSessionStore(context)
        store.clear()
        assertNull(store.load())

        store.save("ab3k-9m2p", ListenTogetherRole.GUEST, "  Alex  ")
        val loaded = store.load()
        assertNotNull(loaded)
        assertEquals("AB3K9M2P", loaded?.roomCode)
        assertEquals(ListenTogetherRole.GUEST, loaded?.role)
        assertEquals("Alex", loaded?.displayName)

        // Saving NONE role clears persisted state
        store.save("AB3K9M2P", ListenTogetherRole.NONE, "Alex")
        assertNull(store.load())

        // Saving Host role persists properly and clear removes it
        store.save("XY7Z2Q4R", ListenTogetherRole.ADMIN, "HostUser")
        assertEquals(ListenTogetherRole.ADMIN, store.load()?.role)
        store.clear()
        assertNull(store.load())
    }

    @Test
    fun listenTogetherRoomEnforcesMaxEightParticipants() {
        assertEquals(8, ListenTogetherRoomDoc.MAX_PARTICIPANTS)
    }

    @Test
    fun sessionManager_onAuthUnavailable_preservesPersistedSession_andSignOutClearsIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val app = context.applicationContext as SdMusicApplication
        val store = ListenTogetherSessionStore(context)
        store.save("ROOM8899", ListenTogetherRole.ADMIN, "HostUser")

        val manager = ListenTogetherSessionManager(
            listenTogetherRepository = ListenTogetherRepository(context),
            playerController = app.playerController,
            networkMonitor = app.networkMonitor,
            authClient = app.authClient,
            sessionStore = store
        )

        // Passive null auth (cold start / token refresh / post-app-update relaunch) must keep persisted room
        manager.onAuthUnavailable()
        val preserved = store.load()
        assertNotNull(preserved)
        assertEquals("ROOM8899", preserved?.roomCode)
        assertEquals(ListenTogetherRole.ADMIN, preserved?.role)
        assertFalse(manager.hasActiveRoom)

        // Explicit sign-out clears persisted room
        manager.onAuthSignedOut()
        assertNull(store.load())
    }
}
