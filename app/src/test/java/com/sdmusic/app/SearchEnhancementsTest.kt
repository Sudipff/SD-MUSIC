package com.sdmusic.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import com.sdmusic.app.data.deeplink.ExternalMusicLink
import com.sdmusic.app.data.deeplink.ExternalMusicLinkParser
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.ui.screens.SearchScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class SearchEnhancementsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun parse_extractsYouTubeMusicAndShortLinksAndEmbeddedUrls() {
        val ytm = ExternalMusicLinkParser.parse("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=xyz")
        assertTrue(ytm is ExternalMusicLink.YouTubeTrack)
        assertEquals("dQw4w9WgXcQ", (ytm as ExternalMusicLink.YouTubeTrack).videoId)

        val short = ExternalMusicLinkParser.parse("Listen now: https://youtu.be/abc123DEF45?t=12")
        assertTrue(short is ExternalMusicLink.YouTubeTrack)
        assertEquals("abc123DEF45", (short as ExternalMusicLink.YouTubeTrack).videoId)

        val shorts = ExternalMusicLinkParser.parse("https://www.youtube.com/shorts/9bZkp7q19f0")
        assertTrue(shorts is ExternalMusicLink.YouTubeTrack)
        assertEquals("9bZkp7q19f0", (shorts as ExternalMusicLink.YouTubeTrack).videoId)
    }

    @Test
    fun parse_extractsSpotifyTrackAlbumPlaylistAndUri() {
        val track = ExternalMusicLinkParser.parse("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=123")
        assertTrue(track is ExternalMusicLink.SpotifyLink)
        track as ExternalMusicLink.SpotifyLink
        assertEquals("track", track.entityType)
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", track.entityId)
        assertEquals("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC", track.canonicalUrl)

        val uri = ExternalMusicLinkParser.parse("spotify:track:4uLU6hMCjMI75M1A2tKUQC")
        assertTrue(uri is ExternalMusicLink.SpotifyLink)
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", (uri as ExternalMusicLink.SpotifyLink).entityId)

        val shortLink = ExternalMusicLinkParser.parse("https://spotify.link/AbCdEfGh")
        assertTrue(shortLink is ExternalMusicLink.GenericMusicUrl)
    }

    @Test
    fun parse_acceptsAllowedGenericMusicPlatformsAndRejectsUnknownHosts() {
        val apple = ExternalMusicLinkParser.parse("https://music.apple.com/us/album/example/123?i=456")
        assertTrue(apple is ExternalMusicLink.GenericMusicUrl)

        assertNull(ExternalMusicLinkParser.parse("https://evil.example.com/song/123"))
        assertNull(ExternalMusicLinkParser.parse("Arijit Singh Tum Hi Ho"))
    }

    @Test
    fun parseOpenGraphMetadata_extractsTitleAndArtistFromSpotifyAppleAndSoundCloud() {
        val spotifyHtml = """
            <html><head>
            <meta property="og:title" content="Kesariya" />
            <meta property="og:description" content="Pritam · Song · 2022" />
            <meta property="og:image" content="https://i.scdn.co/image/abc" />
            </head></html>
        """.trimIndent()
        val spMeta = ExternalMusicLinkParser.parseOpenGraphMetadata(spotifyHtml, "open.spotify.com")
        assertEquals("Kesariya", spMeta?.title)
        assertEquals("Pritam", spMeta?.artist)
        assertEquals("Kesariya Pritam", spMeta?.searchQuery)

        val appleHtml = """
            <html><head>
            <meta property="og:title" content="Apna Bana Le - Single by Sachin-Jigar on Apple Music" />
            </head></html>
        """.trimIndent()
        val apMeta = ExternalMusicLinkParser.parseOpenGraphMetadata(appleHtml, "music.apple.com")
        assertEquals("Apna Bana Le", apMeta?.title)
        assertEquals("Sachin-Jigar", apMeta?.artist)

        val scHtml = """
            <html><head>
            <meta property="og:title" content="Stream Numb by Linkin Park | Listen online for free on SoundCloud" />
            </head></html>
        """.trimIndent()
        val scMeta = ExternalMusicLinkParser.parseOpenGraphMetadata(scHtml, "soundcloud.com")
        assertEquals("Numb", scMeta?.title)
        assertEquals("Linkin Park", scMeta?.artist)
    }

    @Test
    fun searchScreen_showsVoiceIconWhenEmptyAndSwapsToClearButtonWhenTyping() {
        var queryState by mutableStateOf("")

        composeRule.setContent {
            SdMusicTheme {
                SearchScreen(
                    uiState = MusicBrowserUiState(searchQuery = queryState),
                    prefs = MusicUserPreferences(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    onBack = {},
                    onQueryChange = { queryState = it },
                    onSubmitSearch = {},
                    onSelectFilter = {},
                    onLoadMore = {},
                    onItemClick = { _, _ -> },
                    onOpenTrackMenu = {}
                )
            }
        }

        // Empty query -> voice search mic icon visible, clear & submit buttons absent, no extra placeholder copy
        composeRule.onNodeWithTag("search_voice_button").assertIsDisplayed()
        composeRule.onNodeWithTag("search_clear_button").assertDoesNotExist()
        composeRule.onNodeWithTag("search_submit_button").assertDoesNotExist()
        composeRule.onNodeWithText("Find your favorite music").assertDoesNotExist()

        // Non-empty query -> clear button visible, voice and right-side search icons absent
        composeRule.runOnIdle { queryState = "Kesariya" }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("search_clear_button").assertIsDisplayed()
        composeRule.onNodeWithTag("search_submit_button").assertDoesNotExist()
        composeRule.onNodeWithTag("search_voice_button").assertDoesNotExist()

        // Tapping clear resets back to voice search mic icon
        composeRule.onNodeWithTag("search_clear_button").performClick()
        composeRule.waitForIdle()
        assertEquals("", queryState)
        composeRule.onNodeWithTag("search_voice_button").assertIsDisplayed()
        composeRule.onNodeWithTag("search_clear_button").assertDoesNotExist()
    }

    @Test
    fun searchScreen_autocompleteOnly_showsInlineSuggestionsHidesResultsAndSubmitsClick() {
        var submitted: String? = null
        val sampleResult = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "abc123DEF45",
            title = "Should Not Render Inline",
            subtitle = "Artist"
        )

        composeRule.setContent {
            SdMusicTheme {
                SearchScreen(
                    uiState = MusicBrowserUiState(
                        searchQuery = "Arij",
                        submittedQuery = "Arij",
                        showSuggestions = true,
                        suggestions = listOf("Arijit Singh", "Arijit Singh sad songs"),
                        searchResults = listOf(sampleResult)
                    ),
                    prefs = MusicUserPreferences(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    isAutocompleteOnly = true,
                    onBack = {},
                    onQueryChange = {},
                    onSubmitSearch = { submitted = it },
                    onSelectFilter = {},
                    onLoadMore = {},
                    onItemClick = { _, _ -> },
                    onOpenTrackMenu = {}
                )
            }
        }

        composeRule.onNodeWithTag("search_autocomplete_dropdown").assertIsDisplayed()
        composeRule.onNodeWithTag("search_filters_row").assertDoesNotExist()
        composeRule.onNodeWithText("Should Not Render Inline").assertDoesNotExist()
        composeRule.onNodeWithText("Find your favorite music").assertDoesNotExist()
        composeRule.onNodeWithTag("search_suggestion_item_0").performClick()
        composeRule.waitForIdle()
        assertEquals("Arijit Singh", submitted)
    }

    @Test
    fun searchScreen_resultsPage_hidesResultsWhileTypingSuggestionsAndSubmitsOnImeSearch() {
        var submitted: String? = null
        val sampleResult = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "res123DEF45",
            title = "Old Result Track",
            subtitle = "Artist"
        )

        composeRule.setContent {
            SdMusicTheme {
                SearchScreen(
                    uiState = MusicBrowserUiState(
                        searchQuery = "Kesari",
                        submittedQuery = "Arijit",
                        showSuggestions = true,
                        suggestions = listOf("Kesariya", "Kesariya Tera Ishq Hai Piya"),
                        searchResults = listOf(sampleResult)
                    ),
                    prefs = MusicUserPreferences(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    isAutocompleteOnly = false,
                    isResultsPage = true,
                    onBack = {},
                    onQueryChange = {},
                    onSubmitSearch = { submitted = it },
                    onSelectFilter = {},
                    onLoadMore = {},
                    onItemClick = { _, _ -> },
                    onOpenTrackMenu = {}
                )
            }
        }

        composeRule.onNodeWithTag("search_autocomplete_dropdown").assertIsDisplayed()
        composeRule.onNodeWithText("Old Result Track").assertDoesNotExist()
        composeRule.onNodeWithTag("search_filters_row").assertDoesNotExist()
        composeRule.onNodeWithTag("search_submit_button").assertDoesNotExist()
        assertNull(submitted)

        composeRule.onNodeWithTag("search_screen_input").performImeAction()
        composeRule.waitForIdle()
        assertEquals("Kesari", submitted)
    }
}
