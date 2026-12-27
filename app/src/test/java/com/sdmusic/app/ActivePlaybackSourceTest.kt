package com.sdmusic.app

import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.model.ActiveSourceKeys
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.RepeatMode
import com.sdmusic.app.player.PersistedPlaybackSession
import com.sdmusic.app.player.PlaybackSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActivePlaybackSourceTest {

    @Test
    fun activeSourceKeys_normalizesPrefixesAndPreventsCollisions() {
        assertEquals("pl:PL12345", ActiveSourceKeys.playlist("VLPL12345"))
        assertEquals("pl:PL12345", ActiveSourceKeys.playlist("  PL12345  "))
        assertEquals("yt:PL12345", ActiveSourceKeys.youtubePlaylist("VLPL12345"))
        assertEquals("upl:my-list-1", ActiveSourceKeys.userPlaylist(" my-list-1 "))
        assertEquals("alb:MPREb_abc", ActiveSourceKeys.album("MPREb_abc"))
        assertEquals("art:UC_xyz", ActiveSourceKeys.artist("UC_xyz"))
        assertEquals("mix:feel-good", ActiveSourceKeys.mix(" Feel-Good "))
    }

    @Test
    fun activeSourceKeys_forSearchItem_mapsCollectionsAndIgnoresSongs() {
        val playlist = MusicSearchItem(
            type = MusicItemType.PLAYLIST,
            browseId = "VLPL9876",
            title = "Road Trip",
            subtitle = "Playlist"
        )
        val playlistWithId = MusicSearchItem(
            type = MusicItemType.PLAYLIST,
            playlistId = "PL5555",
            title = "Chill Beats",
            subtitle = "Playlist"
        )
        val album = MusicSearchItem(
            type = MusicItemType.ALBUM,
            browseId = "MPREb_111",
            title = "Midnight",
            subtitle = "Album"
        )
        val artist = MusicSearchItem(
            type = MusicItemType.ARTIST,
            browseId = "UC_222",
            title = "Artist One",
            subtitle = "Artist"
        )
        val song = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "dQw4w9WgXcQ",
            title = "Track One",
            subtitle = "Artist One"
        )

        assertEquals("pl:PL9876", ActiveSourceKeys.forSearchItem(playlist))
        assertEquals("pl:PL5555", ActiveSourceKeys.forSearchItem(playlistWithId))
        assertEquals("alb:MPREb_111", ActiveSourceKeys.forSearchItem(album))
        assertEquals("art:UC_222", ActiveSourceKeys.forSearchItem(artist))
        assertNull(ActiveSourceKeys.forSearchItem(song))
    }

    @Test
    fun playbackSessionStore_persistsAndRestoresActiveParentSource() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = PlaybackSessionStore(context)
        store.clear(commitImmediately = true)

        val track = QueueTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Song Alpha",
            artist = "Artist Alpha",
            thumbnail = "https://example.com/art.jpg",
            duration = "3:33"
        )
        val session = PersistedPlaybackSession(
            queue = listOf(track),
            currentTrackIndex = 0,
            activeTrack = track,
            positionMs = 42_000L,
            durationMs = 213_000L,
            shuffleEnabled = false,
            repeatMode = RepeatMode.ALL,
            activeParentId = ActiveSourceKeys.playlist("VLPL_FOCUS_1"),
            activeParentTitle = "Deep Focus"
        )

        store.save(session, commitImmediately = true)

        // Fresh store instance simulates process restart reading from disk.
        val restored = PlaybackSessionStore(context).load()
        assertNotNull(restored)
        assertEquals("pl:PL_FOCUS_1", restored?.activeParentId)
        assertEquals("Deep Focus", restored?.activeParentTitle)
        assertEquals("dQw4w9WgXcQ", restored?.activeTrack?.videoId)
    }
}
