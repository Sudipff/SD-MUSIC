package com.sdmusic.app

import com.sdmusic.app.data.model.StreamSourceType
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LongAudioPlaybackReliabilityTest {

    private fun jsonResponse(req: okhttp3.Request, body: String, code: Int = 200): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    @Test
    fun longAudio_proxyOnlyWorkerDoesNotCancelDirectInnertube_andDirectWinsWithProxyTrailingFallback() = runBlocking {
        val directUrl = "https://rr5---sn.googlevideo.com/videoplayback?id=long35m&c=ANDROID"
        val workerProxyPath = "/api/proxy?url=https%3A%2F%2Fpiped.example%2Fvideoplayback%3Fid%3Dlong35m"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath.lowercase()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                path.endsWith("/api/stream") -> {
                    val workerBody = JSONObject().apply {
                        put("title", "35 Min Podcast Episode")
                        put("artist", "Podcast Host")
                        put("duration", 2100)
                        put(
                            "streams",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("url", workerProxyPath)
                                    put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                    put("bitrate", 128_000)
                                }
                            )
                        )
                    }.toString()
                    jsonResponse(req, workerBody)
                }
                path.endsWith("/youtubei/v1/player") -> {
                    if (clientName == "3") {
                        // Slightly slower than Worker so Worker emits WorkerSoftFallback first
                        Thread.sleep(150)
                        val ytBody = JSONObject().apply {
                            put("playabilityStatus", JSONObject().put("status", "OK"))
                            put(
                                "videoDetails",
                                JSONObject().apply {
                                    put("title", "35 Min Podcast Episode")
                                    put("author", "Podcast Host")
                                    put("lengthSeconds", "2100")
                                }
                            )
                            put(
                                "streamingData",
                                JSONObject().put(
                                    "adaptiveFormats",
                                    JSONArray().put(
                                        JSONObject().apply {
                                            put("itag", 140)
                                            put("url", directUrl)
                                            put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                            put("bitrate", 128_000)
                                        }
                                    )
                                )
                            )
                        }.toString()
                        jsonResponse(req, ytBody)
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
                        .body(byteArrayOf(0x01, 0x02, 0x03).toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "https://worker.sdmusic.example"
        )

        val result = api.getAudioStreamsForVideo(
            videoId = "long35mTrack1",
            hintTitle = "35 Min Podcast Episode",
            hintArtist = "Podcast Host",
            hintDurationSec = 2100
        )

        assertEquals(directUrl, result.bestAudioUrl)
        assertTrue(
            "Expected direct Innertube stream to outrank worker /api/proxy while keeping proxy as fallback",
            result.streams.any { it.url == "https://worker.sdmusic.example$workerProxyPath" }
        )
    }

    @Test
    fun longAudio_blockedTopProgressiveStreamsStillResolveHlsManifestFallback() = runBlocking {
        val blockedUrl1 = "https://rr1---blocked.googlevideo.com/videoplayback?id=blocked1"
        val blockedUrl2 = "https://rr1---blocked.googlevideo.com/videoplayback?id=blocked2"
        val hlsManifestUrl = "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/999999/id/long40m.m3u8"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath.lowercase()
            val urlStr = req.url.toString()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                path.endsWith("/youtubei/v1/player") -> {
                    if (clientName == "5" || clientName == "3") {
                        val body = JSONObject().apply {
                            put("playabilityStatus", JSONObject().put("status", "OK"))
                            put(
                                "videoDetails",
                                JSONObject().apply {
                                    put("title", "40 Min Jukebox")
                                    put("author", "Audio Channel")
                                    put("lengthSeconds", "2400")
                                }
                            )
                            put(
                                "streamingData",
                                JSONObject().apply {
                                    put("hlsManifestUrl", hlsManifestUrl)
                                    put(
                                        "adaptiveFormats",
                                        JSONArray()
                                            .put(JSONObject().apply {
                                                put("itag", 140)
                                                put("url", blockedUrl1)
                                                put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                                put("bitrate", 128_000)
                                            })
                                            .put(JSONObject().apply {
                                                put("itag", 139)
                                                put("url", blockedUrl2)
                                                put("mimeType", "audio/mp4; codecs=\"mp4a.40.5\"")
                                                put("bitrate", 48_000)
                                            })
                                    )
                                }
                            )
                        }.toString()
                        jsonResponse(req, body)
                    } else {
                        jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                    }
                }
                urlStr == blockedUrl1 || urlStr == blockedUrl2 -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(403)
                        .message("Forbidden")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
                urlStr == hlsManifestUrl -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("#EXTM3U\n#EXT-X-VERSION:3\n".toResponseBody("application/x-mpegURL".toMediaType()))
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
            videoId = "long40mHls001",
            hintTitle = "40 Min Jukebox",
            hintArtist = "Audio Channel",
            hintDurationSec = 2400
        )

        assertTrue("Expected HLS manifest fallback when top 2 progressive URLs return 403", result.streams.any { it.url == hlsManifestUrl })
        assertEquals(hlsManifestUrl, result.bestAudioUrl)
    }

    @Test
    fun longAudio_smartRetryExcludingYoutubeSourceStillAllowsFreshDirectInnertubeFallback() = runBlocking {
        val staleFailedUrl = "https://worker.sdmusic.example/api/proxy?url=old403"
        val freshAlternateUrl = "https://rr2---alt.googlevideo.com/videoplayback?id=fresh35m&c=TVHTML5_SIMPLY_EMBEDDED_PLAYER"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val path = req.url.encodedPath.lowercase()
            val clientName = req.header("X-YouTube-Client-Name").orEmpty()

            when {
                host.contains("jiosaavn.com") -> {
                    // Long 35-min track never matches 3-5 min JioSaavn entries
                    jsonResponse(req, """{"results":[]}""")
                }
                path.endsWith("/youtubei/v1/player") -> {
                    if (clientName == "85") {
                        val body = JSONObject().apply {
                            put("playabilityStatus", JSONObject().put("status", "OK"))
                            put(
                                "videoDetails",
                                JSONObject().apply {
                                    put("title", "35 Min Qawwali Live")
                                    put("author", "Live Stage")
                                    put("lengthSeconds", "2120")
                                }
                            )
                            put(
                                "streamingData",
                                JSONObject().put(
                                    "adaptiveFormats",
                                    JSONArray().put(
                                        JSONObject().apply {
                                            put("itag", 140)
                                            put("url", freshAlternateUrl)
                                            put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                            put("bitrate", 128_000)
                                        }
                                    )
                                )
                            )
                        }.toString()
                        jsonResponse(req, body)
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
            apiBaseUrl = "https://worker.sdmusic.example"
        )

        val result = api.getAudioStreamsForVideo(
            videoId = "longRetry0001",
            hintTitle = "35 Min Qawwali Live",
            hintArtist = "Live Stage",
            bypassCache = true,
            hintDurationSec = 2120,
            excludeUrls = setOf(staleFailedUrl),
            excludeSources = setOf(StreamSourceType.YOUTUBE),
            preferAlternateClientOrder = true
        )

        assertEquals(freshAlternateUrl, result.bestAudioUrl)
    }

    @Test
    fun parseDurationToSeconds_parses30To40PlusMinuteAnd100PlusMinuteDurations() {
        assertEquals(2145, MusicApiClient.parseDurationToSeconds("35:45"))
        assertEquals(2400, MusicApiClient.parseDurationToSeconds("40:00"))
        assertEquals(4350, MusicApiClient.parseDurationToSeconds("1:12:30"))
        assertEquals(6320, MusicApiClient.parseDurationToSeconds("105:20"))
    }

    @Test
    fun longAudio_tier3AlternateCompilationFallbackResolves35MinuteMixWhenPrimaryBlocked() = runBlocking {
        val altVideoId = "alt35MinMix1"
        val altStreamUrl = "https://rr7---alt.googlevideo.com/videoplayback?id=mix35m&c=ANDROID"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath.lowercase()
            val bodyBuf = okio.Buffer()
            req.body?.writeTo(bodyBuf)
            val bodyStr = bodyBuf.readUtf8()
            val reqJson = runCatching { JSONObject(bodyStr) }.getOrNull()
            val reqVideoId = reqJson?.optString("videoId", "").orEmpty()

            when {
                path.endsWith("/youtubei/v1/player") && reqVideoId == altVideoId -> {
                    val ytBody = JSONObject().apply {
                        put("playabilityStatus", JSONObject().put("status", "OK"))
                        put(
                            "videoDetails",
                            JSONObject().apply {
                                put("title", "35 Min Nonstop Bollywood Mashup")
                                put("author", "DJ Mixes")
                                put("lengthSeconds", "2115")
                            }
                        )
                        put(
                            "streamingData",
                            JSONObject().put(
                                "adaptiveFormats",
                                JSONArray().put(
                                    JSONObject().apply {
                                        put("itag", 140)
                                        put("url", altStreamUrl)
                                        put("mimeType", "audio/mp4; codecs=\"mp4a.40.2\"")
                                        put("bitrate", 128_000)
                                    }
                                )
                            )
                        )
                    }.toString()
                    jsonResponse(req, ytBody)
                }
                path.endsWith("/youtubei/v1/player") -> {
                    jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                }
                path.endsWith("/youtubei/v1/search") && req.url.host.contains("www.youtube.com") -> {
                    val searchJson = """
                        {
                          "contents": {
                            "twoColumnSearchResultsRenderer": {
                              "primaryContents": {
                                "sectionListRenderer": {
                                  "contents": [
                                    {
                                      "itemSectionRenderer": {
                                        "contents": [
                                          {
                                            "videoRenderer": {
                                              "videoId": "$altVideoId",
                                              "title": {"runs": [{"text": "35 Min Nonstop Bollywood Mashup"}]},
                                              "ownerText": {"runs": [{"text": "DJ Mixes"}]},
                                              "lengthText": {"simpleText": "35:15"}
                                            }
                                          }
                                        ]
                                      }
                                    }
                                  ]
                                }
                              }
                            }
                          }
                        }
                    """.trimIndent()
                    jsonResponse(req, searchJson)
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
            videoId = "orig35Min01",
            hintTitle = "35 Min Nonstop Bollywood Mashup",
            hintArtist = "DJ Mixes",
            hintDurationSec = 2100
        )

        assertEquals(StreamSourceType.YOUTUBE, result.source)
        assertEquals(altStreamUrl, result.bestAudioUrl)
    }

    @Test
    fun longAudio_bufferingWatchdogGrantsExtraWaitCyclesWhenConfiguredForLongTracks() {
        assertTrue(
            com.sdmusic.app.player.MusicPlayerController.shouldDeferBufferingTimeout(
                isOnline = true,
                isPlayWhenReady = true,
                bufferedPositionMs = 0L,
                lastBufferedPositionMs = 0L,
                waitCyclesUsed = 2,
                progressExtensionsUsed = 0,
                maxWaitCycles = 4
            )
        )
    }
}
