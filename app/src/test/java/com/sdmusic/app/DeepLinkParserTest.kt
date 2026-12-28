package com.sdmusic.app

import com.sdmusic.app.data.deeplink.DeepLinkParser
import com.sdmusic.app.data.deeplink.SdMusicDeepLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinkParserTest {

    @Test
    fun buildAndParseTrackLink_usesExclusiveSdMusicScheme() {
        val link = DeepLinkParser.buildTrackLink(
            videoId = "dQw4w9WgXcQ",
            title = "Never Gonna Give You Up",
            artist = "Rick Astley"
        )
        assertTrue(link.startsWith("sdmusic://track/dQw4w9WgXcQ"))
        val parsed = DeepLinkParser.parse(link)
        assertEquals(
            SdMusicDeepLink.Track(
                videoId = "dQw4w9WgXcQ",
                titleHint = "Never Gonna Give You Up",
                artistHint = "Rick Astley"
            ),
            parsed
        )
    }

    @Test
    fun parseListenTogetherAlbumArtistAndPlaylistLinks() {
        assertEquals(
            SdMusicDeepLink.ListenTogether("AB3K9M2P"),
            DeepLinkParser.parse(DeepLinkParser.buildListenTogetherLink("ab3k9m2p"))
        )
        assertEquals(
            SdMusicDeepLink.Album("MPREb_12345", "Midnight"),
            DeepLinkParser.parse(DeepLinkParser.buildAlbumLink("MPREb_12345", "Midnight"))
        )
        assertEquals(
            SdMusicDeepLink.Artist("UC12345_abc", "Arijit Singh"),
            DeepLinkParser.parse(DeepLinkParser.buildArtistLink("UC12345_abc", "Arijit Singh"))
        )
        assertEquals(
            SdMusicDeepLink.Playlist("pl_987", "Chill Vibes"),
            DeepLinkParser.parse(DeepLinkParser.buildPlaylistLink("pl_987", "Chill Vibes"))
        )
    }

    @Test
    fun parse_rejectsExternalSchemesAndInvalidPayloads() {
        assertNull(DeepLinkParser.parse("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(DeepLinkParser.parse("https://youtu.be/dQw4w9WgXcQ"))
        assertNull(DeepLinkParser.parse("javascript:alert(1)"))
        assertNull(DeepLinkParser.parse("sdmusic://listen/SHORT"))
        assertNull(DeepLinkParser.parse("sdmusic://track/bad id with spaces"))
        assertNull(DeepLinkParser.parse("sdmusic://unknown/abc123"))
        assertNull(DeepLinkParser.parse(""))
        assertNull(DeepLinkParser.parse(null))
    }
}
