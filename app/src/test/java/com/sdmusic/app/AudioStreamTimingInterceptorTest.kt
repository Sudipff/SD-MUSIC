package com.sdmusic.app

import android.util.Log
import com.sdmusic.app.data.network.MusicApiClient
import kotlinx.coroutines.runBlocking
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
import java.net.SocketTimeoutException
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AudioStreamTimingInterceptorTest {

    private data class CapturedLog(
        val level: Int,
        val tag: String,
        val message: String
    ) {
        fun formatted(): String {
            val lvl = when (level) {
                Log.WARN -> "W"
                Log.ERROR -> "E"
                Log.DEBUG -> "D"
                else -> "I"
            }
            return "$lvl/$tag: $message"
        }
    }

    @Test
    fun streamApiTimingInterceptor_logsWorkerPlayerProbeSaavnAndCacheResponseTimes() = runBlocking {
        val capturedLogs = Collections.synchronizedList(mutableListOf<CapturedLog>())

        val fakeNetwork = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val path = req.url.encodedPath.lowercase()
            val jsonType = "application/json; charset=utf-8".toMediaType()

            // Simulate realistic network latency per endpoint
            when {
                path.endsWith("/api/stream") -> {
                    Thread.sleep(35)
                    val body = JSONObject().apply {
                        put("title", "Test Worker Track")
                        put("artist", "Test Artist")
                        put("duration", 215)
                        put(
                            "streams",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("url", "https://rr1---sn-test.googlevideo.com/videoplayback?id=abc&token=secret123")
                                    put("mimeType", "audio/mp4")
                                    put("bitrate", 128000)
                                }
                            )
                        )
                    }.toString()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody(jsonType))
                        .build()
                }
                path.endsWith("/youtubei/v1/player") -> {
                    Thread.sleep(45)
                    val body = JSONObject().apply {
                        put("playabilityStatus", JSONObject().put("status", "OK"))
                        put(
                            "videoDetails",
                            JSONObject().apply {
                                put("title", "Innertube Song")
                                put("author", "Innertube Artist")
                                put("lengthSeconds", "210")
                            }
                        )
                        put(
                            "streamingData",
                            JSONObject().put(
                                "adaptiveFormats",
                                JSONArray().put(
                                    JSONObject().apply {
                                        put("itag", 140)
                                        put("url", "https://rr2---sn-test.googlevideo.com/videoplayback?id=yt1&sig=hidden")
                                        put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                        put("bitrate", 130000)
                                    }
                                )
                            )
                        )
                    }.toString()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody(jsonType))
                        .build()
                }
                host.contains("jiosaavn.com") && req.url.queryParameter("__call") == "search.getResults" -> {
                    Thread.sleep(25)
                    val body = JSONObject().put(
                        "results",
                        JSONArray().put(
                            JSONObject().apply {
                                put("title", "Innertube Song")
                                put("subtitle", "Innertube Artist")
                                put(
                                    "more_info",
                                    JSONObject().apply {
                                        put("encrypted_media_url", "ENC_MEDIA_SAMPLE")
                                        put("duration", "210")
                                    }
                                )
                            }
                        )
                    ).toString()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody(jsonType))
                        .build()
                }
                host.contains("jiosaavn.com") && req.url.queryParameter("__call") == "song.generateAuthToken" -> {
                    Thread.sleep(20)
                    val body = JSONObject().put(
                        "auth_url",
                        "https://aac.saavncdn.com/123/sample_320.mp4?Expires=999999"
                    ).toString()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody(jsonType))
                        .build()
                }
                req.header("Range")?.startsWith("bytes=0-") == true -> {
                    Thread.sleep(15)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .body(byteArrayOf(0x00, 0x01, 0x02).toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                else -> {
                    // Non-stream endpoints (e.g. /youtubei/v1/next for getSongDetails)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("{}".toResponseBody(jsonType))
                        .build()
                }
            }
        }

        val httpClient = OkHttpClient.Builder()
            .addInterceptor(fakeNetwork)
            .build()

        // 1) Worker /api/stream + stream probe + in-memory cache hit
        val workerApi = MusicApiClient(
            httpClient = httpClient,
            apiBaseUrl = "https://worker.sdmusic.example",
            streamLogSink = { level, tag, msg ->
                capturedLogs.add(CapturedLog(level, tag, msg))
            }
        )
        val workerRes = workerApi.getAudioStreamsForVideo("dQw4w9WgXcQ", "Test Worker Track", "Test Artist")
        assertTrue(workerRes.streams.isNotEmpty())
        val cachedRes = workerApi.getAudioStreamsForVideo("dQw4w9WgXcQ", "Test Worker Track", "Test Artist")
        assertEquals(workerRes.bestAudioUrl, cachedRes.bestAudioUrl)

        // 2) Direct Innertube /youtubei/v1/player + Saavn fallback/token APIs
        val directApi = MusicApiClient(
            httpClient = httpClient,
            apiBaseUrl = "",
            streamLogSink = { level, tag, msg ->
                capturedLogs.add(CapturedLog(level, tag, msg))
            }
        )
        val directRes = directApi.getAudioStreamsForVideo("9bZkp7q19f0", "Innertube Song", "Innertube Artist")
        assertTrue(directRes.streams.isNotEmpty())

        val formattedLines = capturedLogs.map { it.formatted() }
        formattedLines.forEach { println(it) }

        assertTrue(formattedLines.any { it.contains("[AudioStreamTiming] kind=worker-stream") && it.contains("status=200") })
        assertTrue(formattedLines.any { it.contains("[AudioStreamTiming] kind=stream-probe") && it.contains("status=206") })
        assertTrue(formattedLines.any { it.contains("[AudioStreamTiming] kind=innertube-player") && it.contains("status=200") })
        assertTrue(formattedLines.any { it.contains("[AudioStreamTiming] kind=saavn-search") && it.contains("status=200") })
        assertTrue(formattedLines.any { it.contains("[AudioStreamTiming] kind=saavn-auth-token") && it.contains("status=200") })
        assertTrue(formattedLines.any { it.contains("[AudioStreamFetch] videoId=dQw4w9WgXcQ cacheHit=false") })
        assertTrue(formattedLines.any { it.contains("[AudioStreamFetch] videoId=dQw4w9WgXcQ cacheHit=true") })
        assertTrue(formattedLines.any { it.contains("[AudioStreamFetch] videoId=9bZkp7q19f0 cacheHit=false") })

        // Verify sensitive query tokens are never logged and non-stream endpoints are excluded
        assertFalse(formattedLines.any { it.contains("token=secret123") || it.contains("sig=hidden") })
        assertFalse(formattedLines.any { it.contains("/youtubei/v1/next") })

        val timingRegex = Regex("responseTimeMs=(\\d+\\.\\d+)")
        val measuredDurations = formattedLines.mapNotNull { line ->
            timingRegex.find(line)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        }
        assertTrue(measuredDurations.isNotEmpty())
        assertTrue(measuredDurations.all { it >= 0.0 })
    }

    @Test
    fun streamApiTimingInterceptor_logsTimeoutErrorsWithElapsedDuration() {
        val capturedLogs = mutableListOf<CapturedLog>()
        val timeoutClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Thread.sleep(15)
                throw SocketTimeoutException("Simulated timeout for ${chain.request().url.encodedPath}")
            }
            .build()

        val api = MusicApiClient(
            httpClient = timeoutClient,
            apiBaseUrl = "https://worker.sdmusic.example",
            streamLogSink = { level, tag, msg ->
                capturedLogs.add(CapturedLog(level, tag, msg))
            }
        )

        runBlocking {
            runCatching { api.getAudioStreamsForVideo("dQw4w9WgXcQ") }
        }

        val lines = capturedLogs.map { it.formatted() }
        lines.forEach { println(it) }
        assertTrue(
            lines.any {
                it.startsWith("W/SdMusicStream: [AudioStreamTiming]") &&
                    it.contains("status=ERROR") &&
                    it.contains("error=SocketTimeoutException") &&
                    it.contains("responseTimeMs=")
            }
        )
    }

    @Test
    fun apiClient_configuresExtended30SecondTimeoutsForStreamFetching() {
        val defaultClient = MusicApiClient()
        assertEquals(30_000, defaultClient.configuredConnectTimeoutMillis)
        assertEquals(30_000, defaultClient.configuredReadTimeoutMillis)
        assertEquals(30_000, defaultClient.configuredWriteTimeoutMillis)
    }
}
