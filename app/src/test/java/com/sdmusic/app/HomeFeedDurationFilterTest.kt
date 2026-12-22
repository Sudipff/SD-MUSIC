package com.sdmusic.app

import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.network.MusicApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeFeedDurationFilterTest {

    @Test
    fun isAllowedOnHomeFeed_enforcesSevenMinuteCapUsingSecondsAndDurationText() {
        assertEquals(420, MusicApiClient.MAX_HOME_AUDIO_DURATION_SECONDS)

        val shortSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "short000001",
            title = "Normal Song",
            subtitle = "Artist",
            duration = "4:15",
            durationSeconds = 255
        )
        val exactCapSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "cap00000001",
            title = "Classic Long Ballad",
            subtitle = "Artist",
            duration = "7:00",
            durationSeconds = 420
        )
        val justOverCapSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "over0000001",
            title = "Extended Track",
            subtitle = "Artist",
            duration = "7:01",
            durationSeconds = 421
        )
        val twentyMinTextOnly = MusicSearchItem(
            type = MusicItemType.VIDEO,
            videoId = "longtxt0001",
            title = "Deep Night Audio",
            subtitle = "Channel",
            duration = "20:15",
            durationSeconds = null
        )
        val hourTextOnly = MusicSearchItem(
            type = MusicItemType.VIDEO,
            videoId = "hourtxt0001",
            title = "Ambient Soundscape",
            subtitle = "Channel",
            duration = "1:05:00",
            durationSeconds = null
        )

        assertTrue(MusicApiClient.isAllowedOnHomeFeed(shortSong))
        assertTrue(MusicApiClient.isAllowedOnHomeFeed(exactCapSong))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(justOverCapSong))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(twentyMinTextOnly))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(hourTextOnly))
    }

    @Test
    fun isAllowedOnHomeFeed_blocksLongTitlesAndCompilationsWhileKeepingPlaylists() {
        val nonstop = MusicSearchItem(
            type = MusicItemType.VIDEO,
            videoId = "nonstop0001",
            title = "Bengali Hit Songs Nonstop",
            subtitle = "Channel"
        )
        val fifteenMinTitle = MusicSearchItem(
            type = MusicItemType.VIDEO,
            videoId = "fifteen0001",
            title = "15 Min Romantic Rain Audio",
            subtitle = "Channel"
        )
        val oneHourTitle = MusicSearchItem(
            type = MusicItemType.VIDEO,
            videoId = "onehour0001",
            title = "1 Hour Relaxing Flute",
            subtitle = "Channel"
        )
        val playlistItem = MusicSearchItem(
            type = MusicItemType.PLAYLIST,
            playlistId = "PL1234567890",
            title = "Top Bengali Hits Jukebox",
            subtitle = "50 songs"
        )

        assertFalse(MusicApiClient.isAllowedOnHomeFeed(nonstop))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(fifteenMinTitle))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(oneHourTitle))
        assertTrue(MusicApiClient.isAllowedOnHomeFeed(playlistItem))
    }

    @Test
    fun isAllowedOnHomeFeed_blocksKidsContentWithoutFalsePositives() {
        val nurseryRhyme = MusicSearchItem(
            type = MusicItemType.VIDEO,
            videoId = "rhyme000001",
            title = "Wheels on the Bus | Nursery Rhymes",
            subtitle = "CoComelon",
            durationSeconds = 190
        )
        val chuchuChannel = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "chuchu00001",
            title = "Morning Dance",
            subtitle = "ChuChu TV Nursery Rhymes & Kids Songs",
            durationSeconds = 180
        )
        val bengaliKids = MusicSearchItem(
            type = MusicItemType.VIDEO,
            videoId = "bnkids00001",
            title = "আয় আয় চাঁদ মামা ছোটদের ছড়া",
            subtitle = "Bangla Rhymes",
            durationSeconds = 160
        )
        val hindiKids = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "hikids00001",
            title = "Lakdi Ki Kathi",
            subtitle = "Bal Geet",
            durationSeconds = 200
        )
        val kidsPlaylist = MusicSearchItem(
            type = MusicItemType.PLAYLIST,
            playlistId = "PLKIDS0001",
            title = "Best Kids Songs Collection",
            subtitle = "30 songs"
        )
        val normalBabySong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "babydoll001",
            title = "Baby Doll",
            subtitle = "Kanika Kapoor",
            durationSeconds = 213
        )
        val strayKidsSong = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "strayk00001",
            title = "God's Menu",
            subtitle = "Stray Kids",
            durationSeconds = 168
        )

        assertFalse(MusicApiClient.isAllowedOnHomeFeed(nurseryRhyme))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(chuchuChannel))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(bengaliKids))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(hindiKids))
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(kidsPlaylist))
        assertTrue(MusicApiClient.isAllowedOnHomeFeed(normalBabySong))
        assertTrue(MusicApiClient.isAllowedOnHomeFeed(strayKidsSong))
    }
}
