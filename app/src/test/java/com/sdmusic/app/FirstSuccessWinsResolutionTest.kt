package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Binder
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.model.PlaybackErrorCode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.PlaybackSessionStore
import com.sdmusic.app.player.SdMusicPlaybackService
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FirstSuccessWinsResolutionTest {

    private lateinit var context: Context
    private var activeController: MusicPlayerController? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val shadowApp = Shadows.shadowOf(context as Application)
        shadowApp.setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
    }

    @After
    fun tearDown() {
        activeController?.release()
        activeController = null
    }

    private fun jsonResponse(req: okhttp3.Request, body: String, code: Int = 200): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    private fun buildPlayerJson(streamUrl: String, title: String = "Fast Winner"): String {
        return JSONObject().apply {
            put("playabilityStatus", JSONObject().put("status", "OK"))
            put(
                "videoDetails",
                JSONObject().apply {
                    put("title", title)
                    put("author", "Fast Artist")
                    put("lengthSeconds", "205")
                }
            )
            put(
                "streamingData",
                JSONObject().put(
                    "adaptiveFormats",
                    JSONArray().put(
                        JSONObject().apply {
                            put("itag", 140)
                            put("url", streamUrl)
                            put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                            put("bitrate", 160_000)
                        }
                    )
                )
            )
        }.toString()
    }

    @Test
    fun getAudioStreamsForVideo_firstSuccessWinsDoesNotWaitForSlowWorkerVisitorOrSongDetails() = runBlocking {
        val fastUrl = "https://rr1---fast.googlevideo.com/videoplayback?id=fast123&c=ANDROID"
        val stalledWorkerCount = AtomicInteger(0)

        val racingNetwork = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val path = req.url.encodedPath.lowercase()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                path.endsWith("/api/stream") -> {
                    stalledWorkerCount.incrementAndGet()
                    Thread.sleep(3_000)
                    jsonResponse(req, "{}")
                }
                path.endsWith("/youtubei/v1/visitor_id") || path.endsWith("/sw.js_data") -> {
                    Thread.sleep(2_200)
                    jsonResponse(req, "{}")
                }
                path.endsWith("/youtubei/v1/next") -> {
                    Thread.sleep(3_000)
                    jsonResponse(req, "{}")
                }
                path.endsWith("/youtubei/v1/player") -> {
                    when (clientName) {
                        // ANDROID_VR fails quickly, IOS stalls, ANDROID responds fast
                        "28" -> jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                        "5" -> {
                            Thread.sleep(3_000)
                            jsonResponse(req, "{}")
                        }
                        else -> {
                            Thread.sleep(20)
                            jsonResponse(req, buildPlayerJson(fastUrl))
                        }
                    }
                }
                host.contains("jiosaavn.com") -> {
                    Thread.sleep(3_000)
                    jsonResponse(req, "{}")
                }
                req.header("Range")?.startsWith("bytes=0-") == true -> {
                    Thread.sleep(10)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .body(byteArrayOf(0x01, 0x02, 0x03).toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(racingNetwork).build(),
            apiBaseUrl = "https://worker.sdmusic.example"
        )

        val startedMs = System.currentTimeMillis()
        val result = api.getAudioStreamsForVideo(
            videoId = "dQw4w9WgXcQ",
            hintTitle = "Fast Winner",
            hintArtist = "Fast Artist"
        )
        val elapsedMs = System.currentTimeMillis() - startedMs

        assertTrue("Expected fast winner URL, got ${result.bestAudioUrl}", result.bestAudioUrl == fastUrl)
        assertEquals(StreamSourceType.YOUTUBE, result.source)
        assertEquals(1, stalledWorkerCount.get())
        assertTrue(
            "First-success-wins took ${elapsedMs}ms instead of returning immediately without waiting for 3000ms peers",
            elapsedMs < 1_000L
        )
    }

    @Test
    fun getAudioStreamsForVideo_saavnHintCanWinFastWhenWorkerAndInnertubeStall() = runBlocking {
        val racingNetwork = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val path = req.url.encodedPath.lowercase()

            when {
                path.endsWith("/api/stream") ||
                    path.endsWith("/youtubei/v1/player") ||
                    path.endsWith("/youtubei/v1/next") -> {
                    Thread.sleep(3_000)
                    jsonResponse(req, "{}")
                }
                host.contains("jiosaavn.com") && req.url.queryParameter("__call") == "search.getResults" -> {
                    val body = JSONObject().put(
                        "results",
                        JSONArray().put(
                            JSONObject().apply {
                                put("title", "Race Song")
                                put("subtitle", "Race Artist")
                                put(
                                    "more_info",
                                    JSONObject().apply {
                                        put("encrypted_media_url", "ENC_FAST")
                                        put("duration", "200")
                                    }
                                )
                            }
                        )
                    ).toString()
                    jsonResponse(req, body)
                }
                host.contains("jiosaavn.com") && req.url.queryParameter("__call") == "song.generateAuthToken" -> {
                    val body = JSONObject().put(
                        "auth_url",
                        "https://aac.saavncdn.com/fast/race_320.mp4?Expires=999999"
                    ).toString()
                    jsonResponse(req, body)
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(racingNetwork).build(),
            apiBaseUrl = "https://worker.sdmusic.example"
        )

        val startedMs = System.currentTimeMillis()
        val result = api.getAudioStreamsForVideo(
            videoId = "9bZkp7q19f0",
            hintTitle = "Race Song",
            hintArtist = "Race Artist"
        )
        val elapsedMs = System.currentTimeMillis() - startedMs

        assertEquals(StreamSourceType.SAAVN, result.source)
        assertTrue(result.streams.isNotEmpty())
        assertTrue(
            "Saavn fast path took ${elapsedMs}ms instead of winning before 3000ms Innertube/Worker peers",
            elapsedMs < 1_000L
        )
    }

    @Test
    fun playerController_startsStreamLookupWithoutWaitingForSlowDatabaseCheck_andHandlesDelayedUnplayable() {
        val fastUrl = "https://rr2---fast.googlevideo.com/videoplayback?id=nonblock1&c=ANDROID"
        val streamRequestTimeMs = AtomicLong(0L)

        val fastNetwork = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath.lowercase()
            when {
                path.endsWith("/youtubei/v1/player") -> {
                    streamRequestTimeMs.compareAndSet(0L, System.currentTimeMillis())
                    jsonResponse(req, buildPlayerJson(fastUrl, title = "NonBlocking Track"))
                }
                req.header("Range")?.startsWith("bytes=0-") == true -> {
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

        val client = OkHttpClient.Builder().addInterceptor(fastNetwork).build()
        val api = MusicApiClient(httpClient = client, apiBaseUrl = "")
        val repo = MusicRepository(api = api, appContext = context, streamHttpClient = client)
        val controller = MusicPlayerController(
            context = context,
            repository = repo,
            sessionStore = PlaybackSessionStore(context)
        ).also { activeController = it }

        val failedCount = AtomicInteger(0)
        controller.onTrackFailed = { _, _, _ -> failedCount.incrementAndGet() }
        controller.checkDatabaseTrackPlayable = {
            // Simulate a 1,200ms remote DB check; must NOT delay stream lookup, and finally marks unplayable
            delay(1_200L)
            false
        }

        val track = QueueTrack(
            videoId = "kJQP7kiw5Fk",
            title = "NonBlocking Track",
            artist = "Test Artist",
            thumbnail = "",
            durationSeconds = 205
        )
        val clickedAtMs = System.currentTimeMillis()
        controller.loadAndPlayTrack(track, nextQueue = listOf(track))

        // Pump main looper briefly (< 400ms): stream lookup must have already run and resolved!
        val deadlineEarly = System.currentTimeMillis() + 500L
        while (System.currentTimeMillis() < deadlineEarly && controller.state.value.streamData == null) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(20)
        }

        assertTrue("Stream request should start immediately without waiting for DB check", streamRequestTimeMs.get() > 0L)
        val lookupDelay = streamRequestTimeMs.get() - clickedAtMs
        assertTrue("Stream lookup started too late (${lookupDelay}ms), blocked on DB check", lookupDelay < 450L)
        assertNotNull("streamData should resolve before 1200ms DB check finishes", controller.state.value.streamData)

        // Now pump until the 1,200ms non-blocking DB check returns false and aborts playback
        val deadlineLate = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < deadlineLate && failedCount.get() == 0) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(40))
            Thread.sleep(40)
        }

        assertEquals(1, failedCount.get())
        assertEquals(PlaybackErrorCode.UNAVAILABLE, controller.state.value.playbackError?.code)
    }

    @Test
    fun getAudioStreamsForVideo_fallsBackToTvEmbeddedClientAndPreservesSecondaryStreams() = runBlocking {
        val tvStream1 = "https://rr3---tv.googlevideo.com/videoplayback?id=tv140&c=TVHTML5_SIMPLY_EMBEDDED_PLAYER"
        val tvStream2 = "https://rr3---tv.googlevideo.com/videoplayback?id=tv251&c=TVHTML5_SIMPLY_EMBEDDED_PLAYER"
        val tvStream3 = "https://rr3---tv.googlevideo.com/videoplayback?id=tv139&c=TVHTML5_SIMPLY_EMBEDDED_PLAYER"
        val tvStream4 = "https://rr3---tv.googlevideo.com/videoplayback?id=tv249&c=TVHTML5_SIMPLY_EMBEDDED_PLAYER"
        val capturedThirdPartyEmbedUrl = java.util.concurrent.atomic.AtomicReference<String?>(null)

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath.lowercase()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                path.endsWith("/youtubei/v1/player") -> {
                    when (clientName) {
                        "28", "3", "5" -> jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                        "85" -> {
                            val bodyBuf = okio.Buffer()
                            req.body?.writeTo(bodyBuf)
                            val reqJson = runCatching { JSONObject(bodyBuf.readUtf8()) }.getOrNull()
                            capturedThirdPartyEmbedUrl.set(
                                reqJson?.optJSONObject("context")
                                    ?.optJSONObject("thirdParty")
                                    ?.optString("embedUrl")
                            )
                            val body = JSONObject().apply {
                                put("playabilityStatus", JSONObject().put("status", "OK"))
                                put(
                                    "videoDetails",
                                    JSONObject().apply {
                                        put("title", "Embed Fallback Track")
                                        put("author", "Embed Artist")
                                        put("lengthSeconds", "210")
                                    }
                                )
                                put(
                                    "streamingData",
                                    JSONObject().put(
                                        "adaptiveFormats",
                                        JSONArray()
                                            .put(JSONObject().apply {
                                                put("itag", 140)
                                                put("url", tvStream1)
                                                put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                                put("bitrate", 128_000)
                                            })
                                            .put(JSONObject().apply {
                                                put("itag", 251)
                                                put("url", tvStream2)
                                                put("mimeType", "audio/webm; codecs=\"opus\"")
                                                put("bitrate", 160_000)
                                            })
                                            .put(JSONObject().apply {
                                                put("itag", 139)
                                                put("url", tvStream3)
                                                put("mimeType", "audio/mp4; codecs=\"mp4a.40.5\"")
                                                put("bitrate", 48_000)
                                            })
                                            .put(JSONObject().apply {
                                                put("itag", 249)
                                                put("url", tvStream4)
                                                put("mimeType", "audio/webm; codecs=\"opus\"")
                                                put("bitrate", 55_000)
                                            })
                                    )
                                )
                            }.toString()
                            jsonResponse(req, body)
                        }
                        else -> jsonResponse(req, """{"playabilityStatus":{"status":"UNPLAYABLE"}}""")
                    }
                }
                req.header("Range")?.startsWith("bytes=0-") == true -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .body(byteArrayOf(0x01, 0x02, 0x03).toResponseBody("audio/mp4".toMediaType()))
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
            videoId = "tvFallback01",
            hintTitle = "Embed Fallback Track",
            hintArtist = "Embed Artist"
        )

        assertEquals("https://www.youtube.com/", capturedThirdPartyEmbedUrl.get())
        assertEquals(StreamSourceType.YOUTUBE, result.source)
        assertEquals(4, result.streams.size)
        assertTrue(result.streams.any { it.url == tvStream3 })
        assertTrue(result.streams.any { it.url == tvStream4 })
    }

    @Test
    fun getAudioStreamsForVideo_wrongArtistSaavnDoesNotHijackValidYouTubeStream() = runBlocking {
        val ytUrl = "https://rr4---sn.googlevideo.com/videoplayback?id=realYt01&c=ANDROID"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val path = req.url.encodedPath.lowercase()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                host.contains("jiosaavn.com") && req.url.queryParameter("__call") == "search.getResults" -> {
                    val body = JSONObject().put(
                        "results",
                        JSONArray().put(
                            JSONObject().apply {
                                put("title", "Race Song")
                                put("subtitle", "Completely Wrong Singer")
                                put(
                                    "more_info",
                                    JSONObject().apply {
                                        put("encrypted_media_url", "ENC_WRONG_ARTIST")
                                        put("duration", "200")
                                    }
                                )
                            }
                        )
                    ).toString()
                    jsonResponse(req, body)
                }
                host.contains("jiosaavn.com") && req.url.queryParameter("__call") == "song.generateAuthToken" -> {
                    val body = JSONObject().put(
                        "auth_url",
                        "https://aac.saavncdn.com/wrong/artist_320.mp4?Expires=999999"
                    ).toString()
                    jsonResponse(req, body)
                }
                path.endsWith("/youtubei/v1/player") -> {
                    if (clientName == "3") {
                        Thread.sleep(150)
                        jsonResponse(req, buildPlayerJson(ytUrl, title = "Race Song"))
                    } else {
                        jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                    }
                }
                req.header("Range")?.startsWith("bytes=0-") == true -> {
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
            videoId = "ytRealTrack1",
            hintTitle = "Race Song",
            hintArtist = "Actual Original Artist"
        )

        assertEquals(StreamSourceType.YOUTUBE, result.source)
        assertEquals(ytUrl, result.bestAudioUrl)
    }
}
