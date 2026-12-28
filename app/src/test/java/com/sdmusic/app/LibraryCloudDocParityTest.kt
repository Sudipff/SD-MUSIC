package com.sdmusic.app

import com.sdmusic.app.data.firestore.HistoryTrackDoc
import com.sdmusic.app.data.firestore.LikedTrackDoc
import com.sdmusic.app.data.firestore.PlaylistTrackDoc
import com.sdmusic.app.data.firestore.UserPlaylistDoc
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryCloudDocParityTest {

    private val httpThumbTrack = QueueTrack(
        videoId = "abc_123-XYZ",
        title = "Test Song",
        artist = "Test Artist",
        artists = listOf(MusicArtistRef(name = "Test Artist", browseId = "UC123")),
        album = MusicAlbumRef(name = "Test Album", browseId = "MPRE123"),
        thumbnail = "http://example.com/cover.jpg",
        duration = "3:30",
        durationSeconds = 210
    )

    private val contentThumbTrack = httpThumbTrack.copy(
        thumbnail = "content://media/external/audio/albumart/42"
    )

    @Test
    fun likedTrackDoc_createAndUpdateSanitizeThumbnailAndMatchRulesKeys() {
        val createMap = LikedTrackDoc.toCreateMap("uid_1", httpThumbTrack, 1700000000000L)
        assertEquals("https://example.com/cover.jpg", createMap["thumbnail"])
        assertTrue(
            createMap.keys.containsAll(
                listOf("userId", "videoId", "title", "artist", "thumbnail", "likedAtMs", "createdAt", "updatedAt")
            )
        )
        assertEquals(210L, createMap["durationSeconds"])

        val contentCreateMap = LikedTrackDoc.toCreateMap("uid_1", contentThumbTrack, 1700000000000L)
        assertEquals("", contentCreateMap["thumbnail"])

        val updateMap = LikedTrackDoc.toUpdateMap(httpThumbTrack, 1700000005000L)
        assertEquals("https://example.com/cover.jpg", updateMap["thumbnail"])
        assertFalse(updateMap.containsKey("userId"))
        assertFalse(updateMap.containsKey("videoId"))
        assertFalse(updateMap.containsKey("createdAt"))
        assertTrue(updateMap.containsKey("updatedAt"))
    }

    @Test
    fun historyTrackDoc_createAndUpdateMatchRulesKeysAndBounds() {
        val createMap = HistoryTrackDoc.toCreateMap("uid_1", httpThumbTrack, 1700000000000L, playCount = 0)
        assertEquals("https://example.com/cover.jpg", createMap["thumbnail"])
        assertEquals(1L, createMap["playCount"])
        assertTrue(
            createMap.keys.containsAll(
                listOf(
                    "userId", "videoId", "title", "artist", "thumbnail",
                    "playedAtMs", "playCount", "createdAt", "updatedAt"
                )
            )
        )

        val updateMap = HistoryTrackDoc.toUpdateMap(contentThumbTrack, 1700000009000L, playCount = 4)
        assertEquals("", updateMap["thumbnail"])
        assertEquals(4L, updateMap["playCount"])
        assertFalse(updateMap.containsKey("userId"))
        assertFalse(updateMap.containsKey("videoId"))
        assertFalse(updateMap.containsKey("createdAt"))
        assertTrue(updateMap.containsKey("updatedAt"))
    }

    @Test
    fun playlistAndTrackDocs_createAndUpdateMatchRulesKeys() {
        val plCreate = UserPlaylistDoc.toCreateMap("uid_1", "pl_1", "My Mix", 100L, 200L)
        assertEquals(
            setOf("userId", "playlistId", "name", "createdAtMs", "updatedAtMs", "createdAt", "updatedAt"),
            plCreate.keys
        )

        val plUpdate = UserPlaylistDoc.toUpdateMap(name = "Renamed Mix", updatedAtMs = 300L)
        assertEquals(setOf("name", "updatedAtMs", "updatedAt"), plUpdate.keys)

        val trCreate = PlaylistTrackDoc.toCreateMap("uid_1", "pl_1", httpThumbTrack, position = 0, addedAtMs = 200L)
        assertEquals("https://example.com/cover.jpg", trCreate["thumbnail"])
        assertEquals(0L, trCreate["position"])
        assertTrue(
            trCreate.keys.containsAll(
                listOf(
                    "userId", "playlistId", "videoId", "title", "artist", "thumbnail",
                    "position", "addedAtMs", "createdAt", "updatedAt"
                )
            )
        )

        val trUpdate = PlaylistTrackDoc.toUpdateMap(contentThumbTrack, position = 2, addedAtMs = 400L)
        assertEquals("", trUpdate["thumbnail"])
        assertEquals(2L, trUpdate["position"])
        assertFalse(trUpdate.containsKey("createdAt"))
        assertTrue(trUpdate.containsKey("updatedAt"))
    }
}
