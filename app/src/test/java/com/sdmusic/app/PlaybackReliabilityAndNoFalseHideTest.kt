package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Binder
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.firestore.TrackAudioStatusDoc
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.player.MediaCacheProvider
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.viewmodel.MusicViewModel
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaybackReliabilityAndNoFalseHideTest {

    @Test
    fun pathBasedClientInManifestAndSegments_sendsMatchingClientUserAgentInApiClientAndMediaCache() = runBlocking {
        val hlsManifestUrl =
            "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/999999/id/abc/c/IOS/playlist/index.m3u8"
        val observedManifestUas = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val path = req.url.encodedPath.lowercase()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                path.endsWith("/youtubei/v1/player") -> {
                    if (clientName == "5") {
                        jsonResponse(
                            req,
                            """
                            {
                              "playabilityStatus": {"status": "OK"},
                              "videoDetails": {"title": "HLS Path Track", "author": "Artist", "lengthSeconds": "200"},
                              "streamingData": {
                                "hlsManifestUrl": "$hlsManifestUrl"
                              }
                            }
                            """.trimIndent()
                        )
                    } else {
                        jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                    }
                }
                url == hlsManifestUrl -> {
                    val ua = req.header("User-Agent").orEmpty()
                    observedManifestUas.add(ua)
                    if (ua.contains("com.google.ios.youtube")) {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("#EXTM3U\n#EXT-X-VERSION:3\n".toResponseBody("application/x-mpegURL".toMediaType()))
                            .build()
                    } else {
                        jsonResponse(req, "Forbidden", code = 403)
                    }
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )
        val streamRes = api.getAudioStreamsForVideo("hlsPath0001")
        assertEquals(hlsManifestUrl, streamRes.bestAudioUrl)
        assertTrue(
            "Expected MusicApiClient manifest probe to send iOS User-Agent for /c/IOS/ path",
            observedManifestUas.any { it.contains("com.google.ios.youtube") }
        )

        val vrHeaders = MediaCacheProvider.resolveGooglevideoHeaders(
            "https://rr2---sn.googlevideo.com/videoplayback/id/abc/c/ANDROID_VR/itag/140".toHttpUrl()
        )
        assertTrue(
            "Expected MediaCacheProvider to extract /c/ANDROID_VR/ from path and send VR UA: $vrHeaders",
            vrHeaders["User-Agent"].orEmpty().contains("youtube.vr.oculus")
        )
        val iosSegmentHeaders = MediaCacheProvider.resolveGooglevideoHeaders(
            "https://rr2---sn.googlevideo.com/videoplayback/id/abc/c/IOS/itag/140".toHttpUrl()
        )
        assertTrue(
            "Expected MediaCacheProvider to extract /c/IOS/ from path and send iOS UA: $iosSegmentHeaders",
            iosSegmentHeaders["User-Agent"].orEmpty().contains("com.google.ios.youtube")
        )
    }

    @Test
    fun verifiedManifestKeepsFirstRankOverUnverifiedTailFormats() = runBlocking {
        val blockedTop1 = "https://rr1---fail.googlevideo.com/videoplayback?id=b1&c=IOS"
        val blockedTop2 = "https://rr1---fail.googlevideo.com/videoplayback?id=b2&c=IOS"
        val unverifiedTail = "https://rr1---untested.googlevideo.com/videoplayback?id=tail&c=IOS"
        val verifiedHls = "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/999/id/good/c/IOS/index.m3u8"
        val probedUrls = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val path = req.url.encodedPath.lowercase()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                path.endsWith("/youtubei/v1/player") -> {
                    if (clientName == "5") {
                        jsonResponse(
                            req,
                            """
                            {
                              "playabilityStatus": {"status": "OK"},
                              "videoDetails": {"title": "Rank Test", "author": "Artist", "lengthSeconds": "210"},
                              "streamingData": {
                                "hlsManifestUrl": "$verifiedHls",
                                "adaptiveFormats": [
                                  {"itag": 141, "url": "$blockedTop1", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 256000},
                                  {"itag": 140, "url": "$blockedTop2", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 160000},
                                  {"itag": 139, "url": "$unverifiedTail", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000}
                                ]
                              }
                            }
                            """.trimIndent()
                        )
                    } else {
                        jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                    }
                }
                url == blockedTop1 || url == blockedTop2 -> {
                    probedUrls.add(url)
                    jsonResponse(req, "Forbidden", code = 403)
                }
                url == unverifiedTail -> {
                    probedUrls.add(url)
                    jsonResponse(req, "Forbidden", code = 403)
                }
                url == verifiedHls -> {
                    probedUrls.add(url)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("#EXTM3U\n".toResponseBody("application/x-mpegURL".toMediaType()))
                        .build()
                }
                else -> jsonResponse(req, "Not found", code = 404)
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )
        val res = api.getAudioStreamsForVideo("rankTest001")
        assertEquals(verifiedHls, res.bestAudioUrl)
        assertFalse("Unverified tail format must remain unprobed behind head/manifest probes", unverifiedTail in probedUrls)
        assertTrue(res.streams.any { it.url == unverifiedTail })
        assertFalse(res.streams.any { it.url == blockedTop1 || it.url == blockedTop2 })
    }

    @Test
    fun jioSaavnSignedAuthUrlPreferredAndTier2TitleFallbackRunsWhenArtistMismatches() = runBlocking {
        val signedAuthUrl = "https://sklktecdnems01.cdnsrv.jio.com/c/song123_320.mp4?Expires=999999&Signature=abc123"
        val saavnQueries = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val call = req.url.queryParameter("__call").orEmpty()

            when {
                url.contains("jiosaavn.com") && call == "search.getResults" -> {
                    saavnQueries.add(req.url.queryParameter("q").orEmpty())
                    jsonResponse(
                        req,
                        """
                        {
                          "results": [
                            {
                              "title": "Moneri Manush",
                              "subtitle": "Arijit Singh",
                              "more_info": {
                                "encrypted_media_url": "ENC_TOKEN_XYZ",
                                "duration": "240",
                                "artistMap": {
                                  "primary_artists": [{"name": "Arijit Singh"}]
                                }
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                }
                url.contains("jiosaavn.com") && call == "song.generateAuthToken" -> {
                    val bitrate = req.url.queryParameter("bitrate") ?: "320"
                    val signed = signedAuthUrl.replace("_320.mp4", "_${bitrate}.mp4")
                    jsonResponse(req, """{"auth_url":"$signed"}""")
                }
                url.contains("youtubei/v1/player") -> {
                    jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        // Uploader name on YouTube ("SVF Music Official") doesn't contain "Arijit Singh",
        // so Tier-1 strict artist match returns empty, and Tier-2 relaxed title match MUST still resolve signed auth_url.
        val result = api.getAudioStreamsForVideo(
            videoId = "saavnTier21",
            hintTitle = "Moneri Manush",
            hintArtist = "SVF Productions"
        )
        assertEquals(StreamSourceType.SAAVN, result.source)
        assertEquals(signedAuthUrl, result.bestAudioUrl)
        assertTrue(saavnQueries.isNotEmpty())
    }

    @Test
    fun failedFirstTrackDoesNotDoubleSkipSecondTrackInQueue() = runBlocking {
        val context = setupAndroidTestContext(isOnline = true)
        val attemptedVideoIds = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyJson = runCatching { JSONObject(requestBodyString(req)) }.getOrNull()
            val vid = bodyJson?.optString("videoId", "").orEmpty()

            when {
                url.contains("googlevideo.com/") -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .body(byteArrayOf(0x01, 0x02).toResponseBody("audio/mp4".toMediaType()))
                    .build()
                url.contains("youtubei/v1/player") && vid == "badFirst001" -> {
                    attemptedVideoIds.add(vid)
                    jsonResponse(req, """{"playabilityStatus":{"status":"UNPLAYABLE","reason":"Video unavailable"}}""")
                }
                url.contains("youtubei/v1/player") && (vid == "secondSong2" || vid == "thirdSong03") -> {
                    attemptedVideoIds.add(vid)
                    jsonResponse(
                        req,
                        """
                        {
                          "playabilityStatus": {"status": "OK"},
                          "videoDetails": {"title": "Playable $vid", "author": "Artist", "lengthSeconds": "190"},
                          "streamingData": {
                            "adaptiveFormats": [
                              {"itag": 140, "url": "https://rr1.googlevideo.com/$vid.m4a", "mimeType": "audio/mp4", "bitrate": 128000}
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> jsonResponse(req, """{"contents":{}}""")
                else -> jsonResponse(req, "{}")
            }
        }

        val viewModel = buildViewModel(context, interceptor)
        val queue = listOf(
            QueueTrack("badFirst001", "Broken Track", "Artist"),
            QueueTrack("secondSong2", "Second Track Must Play", "Artist"),
            QueueTrack("thirdSong03", "Third Track Not Skipped To", "Artist")
        )
        viewModel.playTracksQueue(queue, startIndex = 0)

        waitUntil("advanced once from broken first track to second track") {
            "badFirst001" in viewModel.uiState.value.failedVideoIds &&
                viewModel.playerState.value.activeTrack?.videoId == "secondSong2" &&
                viewModel.playerState.value.streamData != null
        }
        delay(200L)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(80))

        assertEquals(
            "Double-skip bug must not skip over secondSong2 to thirdSong03",
            "secondSong2",
            viewModel.playerState.value.activeTrack?.videoId
        )
        assertTrue("secondSong2" in attemptedVideoIds)
    }

    @Test
    fun runawayAutoSkipStopsAfterMaxConsecutiveAutoSkipsAndHttp403NeverHidesTrack() = runBlocking {
        val context = setupAndroidTestContext(isOnline = true)
        val attemptedPlayIds = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyJson = runCatching { JSONObject(requestBodyString(req)) }.getOrNull()
            val vid = bodyJson?.optString("videoId", "").orEmpty()

            when {
                url.contains("youtubei/v1/player") && vid.startsWith("unavail") -> {
                    attemptedPlayIds.add(vid)
                    jsonResponse(req, """{"playabilityStatus":{"status":"UNPLAYABLE","reason":"Removed"}}""")
                }
                url.contains("youtubei/v1/player") && vid == "loginBlock1" -> {
                    jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Confirm you're not a bot"}}""")
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> jsonResponse(req, """{"contents":{}}""")
                else -> jsonResponse(req, "{}")
            }
        }

        val viewModel = buildViewModel(context, interceptor)

        // 1. Play 5 unavailable tracks in a row -> removeFailedTracks must halt after MAX_CONSECUTIVE_AUTO_SKIPS (3)
        val brokenQueue = (1..5).map { idx ->
            QueueTrack("unavail000$idx", "Broken $idx", "Artist")
        }
        viewModel.playTracksQueue(brokenQueue, startIndex = 0)

        waitUntil("consecutive auto-skip halted within cap") {
            viewModel.uiState.value.failedVideoIds.size >= MusicPlayerController.MAX_CONSECUTIVE_AUTO_SKIPS &&
                !viewModel.playerState.value.streamLoading
        }
        delay(250L)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(80))

        assertTrue(
            "Consecutive auto-skip must stop before wiping all 5 tracks, failed=${viewModel.uiState.value.failedVideoIds}",
            viewModel.uiState.value.failedVideoIds.size <= MusicPlayerController.MAX_CONSECUTIVE_AUTO_SKIPS + 1
        )
        assertTrue(
            "Player must stop/surface error instead of playing infinitely",
            viewModel.playerState.value.playbackError != null
        )

        // 2. Playing a LOGIN_REQUIRED track must surface recoverable error without hiding the track
        viewModel.playTracksQueue(listOf(QueueTrack("loginBlock1", "Good Song With Bot Check", "Artist")), startIndex = 0)
        waitUntil("LOGIN_REQUIRED error surfaced without hiding track") {
            viewModel.playerState.value.activeTrack?.videoId == "loginBlock1" &&
                !viewModel.playerState.value.streamLoading &&
                viewModel.playerState.value.playbackError != null
        }
        assertFalse("loginBlock1" in viewModel.uiState.value.failedVideoIds)
        assertFalse("loginBlock1" in viewModel.libraryState.value.unplayableVideoIds)
    }

    @Test
    fun legacyLocalAndCloudFalsePositiveUnplayableRecordsRecoverAutomatically() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val libDir = File(context.filesDir, "sd_library").apply { mkdirs() }
        val libFile = File(libDir, "library_v1.json")

        // Write a legacy v1 library file without unplayableSchemaVersion (containing false-positive hidden tracks)
        libFile.writeText(
            JSONObject()
                .put("unplayableVideoIds", JSONArray().put("falsePos403").put("falsePosBg"))
                .toString()
        )
        val repo = UserLibraryRepository(context, OkHttpClient())
        repo.loadFromDisk()
        assertTrue(
            "Legacy schema < 2 must clear old false-positive local hidden IDs on upgrade",
            repo.state.value.unplayableVideoIds.isEmpty()
        )

        // Cloud TrackAudioStatusDoc classification: 403/500/LOGIN_REQUIRED/background/timeout recover as playable,
        // while genuine UNPLAYABLE / 404 remains unplayable.
        val false403Doc = TrackAudioStatusDoc(
            videoId = "cloud403",
            status = TrackAudioStatusDoc.STATUS_UNPLAYABLE,
            reason = "Stream link expired or restricted (HTTP 403). Tap Retry to fetch a fresh stream.",
            errorCode = "UNAVAILABLE"
        )
        val falseBgDoc = TrackAudioStatusDoc(
            videoId = "cloudBg",
            status = TrackAudioStatusDoc.STATUS_UNPLAYABLE,
            reason = "Background stream check returned unplayable.",
            errorCode = "UNAVAILABLE"
        )
        val falseLoginDoc = TrackAudioStatusDoc(
            videoId = "cloudLogin",
            status = TrackAudioStatusDoc.STATUS_UNPLAYABLE,
            reason = "Track is unavailable (LOGIN_REQUIRED).",
            errorCode = "UNAVAILABLE"
        )
        val trueUnplayableDoc = TrackAudioStatusDoc(
            videoId = "trueDead1",
            status = TrackAudioStatusDoc.STATUS_UNPLAYABLE,
            reason = "Track is unavailable (UNPLAYABLE).",
            errorCode = "UNAVAILABLE"
        )

        assertEquals(TrackAudioStatusDoc.STATUS_PLAYABLE, false403Doc.normalizedEffectiveStatus())
        assertEquals(TrackAudioStatusDoc.STATUS_PLAYABLE, falseBgDoc.normalizedEffectiveStatus())
        assertEquals(TrackAudioStatusDoc.STATUS_PLAYABLE, falseLoginDoc.normalizedEffectiveStatus())
        assertEquals(TrackAudioStatusDoc.STATUS_UNPLAYABLE, trueUnplayableDoc.normalizedEffectiveStatus())
    }

    @Test
    fun jioSaavnBlockedWebCdnFallsBackToReachableDirectAacUrl() = runBlocking {
        val blockedWebUrl = "https://web.saavncdn.com/999/hit_song_320.mp4?Expires=999999&Signature=dead"
        val workingAacUrl = "https://aac.saavncdn.com/999/hit_song_320.mp4"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val host = req.url.host.lowercase()
            val call = req.url.queryParameter("__call").orEmpty()

            when {
                host.contains("jiosaavn.com") && call == "search.getResults" -> {
                    jsonResponse(
                        req,
                        """
                        {
                          "results": [
                            {
                              "title": "Kesariya",
                              "subtitle": "Arijit Singh",
                              "more_info": {
                                "encrypted_media_url": "ENC_KESARIYA",
                                "duration": "268",
                                "artistMap": {
                                  "primary_artists": [{"name": "Arijit Singh"}]
                                }
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                }
                host.contains("jiosaavn.com") && call == "song.generateAuthToken" -> {
                    val bitrate = req.url.queryParameter("bitrate") ?: "320"
                    val signed = blockedWebUrl.replace("_320.mp4", "_${bitrate}.mp4")
                    jsonResponse(req, """{"auth_url":"$signed"}""")
                }
                host == "web.saavncdn.com" -> {
                    jsonResponse(req, "Forbidden", code = 403)
                }
                host == "aac.saavncdn.com" -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .body(byteArrayOf(0x01, 0x02, 0x03).toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                url.contains("youtubei/v1/player") -> {
                    jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val result = api.getAudioStreamsForVideo(
            videoId = "saavnWeb403",
            hintTitle = "Kesariya",
            hintArtist = "Arijit Singh",
            hintDurationSec = 268
        )

        assertEquals(StreamSourceType.SAAVN, result.source)
        assertEquals(workingAacUrl, result.bestAudioUrl)
        assertFalse(
            "Blocked web.saavncdn.com URLs must be dropped after 403 probe",
            result.streams.any { it.url.contains("web.saavncdn.com") }
        )
        assertTrue(result.streams.all { it.url.contains("aac.saavncdn.com") })
    }

    @Test
    fun singleTrackWithEndlessQueueDoesNotAutoSkipAndDistinctHostFallbackRemainsSelectable() {
        val context = setupAndroidTestContext(isOnline = true)
        val viewModel = buildViewModel(context, Interceptor { chain -> jsonResponse(chain.request(), "{}") })
        val controllerField = MusicViewModel::class.java.getDeclaredField("playerController").apply {
            isAccessible = true
        }
        val controller = controllerField.get(viewModel) as MusicPlayerController
        val stateField = MusicPlayerController::class.java.getDeclaredField("_state").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val stateFlow = stateField.get(controller) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>
        val attemptedField = MusicPlayerController::class.java.getDeclaredField("attemptedFallbackStreamIndices").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val attemptedIndices = attemptedField.get(controller) as MutableSet<Int>
        val failedUrlsField = MusicPlayerController::class.java.getDeclaredField("failedStreamUrls").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val failedUrls = failedUrlsField.get(controller) as MutableSet<String>

        val singleTrack = QueueTrack("single0001", "Single Song", "Artist", durationSeconds = 210)
        stateFlow.value = stateFlow.value.copy(
            queue = listOf(singleTrack),
            currentTrackIndex = 0,
            activeTrack = singleTrack,
            endlessQueue = true
        )
        assertFalse(
            "Single-track failure must never auto-skip away from user's selected song even when endlessQueue=true",
            controller.canAutoSkipToNextTrack()
        )

        val streams = listOf(
            com.sdmusic.app.data.model.MusicAudioStreamOption(
                url = "https://web.saavncdn.com/track_320.mp4",
                mimeType = "audio/mp4",
                bitrate = 320_000,
                audioQuality = "High (320k)",
                source = StreamSourceType.SAAVN
            ),
            com.sdmusic.app.data.model.MusicAudioStreamOption(
                url = "https://web.saavncdn.com/track_160.mp4",
                mimeType = "audio/mp4",
                bitrate = 160_000,
                audioQuality = "Standard (160k)",
                source = StreamSourceType.SAAVN
            ),
            com.sdmusic.app.data.model.MusicAudioStreamOption(
                url = "https://aac.saavncdn.com/track_320.mp4",
                mimeType = "audio/mp4",
                bitrate = 320_000,
                audioQuality = "High (320k)",
                source = StreamSourceType.SAAVN
            )
        )
        attemptedIndices.clear()
        attemptedIndices.addAll(listOf(0, 1))
        failedUrls.clear()
        failedUrls.add("https://web.saavncdn.com/track_320.mp4")
        failedUrls.add("https://web.saavncdn.com/track_160.mp4")

        val nextIdx = controller.pickNextFallbackStreamIndex(streams, currentIdx = 1)
        assertEquals(
            "Distinct working host aac.saavncdn.com must still be selected even after 2 failed web.saavncdn.com attempts",
            2,
            nextIdx
        )
    }

    @Test
    fun smartRetryAfterYouTubeFailureUsesRelaxedJioSaavnOverSoftYouTubeFallback() = runBlocking {
        val failedYtUrl = "https://rr1---dead.googlevideo.com/videoplayback?id=ytfail&c=ANDROID"
        val workingSaavnUrl = "https://aac.saavncdn.com/retry/moneri_320.mp4"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val host = req.url.host.lowercase()
            val call = req.url.queryParameter("__call").orEmpty()

            when {
                url.contains("youtubei/v1/player") -> {
                    jsonResponse(
                        req,
                        """
                        {
                          "playabilityStatus": {"status": "OK"},
                          "videoDetails": {"title": "Moneri Manush", "author": "SVF Productions", "lengthSeconds": "240"},
                          "streamingData": {
                            "adaptiveFormats": [
                              {"itag": 140, "url": "$failedYtUrl", "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": 128000}
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                }
                host.contains("jiosaavn.com") && call == "search.getResults" -> {
                    Thread.sleep(60L)
                    jsonResponse(
                        req,
                        """
                        {
                          "results": [
                            {
                              "title": "Moneri Manush",
                              "subtitle": "Arijit Singh",
                              "more_info": {
                                "encrypted_media_url": "ENC_RETRY",
                                "duration": "240",
                                "artistMap": {
                                  "primary_artists": [{"name": "Arijit Singh"}]
                                }
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                }
                host.contains("jiosaavn.com") && call == "song.generateAuthToken" -> {
                    val bitrate = req.url.queryParameter("bitrate") ?: "320"
                    val signed = workingSaavnUrl.replace("_320.mp4", "_${bitrate}.mp4")
                    jsonResponse(req, """{"auth_url":"$signed"}""")
                }
                host == "aac.saavncdn.com" || host.contains("googlevideo.com") -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .body(byteArrayOf(0x01, 0x02).toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val result = api.getAudioStreamsForVideo(
            videoId = "ytRetrySvn1",
            hintTitle = "Moneri Manush",
            hintArtist = "SVF Productions",
            bypassCache = true,
            hintDurationSec = 240,
            excludeSources = setOf(StreamSourceType.YOUTUBE),
            preferAlternateClientOrder = true
        )

        assertEquals(StreamSourceType.SAAVN, result.source)
        assertEquals(workingSaavnUrl, result.bestAudioUrl)
    }

    @Test
    fun jioSaavnMatchesDashSeparatedTitleMovieFormat() = runBlocking {
        val workingAacUrl = "https://aac.saavncdn.com/dash/kesariya_320.mp4"
        val queriedTerms = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val call = req.url.queryParameter("__call").orEmpty()

            when {
                req.url.toString().contains("youtubei/v1/player") -> {
                    jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                }
                host.contains("jiosaavn.com") && call == "search.getResults" -> {
                    val q = req.url.queryParameter("q").orEmpty()
                    queriedTerms.add(q)
                    if (q.contains("Kesariya", ignoreCase = true)) {
                        jsonResponse(
                            req,
                            """
                            {
                              "results": [
                                {
                                  "title": "Kesariya",
                                  "subtitle": "Arijit Singh",
                                  "more_info": {
                                    "encrypted_media_url": "ENC_KESARIYA_DASH",
                                    "duration": "268",
                                    "artistMap": {
                                      "primary_artists": [{"name": "Arijit Singh"}]
                                    }
                                  }
                                }
                              ]
                            }
                            """.trimIndent()
                        )
                    } else {
                        jsonResponse(req, """{"results":[]}""")
                    }
                }
                host.contains("jiosaavn.com") && call == "song.generateAuthToken" -> {
                    val bitrate = req.url.queryParameter("bitrate") ?: "320"
                    val signed = workingAacUrl.replace("_320.mp4", "_${bitrate}.mp4")
                    jsonResponse(req, """{"auth_url":"$signed"}""")
                }
                host == "aac.saavncdn.com" -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .body(byteArrayOf(0x01, 0x02).toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val result = api.getAudioStreamsForVideo(
            videoId = "dashTitle01",
            hintTitle = "Kesariya - Brahmastra | Ranbir Kapoor",
            hintArtist = "Arijit Singh",
            hintDurationSec = 268
        )

        assertEquals(StreamSourceType.SAAVN, result.source)
        assertEquals(workingAacUrl, result.bestAudioUrl)
        assertTrue(queriedTerms.any { it.contains("Kesariya", ignoreCase = true) })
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
        timeoutMs: Long = 8_000L,
        predicate: () -> Boolean
    ) {
        val start = System.currentTimeMillis()
        while (!predicate()) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(35))
            if (System.currentTimeMillis() - start > timeoutMs) {
                throw AssertionError("Timed out waiting for: $label")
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

    private fun jsonResponse(req: Request, body: String, code: Int = 200): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
}
