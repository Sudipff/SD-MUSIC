package com.sdmusic.app

import com.sdmusic.app.data.firestore.GlobalTrackHealthDoc
import com.sdmusic.app.data.model.PlaybackError
import com.sdmusic.app.data.model.PlaybackErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GlobalTrackHealthTest {

    @Test
    fun isGenuineGlobalUnplayableFailure_acceptsOnlyRealPermanentOnlineFailures() {
        assertTrue(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.UNAVAILABLE, "All audio sources failed (404)."),
                isOnline = true
            )
        )
        assertTrue(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.INVALID_TRACK, "Invalid track identifier."),
                isOnline = true
            )
        )

        // Never report offline
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.UNAVAILABLE, "All audio sources failed."),
                isOnline = false
            )
        )

        // Never report network / timeout / decode / unknown
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.NETWORK, "No internet connection."),
                isOnline = true
            )
        )
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.TIMEOUT, "Stream timed out."),
                isOnline = true
            )
        )
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.MEDIA_DECODE, "Audio decoding failed."),
                isOnline = true
            )
        )
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.UNKNOWN, "Unexpected error."),
                isOnline = true
            )
        )

        // Reject transient messages even when tagged UNAVAILABLE
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.UNAVAILABLE, "Request timed out on slow connection."),
                isOnline = true
            )
        )
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.UNAVAILABLE, "HTTP 503 temporarily unavailable"),
                isOnline = true
            )
        )
        assertFalse(
            GlobalTrackHealthDoc.isGenuineGlobalUnplayableFailure(
                PlaybackError(PlaybackErrorCode.UNAVAILABLE, "LOGIN_REQUIRED: Sign in to confirm"),
                isOnline = true
            )
        )
    }

    @Test
    fun isActivelyBlocked_enforcesThreeUserThresholdAndSevenDayExpiry() {
        val now = 1_750_000_000_000L
        val twoVotes = GlobalTrackHealthDoc(
            videoId = "trackA",
            reporterUids = listOf("u1", "u2"),
            failureVoteCount = 2,
            globallyBlocked = true,
            blockedAtMs = now
        )
        assertFalse(twoVotes.isActivelyBlocked(now))

        val threeVotesFresh = GlobalTrackHealthDoc(
            videoId = "trackB",
            reporterUids = listOf("u1", "u2", "u3"),
            failureVoteCount = 3,
            globallyBlocked = true,
            blockedAtMs = now - (2L * 24L * 60L * 60L * 1000L)
        )
        assertTrue(threeVotesFresh.isActivelyBlocked(now))

        val threeVotesExpired = threeVotesFresh.copy(
            blockedAtMs = now - GlobalTrackHealthDoc.BLOCK_EXPIRY_MS - 1_000L
        )
        assertFalse(threeVotesExpired.isActivelyBlocked(now))
    }

    @Test
    fun payloadMaps_matchSecurityRulesThresholdAndInitialState() {
        val createMap = GlobalTrackHealthDoc.toCreateMap(
            reporterUid = "alice",
            videoId = "abc12345",
            title = "Song",
            artist = "Artist",
            errorCode = "UNAVAILABLE",
            reason = "404 Not Found"
        )
        assertEquals(listOf("alice"), createMap["reporterUids"])
        assertEquals(1, createMap["failureVoteCount"])
        assertEquals(false, createMap["globallyBlocked"])
        assertEquals(0L, createMap["blockedAtMs"])

        val updateMap3 = GlobalTrackHealthDoc.toUpdateMap(
            reporterUids = listOf("alice", "bob", "charlie"),
            blockedAtMs = 12345L,
            title = "Song",
            artist = "Artist",
            errorCode = "UNAVAILABLE",
            reason = "404 Not Found"
        )
        assertEquals(3, updateMap3["failureVoteCount"])
        assertEquals(true, updateMap3["globallyBlocked"])
        assertEquals(12345L, updateMap3["blockedAtMs"])

        val retractMap = GlobalTrackHealthDoc.toRetractUpdateMap(
            remainingUids = listOf("bob", "charlie"),
            existingBlockedAtMs = 12345L
        )
        assertEquals(2, retractMap["failureVoteCount"])
        assertEquals(false, retractMap["globallyBlocked"])
        assertEquals(0L, retractMap["blockedAtMs"])
    }
}
