package com.sdmusic.app

import android.content.Context
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.player.MusicPlayerController
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WebParityStreamingFixTest {

    private fun jsonResponse(
        req: okhttp3.Request,
        body: String,
        cacheControlHeader: String? = null
    ): Response {
        val builder = Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
        if (cacheControlHeader != null) {
            builder.header("Cache-Control", cacheControlHeader)
        }
        return builder.build()
    }

    @Test
    fun getAudioStreamsForVideo_excludesVideoOnlyAdaptiveFormatsEvenWhenHigherBitrate() = runBlocking<Unit> {
        val audioMp4Url = "https://rr1---sn-audio.googlevideo.com/videoplayback?id=aud140&c=ANDROID"
        val audioWebmUrl = "https://rr1---sn-audio.googlevideo.com/videoplayback?id=aud251&c=ANDROID"
        val video1080Url = "https://rr1---sn-video.googlevideo.com/videoplayback?id=vid137&c=ANDROID"
        val video720Url = "https://rr1---sn-video.googlevideo.com/videoplayback?id=vid247&c=ANDROID"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath.lowercase()
            when {
                path.endsWith("/youtubei/v1/player") -> {
                    val body = JSONObject().apply {
                        put("playabilityStatus", JSONObject().put("status", "OK"))
                        put(
                            "videoDetails",
                            JSONObject().apply {
                                put("title", "Audio Priority Track")
                                put("author", "Audio Artist")
                                put("lengthSeconds", "195")
                            }
                        )
                        put(
                            "streamingData",
                            JSONObject().put(
                                "adaptiveFormats",
                                JSONArray()
                                    .put(
                                        JSONObject().apply {
                                            put("itag", 137)
                                            put("url", video1080Url)
                                            put("mimeType", "video/mp4; codecs=\"avc1.640028\"")
                                            put("bitrate", 3_500_000)
                                        }
                                    )
                                    .put(
                                        JSONObject().apply {
                                            put("itag", 247)
                                            put("url", video720Url)
                                            put("mimeType", "video/webm; codecs=\"vp9\"")
                                            put("bitrate", 1_800_000)
                                        }
                                    )
                                    .put(
                                        JSONObject().apply {
                                            put("itag", 140)
                                            put("url", audioMp4Url)
                                            put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                            put("bitrate", 130_000)
                                        }
                                    )
                                    .put(
                                        JSONObject().apply {
                                            put("itag", 251)
                                            put("url", audioWebmUrl)
                                            put("mimeType", "audio/webm; codecs=\"opus\"")
                                            put("bitrate", 145_000)
                                        }
                                    )
                            )
                        )
                    }.toString()
                    jsonResponse(req, body)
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

        val res = api.getAudioStreamsForVideo("dQw4w9WgXcQ", "Audio Priority Track", "Audio Artist")
        assertTrue(res.streams.isNotEmpty())
        assertTrue(res.streams.all { it.mimeType.startsWith("audio/") })
        assertFalse(res.streams.any { it.url == video1080Url || it.url == video720Url })
        assertTrue(res.bestAudioUrl == audioWebmUrl || res.bestAudioUrl == audioMp4Url)
    }

    @Test
    fun workerStreams_resolvesRelativeProxyUrls_bypassesHttpCache_andPreservesStreamOnTransientProbeTimeout() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cacheDir = File(context.cacheDir, "test_worker_http_cache").apply {
            deleteRecursively()
            mkdirs()
        }
        val workerCallCount = AtomicInteger(0)

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath.lowercase()
            when {
                path.endsWith("/api/stream") -> {
                    val callNum = workerCallCount.incrementAndGet()
                    val body = JSONObject().apply {
                        put("title", "Worker Parity Song")
                        put("artist", "Worker Artist")
                        put("duration", 200)
                        put(
                            "streams",
                            JSONArray()
                                .put(
                                    JSONObject().apply {
                                        put("url", "https://cdn-mirror.audiocdn.example/stream_$callNum.m4a")
                                        put("mimeType", "audio/mp4")
                                        put("bitrate", 192_000)
                                    }
                                )
                                .put(
                                    JSONObject().apply {
                                        put("url", "/api/proxy?url=https%3A%2F%2Fcdn-mirror.audiocdn.example%2Falt_$callNum.m4a")
                                        put("mimeType", "audio/mp4")
                                        put("bitrate", 128_000)
                                    }
                                )
                        )
                    }.toString()
                    // Even if server sends max-age=3600, /api/stream must bypass OkHttp HTTP cache
                    jsonResponse(req, body, cacheControlHeader = "public, max-age=3600")
                }
                req.header("Range")?.startsWith("bytes=0-") == true -> {
                    throw SocketTimeoutException("Simulated transient probe timeout")
                }
                else -> {
                    Thread.sleep(2_000)
                    jsonResponse(req, "{}")
                }
            }
        }

        val httpClient = OkHttpClient.Builder()
            .cache(Cache(cacheDir, 4L * 1024L * 1024L))
            .addInterceptor(interceptor)
            .build()

        val api = MusicApiClient(
            httpClient = httpClient,
            apiBaseUrl = "https://worker.sdmusic.example"
        )

        val first = api.getAudioStreamsForVideo("dQw4w9WgXcQ", "Worker Parity Song", "Worker Artist")
        assertEquals(2, first.streams.size)
        assertEquals(
            "https://worker.sdmusic.example/api/proxy?url=https%3A%2F%2Fcdn-mirror.audiocdn.example%2Falt_1.m4a",
            first.streams[0].url
        )
        assertEquals("https://cdn-mirror.audiocdn.example/stream_1.m4a", first.streams[1].url)

        // Calling with bypassCache=true must still query worker fresh (bypassing OkHttp HTTP disk cache)
        val refreshed = api.getAudioStreamsForVideo(
            videoId = "dQw4w9WgXcQ",
            hintTitle = "Worker Parity Song",
            hintArtist = "Worker Artist",
            bypassCache = true
        )
        assertEquals(2, workerCallCount.get())
        assertEquals(
            "https://worker.sdmusic.example/api/proxy?url=https%3A%2F%2Fcdn-mirror.audiocdn.example%2Falt_2.m4a",
            refreshed.streams[0].url
        )

        cacheDir.deleteRecursively()
    }

    @Test
    fun resolveAdaptiveManifestMimeType_detectsHlsAndDashBehindProxyUrls() {
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            MusicPlayerController.resolveAdaptiveManifestMimeType(
                mimeType = "audio/mp4",
                url = "https://worker.sdmusic.example/api/proxy?url=https%3A%2F%2Fmanifest.googlevideo.com%2Fapi%2Fmanifest%2Fhls_playlist%2Fmaster.m3u8"
            )
        )
        assertEquals(
            MimeTypes.APPLICATION_MPD,
            MusicPlayerController.resolveAdaptiveManifestMimeType(
                mimeType = "audio/mp4",
                url = "https://worker.sdmusic.example/api/proxy?url=https%3A%2F%2Fmanifest.googlevideo.com%2Fdash.mpd"
            )
        )
    }
}
