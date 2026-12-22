package com.sdmusic.app

import com.sdmusic.app.data.model.MusicAudioStreamOption
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.player.MusicPlayerController
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FastStartOptimizationsTest {

    @Test
    fun deadWorker404_entersCooldownAndSkipsOnNextSong() = runBlocking {
        val workerHits = AtomicInteger(0)
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            when {
                url.contains("dead-worker.example") -> {
                    workerHits.incrementAndGet()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("error code: 1042".toResponseBody("text/plain".toMediaType()))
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
            apiBaseUrl = "https://dead-worker.example"
        )

        runCatching { api.getAudioStreamsForVideo("songFast001") }
        assertEquals(1, workerHits.get())

        runCatching { api.getAudioStreamsForVideo("songFast002") }
        assertEquals("Dead worker must be skipped during cooldown", 1, workerHits.get())
    }

    @Test
    fun blockedWebSaavnHost_isRememberedAndSkippedOnNextSong_andUsesThreeBitrates() = runBlocking {
        val webProbes = AtomicInteger(0)
        val requestedBitrates = CopyOnWriteArrayList<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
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
                              "title": "Fast Track",
                              "subtitle": "Arijit Singh",
                              "more_info": {
                                "encrypted_media_url": "ENC_FAST",
                                "duration": "220",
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
                    val br = req.url.queryParameter("bitrate").orEmpty()
                    requestedBitrates.add(br)
                    jsonResponse(
                        req,
                        """{"auth_url":"https://web.saavncdn.com/111/fast_${br}.mp4?Expires=999"}"""
                    )
                }
                host == "web.saavncdn.com" -> {
                    webProbes.incrementAndGet()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("Forbidden".toResponseBody("text/plain".toMediaType()))
                        .build()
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
                req.url.toString().contains("youtubei/v1/player") -> {
                    jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val first = api.getAudioStreamsForVideo("saavnFast01", "Fast Track", "Arijit Singh", hintDurationSec = 220)
        assertEquals(StreamSourceType.SAAVN, first.source)
        assertEquals(1, webProbes.get())
        assertTrue(first.bestAudioUrl.contains("aac.saavncdn.com"))
        assertEquals(setOf("320", "160", "96"), requestedBitrates.toSet())

        val second = api.getAudioStreamsForVideo("saavnFast02", "Fast Track", "Arijit Singh", hintDurationSec = 220)
        assertEquals(StreamSourceType.SAAVN, second.source)
        assertEquals("Blocked web.saavncdn.com host must not be probed again during cooldown", 1, webProbes.get())
    }

    @Test
    fun pickFastStartStreamIndex_prefers160kOr96kWhenConstrained() {
        val streams = listOf(
            MusicAudioStreamOption("https://aac.saavncdn.com/a_320.mp4", "audio/mp4", 320_000, "High (320k)", StreamSourceType.SAAVN),
            MusicAudioStreamOption("https://aac.saavncdn.com/a_160.mp4", "audio/mp4", 160_000, "Standard (160k)", StreamSourceType.SAAVN),
            MusicAudioStreamOption("https://aac.saavncdn.com/a_96.mp4", "audio/mp4", 96_000, "Economy (96k)", StreamSourceType.SAAVN)
        )
        assertEquals(0, MusicPlayerController.pickFastStartStreamIndex(streams, preferLowerBitrate = false))
        assertEquals(1, MusicPlayerController.pickFastStartStreamIndex(streams, preferLowerBitrate = true))

        val only96And320 = listOf(streams[0], streams[2])
        assertEquals(1, MusicPlayerController.pickFastStartStreamIndex(only96And320, preferLowerBitrate = true))
    }

    private fun jsonResponse(req: okhttp3.Request, body: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
}
