package com.sdmusic.app

import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.personalization.AnonymizedTasteVector
import com.sdmusic.app.data.personalization.CollaborativeFilteringEngine
import com.sdmusic.app.data.personalization.MoodActivityPlaylists
import com.sdmusic.app.data.personalization.UserTasteAnalyzer
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecommendationAndSearchHistoryTest {

    @Test
    fun collaborativeFiltering_recommendsUnseenTracksFromSimilarUsersOnly() {
        val target = AnonymizedTasteVector(
            userId = "me",
            topArtists = listOf("arijit singh", "shreya ghoshal"),
            topLanguages = listOf("hindi"),
            topStyles = listOf("romantic"),
            topVideoIds = listOf("vid_a"),
            likedVideoIds = listOf("vid_b")
        )
        val similarPeer = AnonymizedTasteVector(
            userId = "peer_sim",
            topArtists = listOf("arijit singh", "atif aslam"),
            topLanguages = listOf("hindi"),
            topStyles = listOf("romantic"),
            topVideoIds = listOf("vid_a", "vid_new_1"),
            likedVideoIds = listOf("vid_new_2", "vid_disliked")
        )
        val unrelatedPeer = AnonymizedTasteVector(
            userId = "peer_diff",
            topArtists = listOf("metallica"),
            topLanguages = listOf("english"),
            topStyles = listOf("rock"),
            topVideoIds = listOf("vid_metal"),
            likedVideoIds = listOf("vid_metal_2")
        )

        val result = CollaborativeFilteringEngine.recommend(
            target = target,
            peers = listOf(similarPeer, unrelatedPeer),
            alreadyHeardVideoIds = setOf("vid_a"),
            dislikedVideoIds = setOf("vid_disliked"),
            dislikedArtists = emptySet()
        )

        assertEquals(1, result.matchedListenerCount)
        assertTrue(result.recommendedVideoIds.contains("vid_new_2"))
        assertTrue(result.recommendedVideoIds.contains("vid_new_1"))
        assertFalse(result.recommendedVideoIds.contains("vid_a"))
        assertFalse(result.recommendedVideoIds.contains("vid_disliked"))
        assertFalse(result.recommendedVideoIds.contains("vid_metal"))
        assertTrue(result.recommendedArtists.contains("atif aslam"))
    }

    @Test
    fun tasteAnalyzer_rewardsFullListensAndDownWeightsQuickSkips() {
        val now = 1_700_000_000_000L
        val listenedTrack = QueueTrack(
            videoId = "full_listen_1",
            title = "Soulful Ballad",
            artist = "Arijit Singh",
            thumbnail = "",
            durationSeconds = 200
        )
        val skippedTrack = QueueTrack(
            videoId = "skip_1",
            title = "Random Track",
            artist = "Badshah",
            thumbnail = "",
            durationSeconds = 200
        )

        val library = UserLibraryState(
            history = listOf(
                HistoryEntry(track = listenedTrack, playedAtMs = now - 10_000L, playCount = 1, totalPlayedMs = 190_000L),
                HistoryEntry(track = skippedTrack, playedAtMs = now - 5_000L, playCount = 1, totalPlayedMs = 8_000L)
            )
        )

        val profile = UserTasteAnalyzer.buildProfile(
            libraryState = library,
            selectedLanguages = emptyList(),
            nowMs = now
        )

        val fullArtistScore = profile.artistWeights["arijit singh"] ?: 0.0
        val skippedArtistScore = profile.artistWeights["badshah"] ?: 0.0
        assertTrue("Expected full listen artist weight ($fullArtistScore) > skipped ($skippedArtistScore)", fullArtistScore > skippedArtistScore * 2.0)
        assertEquals("full_listen_1", profile.seedVideoIds.firstOrNull())
    }

    @Test
    fun curatedMoodPlaylists_buildLanguageAwareRotatingQueries() {
        val workout = MoodActivityPlaylists.ALL.first { it.id == "curated_workout" }
        val q0 = workout.buildQuery(listOf("bengali"), refreshCycle = 0)
        val q1 = workout.buildQuery(listOf("bengali"), refreshCycle = 1)
        assertTrue(q0.contains("Bengali", ignoreCase = true))
        assertTrue(q0.contains("workout", ignoreCase = true))
        assertTrue(q0 != q1)
    }

    @Test
    fun searchHistory_encodeDecodeDeduplicatesAndCaps() {
        val rawList = (1..25).map { "query $it" } + listOf("Query 1", "   ", "QUERY 2")
        val encoded = MusicPreferencesRepository.encodeSearchHistory(rawList)
        val decoded = MusicPreferencesRepository.decodeSearchHistory(encoded)
        assertEquals(MusicPreferencesRepository.MAX_SEARCH_HISTORY_ITEMS, decoded.size)
        assertEquals("query 1", decoded.first())
        assertEquals(decoded.map { it.lowercase() }.distinct().size, decoded.size)
    }
}
