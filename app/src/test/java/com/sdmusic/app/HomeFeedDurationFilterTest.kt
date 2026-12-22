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
}
