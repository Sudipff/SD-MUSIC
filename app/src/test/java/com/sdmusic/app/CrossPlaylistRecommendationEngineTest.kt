package com.sdmusic.app.data.personalization

import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.MusicAlbumTrack
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicPlaylistDetails
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.UserPlaylist
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossPlaylistRecommendationEngineTest {

    private fun sampleLibrary(): UserLibraryState {
        val playedTrack = QueueTrack(
            videoId = "seed1",
            title = "Tum Hi Ho",
            artist = "Arijit Singh",
            artists = listOf(MusicArtistRef("Arijit Singh", "UC1")),
            durationSeconds = 262
        )
        val localPlaylist = UserPlaylist(
            id = "up1",
            name = "Late Night Vibes",
            tracks = listOf(
                QueueTrack(
                    videoId = "local_sim",
                    title = "Agar Tum Saath Ho",
                    artist = "Arijit Singh, Alka Yagnik",
                    artists = listOf(MusicArtistRef("Arijit Singh", "UC1")),
                    durationSeconds = 340
                ),
                playedTrack
            )
        )
        return UserLibraryState(
            history = listOf(
                HistoryEntry(
                    track = playedTrack,
                    playedAtMs = System.currentTimeMillis() - 60_000L,
                    playCount = 5,
                    totalPlayedMs = 1_200_000L
                )
            ),
            playlists = listOf(localPlaylist)
        )
    }

    @Test
    fun buildPlaylistSearchQueries_rotatesQueriesFromHistoryAndArtists() {
        val lib = sampleLibrary()
        val profile = UserTasteAnalyzer.buildProfile(lib, selectedLanguages = listOf("hindi"))
        val q0 = CrossPlaylistRecommendationEngine.buildPlaylistSearchQueries(lib, profile, mood = "romance", iteration = 0)
        val q1 = CrossPlaylistRecommendationEngine.buildPlaylistSearchQueries(lib, profile, mood = "romance", iteration = 1)

        assertTrue(q0.isNotEmpty())
        assertTrue(q0.any { it.contains("Tum Hi Ho", ignoreCase = true) && it.contains("playlist", ignoreCase = true) })
        assertTrue(q0.any { it.contains("Arijit Singh", ignoreCase = true) })
        assertFalse(q0.first() == q1.first())
    }

    @Test
    fun discoverFromPlaylists_scansInsideRemoteAndLocalPlaylistsAndBoostsCoOccurrence() = runBlocking {
        val lib = sampleLibrary()
        val profile = UserTasteAnalyzer.buildProfile(lib, selectedLanguages = listOf("hindi"))

        val result = CrossPlaylistRecommendationEngine.discoverFromPlaylists(
            libraryState = lib,
            tasteProfile = profile,
            mood = "all",
            iteration = 0,
            excludeVideoIds = setOf("seed1"),
            searchPlaylists = {
                listOf(
                    MusicSearchItem(type = MusicItemType.PLAYLIST, playlistId = "PL1", title = "Romantic Hits", subtitle = "Playlist"),
                    MusicSearchItem(type = MusicItemType.PLAYLIST, playlistId = "PL2", title = "Soulful Ballads", subtitle = "Playlist")
                )
            },
            fetchPlaylistDetails = { pid ->
                when (pid) {
                    "PL1" -> MusicPlaylistDetails(
                        playlistId = "PL1",
                        browseId = "VLPL1",
                        title = "Romantic Hits",
                        tracks = listOf(
                            MusicAlbumTrack(
                                videoId = "cooccur_1",
                                title = "Channa Mereya",
                                artists = listOf(MusicArtistRef("Arijit Singh", "UC1"))
                            ),
                            MusicAlbumTrack(
                                videoId = "pl1_only",
                                title = "Kesariya",
                                artists = listOf(MusicArtistRef("Pritam", "UC2"))
                            )
                        )
                    )
                    "PL2" -> MusicPlaylistDetails(
                        playlistId = "PL2",
                        browseId = "VLPL2",
                        title = "Soulful Ballads",
                        tracks = listOf(
                            MusicAlbumTrack(
                                videoId = "cooccur_1",
                                title = "Channa Mereya",
                                artists = listOf(MusicArtistRef("Arijit Singh", "UC1"))
                            ),
                            MusicAlbumTrack(
                                videoId = "seed1", // excluded
                                title = "Tum Hi Ho",
                                artists = listOf(MusicArtistRef("Arijit Singh", "UC1"))
                            )
                        )
                    )
                    else -> null
                }
            }
        )

        assertTrue(result.isNotEmpty)
        assertTrue(result.scannedPlaylistCount >= 3) // 2 remote + 1 local
        // Track appearing in BOTH remote playlists must rank #1!
        assertEquals("cooccur_1", result.items.first().videoId)
        assertTrue(result.items.any { it.videoId == "local_sim" })
        assertFalse(result.items.any { it.videoId == "seed1" })
        assertTrue(result.items.any { it.videoId == "pl1_only" })
    }
}
