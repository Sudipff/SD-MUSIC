package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Binder
import android.os.Looper
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.screens.AlbumDetailScreen
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.LibraryFilter
import com.sdmusic.app.ui.screens.LibraryFocusTarget
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import com.sdmusic.app.ui.viewmodel.MusicViewModel
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.io.IOException
import java.net.UnknownHostException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class FailedTracksFilteringTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun musicApiClient_filtersGreyedOutAndUnplayableTracksOnParse() = runBlocking {
        val playableItem = ytmListItemJson(
            videoId = "validTrack01",
            title = "Playable Song",
            artist = "Valid Artist"
        )
        val greyedOutItem = ytmListItemJson(
            videoId = "greyTrack001",
            title = "Greyed Out Song",
            artist = "Blocked Artist",
            displayPolicy = "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT"
        )
        val missingVideoIdSong = JSONObject().put(
            "musicResponsiveListItemRenderer",
            JSONObject().put(
                "flexColumns",
                JSONArray()
                    .put(
                        JSONObject().put(
                            "musicResponsiveListItemFlexColumnRenderer",
                            JSONObject().put(
                                "text",
                                JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "No ID Song")))
                            )
                        )
                    )
                    .put(
                        JSONObject().put(
                            "musicResponsiveListItemFlexColumnRenderer",
                            JSONObject().put(
                                "text",
                                JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Song • Artist")))
                            )
                        )
                    )
            )
        )

        val relatedPlayable = JSONObject().put(
            "playlistPanelVideoRenderer",
            JSONObject()
                .put("videoId", "relValid0001")
                .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Related Working"))))
                .put("longBylineText", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Artist"))))
        )
        val relatedUnplayable = JSONObject().put(
            "playlistPanelVideoRenderer",
            JSONObject()
                .put("videoId", "relBad000001")
                .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Related Unplayable"))))
                .put("longBylineText", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Artist"))))
                .put("unplayableText", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Song is unavailable"))))
        )

        val nextJson = JSONObject().put(
            "contents",
            JSONObject().put(
                "singleColumnMusicWatchNextResultsRenderer",
                JSONObject().put(
                    "tabbedRenderer",
                    JSONObject().put(
                        "watchNextTabbedResultsRenderer",
                        JSONObject().put(
                            "tabs",
                            JSONArray().put(
                                JSONObject().put(
                                    "tabRenderer",
                                    JSONObject().put(
                                        "content",
                                        JSONObject().put(
                                            "musicQueueRenderer",
                                            JSONObject().put(
                                                "content",
                                                JSONObject().put(
                                                    "playlistPanelRenderer",
                                                    JSONObject().put(
                                                        "contents",
                                                        JSONArray().put(relatedPlayable).put(relatedUnplayable)
                                                    )
                                                )
                                            )
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
        ).toString()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val json = when {
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    ytmInitialSearchResponseJson(listOf(playableItem, greyedOutItem, missingVideoIdSong))
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> nextJson
                else -> "{}"
            }
            textResponse(req, 200, json)
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val searchRes = api.searchYouTubeMusic("test", filter = "songs", bypassCache = true)
        assertEquals(listOf("validTrack01"), searchRes.results.mapNotNull { it.videoId })

        val songDetails = api.getSongDetails("validTrack01")
        assertEquals(listOf("relValid0001"), songDetails.related.mapNotNull { it.videoId })
    }

    @Test
    fun viewModel_unplayableContentHidesFailedTrackAdvancesQueueAndDismissesWhenEmpty() = runBlocking {
        val context = setupAndroidTestContext(isOnline = true)

        val searchTracks = listOf(
            ytmListItemJson("badTrack001", "Unavailable Content Song", "Test Artist"),
            ytmListItemJson("goodTrack01", "Working Clean Song", "Test Artist")
        )

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyStr = requestBodyString(req)
            val bodyJson = runCatching { JSONObject(bodyStr) }.getOrNull()
            val playerVideoId = bodyJson?.optString("videoId", "").orEmpty()

            when {
                url.contains("stream.example.com/") -> {
                    textResponse(req, 200, "")
                }
                url.contains("youtubei/v1/player") && (playerVideoId == "badTrack001" || playerVideoId == "badSolo0001") -> {
                    textResponse(req, 200, """{"playabilityStatus":{"status":"UNPLAYABLE","reason":"Video unavailable"}}""")
                }
                url.contains("youtubei/v1/player") && playerVideoId == "goodTrack01" -> {
                    textResponse(
                        req,
                        200,
                        """
                        {
                          "playabilityStatus": {"status": "OK"},
                          "videoDetails": {"title": "Working Clean Song", "author": "Test Artist", "lengthSeconds": "180"},
                          "streamingData": {
                            "adaptiveFormats": [
                              {"itag": 140, "url": "https://stream.example.com/good.m4a", "mimeType": "audio/mp4", "bitrate": 128000}
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                }
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    textResponse(req, 200, ytmInitialSearchResponseJson(searchTracks))
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> {
                    textResponse(req, 200, """{"contents":{}}""")
                }
                else -> textResponse(req, 200, "{}")
            }
        }

        val viewModel = buildViewModel(context, interceptor)

        waitUntil("initial discovery populated") {
            !viewModel.uiState.value.recLoadingInitial && viewModel.uiState.value.spotlightTracks.isNotEmpty()
        }
        assertTrue(viewModel.uiState.value.spotlightTracks.any { it.videoId == "badTrack001" })

        val queue = listOf(
            QueueTrack("badTrack001", "Broken Server Song", "Test Artist"),
            QueueTrack("goodTrack01", "Working Clean Song", "Test Artist")
        )
        viewModel.playTracksQueue(queue, startIndex = 0)

        waitUntil("failed track hidden and queue advanced") {
            "badTrack001" in viewModel.uiState.value.failedVideoIds &&
                viewModel.playerState.value.activeTrack?.videoId == "goodTrack01"
        }

        assertTrue("badTrack001" in viewModel.uiState.value.failedVideoIds)
        assertFalse(viewModel.uiState.value.spotlightTracks.any { it.videoId == "badTrack001" })
        assertFalse(viewModel.playerState.value.queue.any { it.videoId == "badTrack001" })
        assertEquals("goodTrack01", viewModel.playerState.value.activeTrack?.videoId)

        // Playing a lone unplayable track should dismiss the player cleanly when no working tracks remain
        val loneBad = listOf(QueueTrack("badSolo0001", "Solo Broken Track", "Test Artist"))
        viewModel.playTracksQueue(loneBad, startIndex = 0)
        waitUntil("lone failed track dismisses player") {
            "badSolo0001" in viewModel.uiState.value.failedVideoIds &&
                viewModel.playerState.value.activeTrack == null
        }
        assertNull(viewModel.playerState.value.activeTrack)
    }

    @Test
    fun viewModel_rateLimit429AndNetworkFailure_doNotHideTracks() = runBlocking {
        val context = setupAndroidTestContext(isOnline = true)

        val searchTracks = listOf(
            ytmListItemJson("rateLim4291", "Rate Limited Song", "Test Artist"),
            ytmListItemJson("netDrop0001", "Network Drop Song", "Test Artist")
        )

        val requestLog = java.util.Collections.synchronizedList(mutableListOf<String>())
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyStr = requestBodyString(req)
            val bodyJson = runCatching { JSONObject(bodyStr) }.getOrNull()
            val playerVideoId = bodyJson?.optString("videoId", "").orEmpty()
            requestLog.add("${req.method}:${url.substringAfter("//").take(45)}:$playerVideoId")

            when {
                url.contains("youtubei/v1/player") && playerVideoId == "rateLim4291" -> {
                    textResponse(req, 429, """{"error":{"code":429,"message":"Too Many Requests"}}""")
                }
                url.contains("youtubei/v1/player") && playerVideoId == "netDrop0001" -> {
                    throw UnknownHostException("Simulated DNS outage")
                }
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    textResponse(req, 200, ytmInitialSearchResponseJson(searchTracks))
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> {
                    textResponse(req, 200, """{"contents":{}}""")
                }
                else -> textResponse(req, 200, "{}")
            }
        }

        val viewModel = buildViewModel(context, interceptor)

        waitUntil("initial discovery ready") {
            !viewModel.uiState.value.recLoadingInitial && viewModel.uiState.value.spotlightTracks.isNotEmpty()
        }

        // 1. HTTP 429 rate-limit must surface error without hiding the track
        viewModel.playTracksQueue(
            listOf(QueueTrack("rateLim4291", "Rate Limited Song", "Test Artist")),
            startIndex = 0
        )
        waitUntil("429 stream error surfaced") {
            !viewModel.playerState.value.streamLoading && viewModel.playerState.value.playbackError != null
        }
        assertFalse("rateLim4291" in viewModel.uiState.value.failedVideoIds)
        assertTrue(viewModel.uiState.value.spotlightTracks.any { it.videoId == "rateLim4291" })

        // 2. Network drop must not hide the track
        viewModel.playTracksQueue(
            listOf(QueueTrack("netDrop0001", "Network Drop Song", "Test Artist")),
            startIndex = 0
        )
        waitUntil(
            label = "network stream error surfaced",
            timeoutMs = 10_000L,
            debugInfo = {
                "active=${viewModel.playerState.value.activeTrack?.videoId}, loading=${viewModel.playerState.value.streamLoading}, err=${viewModel.playerState.value.playbackError}, reqs=${requestLog.takeLast(12)}"
            }
        ) {
            !viewModel.playerState.value.streamLoading && viewModel.playerState.value.playbackError != null
        }
        assertFalse("netDrop0001" in viewModel.uiState.value.failedVideoIds)
        assertTrue(viewModel.uiState.value.spotlightTracks.any { it.videoId == "netDrop0001" })
    }

    @Test
    fun homeDiscoverScreen_hidesFailedTracksButKeepsDownloadedOfflineTracks() {
        val failedOnly = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "failOnline01",
            title = "Failed Online Track",
            subtitle = "Artist A"
        )
        val failedButOffline = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "failOffline1",
            title = "Downloaded Offline Track",
            subtitle = "Artist B"
        )

        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = MusicBrowserUiState(
                        recLoadingInitial = false,
                        spotlightTracks = listOf(failedOnly, failedButOffline),
                        failedVideoIds = setOf("failOnline01", "failOffline1")
                    ),
                    libraryState = UserLibraryState(
                        offlineIds = setOf("failOffline1")
                    ),
                    authUser = null,
                    activeVideoId = null,
                    isPlaying = false,
                    activeTrackMetadata = null,
                    activeTrackMetadataLoading = false,
                    prefs = MusicUserPreferences(),
                    onSelectMood = {},
                    onRefreshPrepend = {},
                    onRetryDiscovery = {},
                    onLoadMore = {},
                    onLoadMoreSpotlight = {},
                    onItemClick = { _, _ -> },
                    onPlayAllMixes = {},
                    onAddToQueue = {},
                    onOpenTrackMenu = {},
                    onOpenArtist = { _, _ -> },
                    onOpenAlbum = { _, _ -> },
                    onOpenAccount = {},
                    onOpenListenTogether = {},
                    onOpenSettings = {},
                    onRetrySpotlightMetadata = {}
                )
            }
        }

        composeRule.onNodeWithTag("home_discover_lazy_column")
            .performScrollToNode(hasText("Downloaded Offline Track"))
        composeRule.onAllNodesWithText("Downloaded Offline Track").assertCountEquals(1)
        composeRule.onAllNodesWithText("Failed Online Track").assertCountEquals(0)
    }

    @Test
    fun albumDetailScreen_hidesFailedTracksAndAlignsClickedQueueIndex() {
        val albumDetails = MusicAlbumDetails(
            browseId = "MPREb_TEST01",
            title = "Test Album",
            artists = listOf(MusicArtistRef("Artist One")),
            year = "2026",
            trackCount = "3 tracks",
            duration = "10 min",
            thumbnail = "",
            description = null,
            tracks = listOf(
                MusicAlbumTrack(videoId = "badAlb000001", title = "Broken First Track", trackNumber = 1),
                MusicAlbumTrack(videoId = "goodAlb00002", title = "Working Second Track", trackNumber = 2),
                MusicAlbumTrack(videoId = "goodAlb00003", title = "Working Third Track", trackNumber = 3)
            )
        )
        var playedQueue: List<QueueTrack> = emptyList()
        var playedIndex = -1

        composeRule.setContent {
            SdMusicTheme {
                AlbumDetailScreen(
                    titleHint = "Test Album",
                    albumDetails = albumDetails,
                    isLoading = false,
                    error = null,
                    activeVideoId = null,
                    isPlaying = false,
                    excludedVideoIds = setOf("badAlb000001"),
                    onBack = {},
                    onRetry = {},
                    onPlayTracks = { q, idx ->
                        playedQueue = q
                        playedIndex = idx
                    },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Broken First Track").assertCountEquals(0)
        composeRule.onNodeWithText("2026 • 2 tracks • 10 min").assertIsDisplayed()
        composeRule.onNodeWithText("Working Third Track").performClick()
        composeRule.waitForIdle()

        assertEquals(2, playedQueue.size)
        assertEquals(listOf("goodAlb00002", "goodAlb00003"), playedQueue.map { it.videoId })
        assertEquals(1, playedIndex)
    }

    @Test
    fun libraryScreen_hidesFailedOnlineTracksInLiked() {
        val badTrack = QueueTrack("libFail00001", "Broken Liked Song", "Artist One")
        val goodTrack = QueueTrack("libGood00002", "Working Liked Song", "Artist Two")

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(
                        likedTracks = listOf(badTrack, goodTrack),
                        likedIds = setOf(badTrack.videoId, goodTrack.videoId)
                    ),
                    downloadProgress = emptyMap(),
                    authState = AuthUiState(),
                    libraryFocusTarget = LibraryFocusTarget(filter = LibraryFilter.LIKED),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    failedVideoIds = setOf(badTrack.videoId),
                    onPlayTracks = { _, _ -> },
                    onOpenTrackMenu = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onRemoveFromPlaylist = { _, _ -> },
                    onDeleteDownload = {},
                    onUndoDislike = {},
                    onClearHistory = {},
                    onSyncNow = {},
                    onOpenSettings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Liked Songs (1)").assertIsDisplayed()
        composeRule.onAllNodesWithText("Broken Liked Song").assertCountEquals(0)
        composeRule.onNodeWithText("Working Liked Song").assertIsDisplayed()
    }

    @Test
    fun libraryScreen_keepsOfflineDownloads() {
        val offlineFailedTrack = QueueTrack("libOffline01", "Saved Offline Track", "Artist Three")

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(
                        offlineTracks = listOf(
                            OfflineTrack(
                                track = offlineFailedTrack,
                                localPath = "/tmp/offline.m4a",
                                sizeBytes = 2_097_152L,
                                downloadedAtMs = 1_000L
                            )
                        ),
                        offlineIds = setOf(offlineFailedTrack.videoId)
                    ),
                    downloadProgress = emptyMap(),
                    authState = AuthUiState(),
                    libraryFocusTarget = LibraryFocusTarget(filter = LibraryFilter.DOWNLOADS),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    failedVideoIds = setOf(offlineFailedTrack.videoId),
                    onPlayTracks = { _, _ -> },
                    onOpenTrackMenu = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onRemoveFromPlaylist = { _, _ -> },
                    onDeleteDownload = {},
                    onUndoDislike = {},
                    onClearHistory = {},
                    onSyncNow = {},
                    onOpenSettings = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Offline Downloads (1)").assertIsDisplayed()
        composeRule.onNodeWithText("Saved Offline Track").assertIsDisplayed()
    }

    @Test
    fun musicApiClient_verifyTrackPlayableUrl_distinguishesValidInvalidAndNetworkErrors() = runBlocking {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyJson = runCatching { JSONObject(requestBodyString(req)) }.getOrNull()
            val playerVideoId = bodyJson?.optString("videoId", "").orEmpty()

            when {
                url.contains("googlevideo.com/good-audio") -> textResponse(req, 200, "audio-data")
                url.contains("googlevideo.com/blocked-audio") -> textResponse(req, 403, "Forbidden")
                url.contains("googlevideo.com/missing-audio") -> textResponse(req, 404, "Not Found")
                url.contains("youtubei/v1/player") && playerVideoId == "goodUrlTrack" -> textResponse(
                    req,
                    200,
                    """
                    {
                      "playabilityStatus": {"status": "OK"},
                      "videoDetails": {"title": "Good Track", "author": "Artist", "lengthSeconds": "180"},
                      "streamingData": {
                        "adaptiveFormats": [
                          {"itag": 140, "url": "https://rr1.googlevideo.com/good-audio", "mimeType": "audio/mp4", "bitrate": 128000}
                        ]
                      }
                    }
                    """.trimIndent()
                )
                url.contains("youtubei/v1/player") && playerVideoId == "badUrlTrack1" -> textResponse(
                    req,
                    200,
                    """{"playabilityStatus": {"status": "UNPLAYABLE", "reason": "Video unavailable"}}"""
                )
                url.contains("youtubei/v1/player") && playerVideoId == "missingUrl01" -> textResponse(
                    req,
                    200,
                    """
                    {
                      "playabilityStatus": {"status": "OK"},
                      "videoDetails": {"title": "Missing Track", "author": "Artist", "lengthSeconds": "180"},
                      "streamingData": {
                        "adaptiveFormats": [
                          {"itag": 140, "url": "https://rr1.googlevideo.com/missing-audio", "mimeType": "audio/mp4", "bitrate": 128000}
                        ]
                      }
                    }
                    """.trimIndent()
                )
                url.contains("youtubei/v1/player") && playerVideoId == "blockedUrl01" -> textResponse(
                    req,
                    200,
                    """
                    {
                      "playabilityStatus": {"status": "OK"},
                      "videoDetails": {"title": "Blocked Track", "author": "Artist", "lengthSeconds": "180"},
                      "streamingData": {
                        "adaptiveFormats": [
                          {"itag": 140, "url": "https://rr1.googlevideo.com/blocked-audio", "mimeType": "audio/mp4", "bitrate": 128000}
                        ]
                      }
                    }
                    """.trimIndent()
                )
                url.contains("youtubei/v1/player") && playerVideoId == "loginReq0001" -> textResponse(
                    req,
                    200,
                    """{"playabilityStatus": {"status": "LOGIN_REQUIRED", "reason": "Sign in to confirm you're not a bot"}}"""
                )
                url.contains("youtubei/v1/player") && playerVideoId == "netErrTrack1" -> {
                    throw UnknownHostException("Transient DNS outage")
                }
                else -> textResponse(req, 200, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        assertEquals(TrackUrlVerificationResult.VALID, api.verifyTrackPlayableUrl("goodUrlTrack"))
        assertEquals(TrackUrlVerificationResult.INVALID, api.verifyTrackPlayableUrl("badUrlTrack1"))
        assertEquals(TrackUrlVerificationResult.INVALID, api.verifyTrackPlayableUrl("missingUrl01"))
        // 403 & LOGIN_REQUIRED are recoverable access restrictions, never permanent INVALID
        assertEquals(TrackUrlVerificationResult.NETWORK_ERROR, api.verifyTrackPlayableUrl("blockedUrl01"))
        assertEquals(TrackUrlVerificationResult.NETWORK_ERROR, api.verifyTrackPlayableUrl("loginReq0001"))
        assertEquals(TrackUrlVerificationResult.NETWORK_ERROR, api.verifyTrackPlayableUrl("netErrTrack1"))

        val workerProxyApi = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url.contains("/api/stream") -> textResponse(
                        req,
                        200,
                        """
                        {
                          "title": "Worker Proxied Song",
                          "artist": "Worker Artist",
                          "duration": 180,
                          "streams": [
                            {"url": "/api/proxy?url=https%3A%2F%2Fcdn-mirror.audiocdn.example%2Fgood.m4a", "mimeType": "audio/mp4", "bitrate": 128000}
                          ]
                        }
                        """.trimIndent()
                    )
                    url.contains("/api/proxy") -> textResponse(req, 200, "audio-bytes")
                    else -> textResponse(req, 200, "{}")
                }
            }.build(),
            apiBaseUrl = "https://worker.sdmusic.example"
        )
        assertEquals(TrackUrlVerificationResult.VALID, workerProxyApi.verifyTrackPlayableUrl("workProxy001"))
    }

    @Test
    fun executeSearch_doesNotFloodPlayerProbesOrSilentlyHideTracksInBackground() = runBlocking {
        val context = setupAndroidTestContext(isOnline = true)

        val searchTracks = listOf(
            ytmListItemJson("bgValid00001", "Background Valid Song", "Test Artist"),
            ytmListItemJson("bgForbidden1", "Background 403 Song", "Test Artist"),
            ytmListItemJson("bgLoginReq01", "Background Login Required Song", "Test Artist")
        )

        val playerCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()

            when {
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    textResponse(req, 200, ytmInitialSearchResponseJson(searchTracks))
                }
                url.contains("youtubei/v1/player") -> {
                    playerCalls.incrementAndGet()
                    textResponse(req, 200, """{"playabilityStatus": {"status": "LOGIN_REQUIRED"}}""")
                }
                else -> textResponse(req, 200, "{}")
            }
        }

        val viewModel = buildViewModel(context, interceptor)
        viewModel.executeSearch("bg check")

        waitUntil("search results loaded") {
            !viewModel.uiState.value.searchLoading && viewModel.uiState.value.searchResults.size == 3
        }
        delay(300L)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))

        assertTrue(viewModel.uiState.value.failedVideoIds.isEmpty())
        assertEquals(3, viewModel.uiState.value.searchResults.size)
    }

    @Test
    fun playerController_http416AndHttp403And503NeverAutoHideTrackWhileHttp404Does() {
        val context = setupAndroidTestContext(isOnline = true)
        val mockHttpClient = OkHttpClient.Builder().build()
        val api = MusicApiClient(httpClient = mockHttpClient, apiBaseUrl = "")
        val repository = MusicRepository(api)
        val libraryRepo = UserLibraryRepository(context, mockHttpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
        val controller = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)

        try {
            val dataSpec = DataSpec.Builder().setUri("https://rr1.googlevideo.com/audio.m4a").build()
            val http416Cause = HttpDataSource.InvalidResponseCodeException(
                416,
                "Range Not Satisfiable",
                null,
                emptyMap(),
                dataSpec,
                ByteArray(0)
            )
            val seek416Error = PlaybackException(
                "HTTP 416",
                http416Cause,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
            )
            assertFalse(controller.shouldHideTrackForPlaybackError(seek416Error, isOnline = true))

            val http403Cause = HttpDataSource.InvalidResponseCodeException(
                403,
                "Forbidden",
                null,
                emptyMap(),
                dataSpec,
                ByteArray(0)
            )
            val forbiddenError = PlaybackException(
                "HTTP 403",
                http403Cause,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
            )
            assertFalse(controller.shouldHideTrackForPlaybackError(forbiddenError, isOnline = true))

            val http404Cause = HttpDataSource.InvalidResponseCodeException(
                404,
                "Not Found",
                null,
                emptyMap(),
                dataSpec,
                ByteArray(0)
            )
            val notFoundError = PlaybackException(
                "HTTP 404",
                http404Cause,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
            )
            assertTrue(controller.shouldHideTrackForPlaybackError(notFoundError, isOnline = true))

            val http503Cause = HttpDataSource.InvalidResponseCodeException(
                503,
                "Service Unavailable",
                null,
                emptyMap(),
                dataSpec,
                ByteArray(0)
            )
            val transient503Error = PlaybackException(
                "HTTP 503",
                http503Cause,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
            )
            assertFalse(controller.shouldHideTrackForPlaybackError(transient503Error, isOnline = true))
        } finally {
            controller.release()
        }
    }

    @Test
    fun playerController_backgroundNeighborPrefetchErrorNeverAutoHidesQueuedTrack() = runBlocking {
        val context = setupAndroidTestContext(isOnline = true)
        val prefetchRequested = java.util.concurrent.atomic.AtomicBoolean(false)
        val reqLog = java.util.Collections.synchronizedList(mutableListOf<String>())
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyJson = runCatching { JSONObject(requestBodyString(req)) }.getOrNull()
            val playerVideoId = bodyJson?.optString("videoId", "").orEmpty()
            reqLog.add("${url.substringAfter("//").take(45)}:$playerVideoId")

            when {
                url.contains("googlevideo.com/good1") -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .body(byteArrayOf(0x01, 0x02, 0x03).toResponseBody("audio/mp4".toMediaType()))
                    .build()
                url.contains("youtubei/v1/player") && playerVideoId == "goodQueue001" -> {
                    textResponse(
                        req,
                        200,
                        """
                        {
                          "playabilityStatus": {"status": "OK"},
                          "videoDetails": {"title": "Good Queue Song", "author": "Artist", "lengthSeconds": "180"},
                          "streamingData": {
                            "adaptiveFormats": [
                              {"itag": 140, "url": "https://rr2---test.googlevideo.com/good1.m4a", "mimeType": "audio/mp4", "bitrate": 128000}
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                }
                url.contains("youtubei/v1/player") && playerVideoId == "nextPrefetch" -> {
                    prefetchRequested.set(true)
                    textResponse(req, 500, """{"error":{"code":500,"message":"Temporary upstream error"}}""")
                }
                else -> textResponse(req, 200, "{}")
            }
        }

        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val api = MusicApiClient(httpClient = httpClient, apiBaseUrl = "")
        val repository = MusicRepository(api = api, appContext = context, streamHttpClient = httpClient)
        val libraryRepo = UserLibraryRepository(context, httpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, httpClient, repository, libraryRepo)
        val controller = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
        val failedIds = java.util.Collections.synchronizedList(mutableListOf<String>())
        controller.onTrackFailed = { track, _, _ -> failedIds.add(track.videoId) }

        try {
            val queue = listOf(
                QueueTrack("goodQueue001", "Good Queue Song", "Artist", durationSeconds = 180),
                QueueTrack("nextPrefetch", "Next Queued Song", "Artist", durationSeconds = 200)
            )
            controller.loadAndPlayTrack(queue[0], nextQueue = queue)

            waitUntil(
                label = "active track stream resolved and neighbor prefetch attempted",
                timeoutMs = 6_000L,
                debugInfo = {
                    "streamData=${controller.state.value.streamData != null}, err=${controller.state.value.playbackError}, prefetch=${prefetchRequested.get()}, reqs=${reqLog.takeLast(12)}"
                }
            ) {
                controller.state.value.streamData != null && prefetchRequested.get()
            }
            delay(250L)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))

            assertTrue(prefetchRequested.get())
            assertFalse("nextPrefetch" in failedIds)
            assertTrue(controller.state.value.queue.any { it.videoId == "nextPrefetch" })
        } finally {
            controller.release()
        }
    }

    private fun setupAndroidTestContext(isOnline: Boolean): Context {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        if (isOnline) {
            val caps = ShadowNetworkCapabilities.newInstance()
            Shadows.shadowOf(caps).apply {
                addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            }
            shadowCm.setNetworkCapabilities(cm.activeNetwork, caps)
        } else {
            shadowCm.setDefaultNetworkActive(false)
        }
        return context
    }

    private fun buildViewModel(context: Context, interceptor: Interceptor): MusicViewModel {
        val mockHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val api = MusicApiClient(httpClient = mockHttpClient, apiBaseUrl = "")
        val repository = MusicRepository(api)
        val prefsRepo = MusicPreferencesRepository(context)
        runBlocking { prefsRepo.resetToDefaults() }
        val libraryRepo = UserLibraryRepository(context, mockHttpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
        val playerController = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
        val auth = FirebaseAuth.getInstance()
        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

        return MusicViewModel(
            authClient = FirebaseAuthClient(context),
            repository = repository,
            preferencesRepository = prefsRepo,
            playerController = playerController,
            networkMonitor = networkMonitor,
            appUpdateManager = AppUpdateManager(mockHttpClient, versionFileUrl = ""),
            userLibraryRepository = libraryRepo,
            offlineDownloadManager = offlineDownloadManager,
            firestoreLikedTracksRepository = FirestoreLikedTracksRepository(db, auth),
            firestoreUserDataRepository = FirestoreUserDataRepository(db, auth),
            listenTogetherRepository = ListenTogetherRepository(db, auth)
        )
    }

    private suspend fun waitUntil(
        label: String,
        timeoutMs: Long = 6_000L,
        debugInfo: () -> String = { "" },
        predicate: () -> Boolean
    ) {
        val start = System.currentTimeMillis()
        while (!predicate()) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(35))
            if (System.currentTimeMillis() - start > timeoutMs) {
                val extra = debugInfo().takeIf { it.isNotEmpty() }?.let { " [$it]" }.orEmpty()
                throw AssertionError("Timed out waiting for: $label$extra")
            }
            delay(30L)
        }
    }

    private fun requestBodyString(req: Request): String {
        val body = req.body ?: return ""
        val buf = Buffer()
        body.writeTo(buf)
        return buf.readUtf8()
    }

    private fun textResponse(req: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun ytmListItemJson(
        videoId: String,
        title: String,
        artist: String,
        displayPolicy: String? = null
    ): JSONObject {
        val titleCol = JSONObject().put(
            "musicResponsiveListItemFlexColumnRenderer",
            JSONObject().put(
                "text",
                JSONObject().put(
                    "runs",
                    JSONArray().put(
                        JSONObject()
                            .put("text", title)
                            .put("navigationEndpoint", JSONObject().put("watchEndpoint", JSONObject().put("videoId", videoId)))
                    )
                )
            )
        )
        val artistCol = JSONObject().put(
            "musicResponsiveListItemFlexColumnRenderer",
            JSONObject().put(
                "text",
                JSONObject().put(
                    "runs",
                    JSONArray()
                        .put(JSONObject().put("text", "Song"))
                        .put(JSONObject().put("text", " • "))
                        .put(JSONObject().put("text", artist))
                )
            )
        )
        val renderer = JSONObject()
            .put("playlistItemData", JSONObject().put("videoId", videoId))
            .put("flexColumns", JSONArray().put(titleCol).put(artistCol))
        if (displayPolicy != null) {
            renderer.put("itemRendererDisplayPolicy", displayPolicy)
        }
        return JSONObject().put("musicResponsiveListItemRenderer", renderer)
    }

    private fun ytmInitialSearchResponseJson(items: List<JSONObject>): String {
        val contents = JSONArray()
        items.forEach { contents.put(it) }
        val shelf = JSONObject()
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Songs"))))
            .put("contents", contents)
        return JSONObject().put(
            "contents",
            JSONObject().put(
                "tabbedSearchResultsRenderer",
                JSONObject().put(
                    "tabs",
                    JSONArray().put(
                        JSONObject().put(
                            "tabRenderer",
                            JSONObject().put(
                                "content",
                                JSONObject().put(
                                    "sectionListRenderer",
                                    JSONObject().put(
                                        "contents",
                                        JSONArray().put(JSONObject().put("musicShelfRenderer", shelf))
                                    )
                                )
                            )
                        )
                    )
                )
            )
        ).toString()
    }
}
