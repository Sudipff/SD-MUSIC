package com.sdmusic.app.data.model

import com.sdmusic.app.data.firestore.UserPreferencesDoc
import com.sdmusic.app.data.prefs.MusicUserPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistRelevanceFilterTest {

    @Test
    fun sadPlaylist_rejectsClearlyConflictingMoodTracks_andKeepsAmbiguousAndSad() {
        val details = MusicPlaylistDetails(
            playlistId = "pl_sad",
            browseId = "VLpl_sad",
            title = "Hindi Sad Songs",
            tracks = listOf(
                MusicAlbumTrack(videoId = "1", title = "Arijit Singh Emotional Breakup Song"),
                MusicAlbumTrack(videoId = "2", title = "Channa Mereya"),
                MusicAlbumTrack(videoId = "3", title = "Club DJ Party Remix"),
                MusicAlbumTrack(videoId = "4", title = "Hanuman Chalisa Bhajan")
            )
        )

        val filtered = PlaylistRelevanceFilter.filterTracks(details, details.tracks)
        val ids = filtered.map { it.videoId }
        assertEquals(listOf("1", "2"), ids)
    }

    @Test
    fun devotionalPlaylist_rejectsPartyRapWorkout_andKeepsBhajanAndAmbiguous() {
        val details = MusicPlaylistDetails(
            playlistId = "pl_dev",
            browseId = "VLpl_dev",
            title = "Morning Bhakti Bhajan",
            tracks = listOf(
                MusicAlbumTrack(videoId = "1", title = "Shiv Tandav Stotram"),
                MusicAlbumTrack(videoId = "2", title = "Peaceful Flute Melody"),
                MusicAlbumTrack(videoId = "3", title = "Hardcore Gym Workout Pump"),
                MusicAlbumTrack(videoId = "4", title = "Desi Rap Trap Freestyle")
            )
        )

        val filtered = PlaylistRelevanceFilter.filterTracks(details, details.tracks)
        val ids = filtered.map { it.videoId }
        assertEquals(listOf("1", "2"), ids)
    }

    @Test
    fun hindiPlaylist_rejectsBengaliScriptTracks_andKeepsHindiAndLatinTracks() {
        val details = MusicPlaylistDetails(
            playlistId = "pl_hi",
            browseId = "VLpl_hi",
            title = "Best Hindi Songs",
            tracks = listOf(
                MusicAlbumTrack(videoId = "1", title = "केसरिया तेरा इश्क"),
                MusicAlbumTrack(videoId = "2", title = "Tum Hi Ho"),
                MusicAlbumTrack(videoId = "3", title = "আমার সোনার বাংলা গান")
            )
        )

        val filtered = PlaylistRelevanceFilter.filterTracks(details, details.tracks)
        val ids = filtered.map { it.videoId }
        assertEquals(listOf("1", "2"), ids)
    }

    @Test
    fun filterTracks_whenAllWouldBeRejected_fallsBackToOriginalList() {
        val details = MusicPlaylistDetails(
            playlistId = "pl_fallback",
            browseId = "VLpl_fallback",
            title = "Sad Songs",
            tracks = listOf(
                MusicAlbumTrack(videoId = "1", title = "Party DJ Dance Mix"),
                MusicAlbumTrack(videoId = "2", title = "Wedding Bhangra Remix")
            )
        )

        val filtered = PlaylistRelevanceFilter.filterTracks(details, details.tracks)
        assertEquals(listOf("1", "2"), filtered.map { it.videoId })
    }

    @Test
    fun scorePlaylistAuthority_ranksOfficialCuratedPlaylistAboveVagueMixedList() {
        val official = MusicSearchItem(
            type = MusicItemType.PLAYLIST,
            playlistId = "pl_official",
            title = "Hindi Sad Songs",
            subtitle = "Playlist • T-Series • 45 songs"
        )
        val randomMixed = MusicSearchItem(
            type = MusicItemType.PLAYLIST,
            playlistId = "pl_random",
            title = "All In One Random Mixed Songs",
            subtitle = "Playlist • User123 • 120 songs"
        )

        assertTrue(
            PlaylistRelevanceFilter.scorePlaylistAuthority(official) >
                PlaylistRelevanceFilter.scorePlaylistAuthority(randomMixed)
        )
    }

    @Test
    fun buildFallbackSearchQuery_formatsLanguageAndMood() {
        val intent = PlaylistRelevanceFilter.detectIntent("Hindi Sad Breakup Mix")
        assertEquals("hindi sad songs", PlaylistRelevanceFilter.buildFallbackSearchQuery(intent))
    }

    @Test
    fun romanticPlaylist_rejectsSadPartyWorkoutAndDevotionalTracks() {
        val details = MusicPlaylistDetails(
            playlistId = "pl_rom",
            browseId = "VLpl_rom",
            title = "Bengali Romantic Songs",
            tracks = listOf(
                MusicAlbumTrack(videoId = "1", title = "Premer Gaan", artists = listOf(MusicArtistRef("Anupam Roy"))),
                MusicAlbumTrack(videoId = "2", title = "Heartbreak Breakup Sad Version"),
                MusicAlbumTrack(videoId = "3", title = "Club DJ Party Remix"),
                MusicAlbumTrack(videoId = "4", title = "Hindi Love Song", artists = listOf(MusicArtistRef("Karan Aujla"))),
                MusicAlbumTrack(videoId = "5", title = "Tumi Amar")
            )
        )

        val filtered = PlaylistRelevanceFilter.filterTracks(details, details.tracks)
        assertEquals(listOf("1", "5"), filtered.map { it.videoId })
    }

    @Test
    fun preferences_defaultStrictPlaylistMatchKeepPlaybackClosedAndVibrationToTrue() {
        val prefs = MusicUserPreferences()
        val doc = UserPreferencesDoc()

        assertTrue(prefs.strictPlaylistMatch)
        assertTrue(prefs.keepPlaybackWhenAppClosed)
        assertTrue(prefs.vibrationEnabled)
        assertTrue(doc.strictPlaylistMatch)
        assertTrue(doc.keepPlaybackWhenAppClosed)
        assertTrue(doc.toMusicUserPreferences().strictPlaylistMatch)
        assertTrue(doc.toMusicUserPreferences().keepPlaybackWhenAppClosed)
        assertTrue(doc.toMusicUserPreferences().vibrationEnabled)
    }
}
