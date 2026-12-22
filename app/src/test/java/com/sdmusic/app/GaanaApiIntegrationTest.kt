package com.sdmusic.app

import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.network.MusicApiClient
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GaanaApiIntegrationTest {

    private fun jsonResponse(req: Request, body: String, code: Int = 200): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error $code")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    @Test
    fun searchAndResolveGaanaSong_resolvesTrackIdFromSeokeyAndPrefersHlsManifestOverSegment() = runBlocking {
        val expectedHls = "https://vodhlsgaana-ebw.akamaized.net/hls/29797868/index.m3u8"
        val segmentZero = "https://vodhlsgaana-ebw.akamaized.net/hls/29797868/segment-0.m4s"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath
            when {
                path == "/api/search" -> jsonResponse(
                    req,
                    """
                    {
                      "success": true,
                      "data": {
                        "songs": [
                          {
                            "seokey": "eena-meena-deeka-18",
                            "title": "Eena Meena Deeka",
                            "artists": "Asha Bhosle",
                            "album": "Aasha",
                            "duration": 210,
                            "artworkUrl": "https://a10.gaanacdn.com/images/albums/18/crop_480x480.jpg",
                            "song_url": "https://gaana.com/song/eena-meena-deeka-18"
                          }
                        ]
                      }
                    }
                    """.trimIndent()
                )
                path == "/api/songs/eena-meena-deeka-18" -> jsonResponse(
                    req,
                    """
                    {
                      "success": true,
                      "data": {
                        "track_id": "29797868",
                        "seokey": "eena-meena-deeka-18",
                        "title": "Eena Meena Deeka"
                      }
                    }
                    """.trimIndent()
                )
                path == "/api/stream/29797868" -> jsonResponse(
                    req,
                    """
                    {
                      "quality": "high",
                      "bitRate": "128",
                      "hlsUrl": "$expectedHls",
                      "url": "$segmentZero",
                      "durationMs": 210000,
                      "format": "m4s"
                    }
                    """.trimIndent()
                )
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "",
            gaanaApiBaseUrl = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        )

        val resolved = api.searchAndResolveGaanaSong(query = "Eena Meena Deeka", hintArtist = "Asha Bhosle")
        assertNotNull(resolved)
        assertEquals("29797868", resolved!!.videoId)
        assertEquals(StreamSourceType.GAANA, resolved.source)
        assertEquals(expectedHls, resolved.bestAudioUrl)
        assertEquals("application/x-mpegURL", resolved.streams.first().mimeType)
        assertEquals(128_000, resolved.streams.first().bitrate)
    }

    @Test
    fun getAudioStreamsForVideo_fallsBackToGaanaHlsWhenYoutubeAndSaavnAndAudiusFail() = runBlocking {
        val expectedHls = "https://vodhlsgaana-ebw.akamaized.net/hls/55443322/index.m3u8"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val path = req.url.encodedPath
            when {
                host.contains("gaana-api.sudipdebnathgff1.workers.dev") && path == "/api/search" -> jsonResponse(
                    req,
                    """{"success":true,"data":{"songs":[]}}"""
                )
                host.contains("gaana-api.sudipdebnathgff1.workers.dev") && path == "/api/search/songs" -> jsonResponse(
                    req,
                    """
                    {
                      "success": true,
                      "data": {
                        "songs": [
                          {
                            "track_id": "55443322",
                            "seokey": "gaana-fallback-song",
                            "title": "Gaana Fallback Song",
                            "artists": "Test Singer",
                            "duration": 225
                          }
                        ]
                      }
                    }
                    """.trimIndent()
                )
                host.contains("gaana-api.sudipdebnathgff1.workers.dev") && path == "/api/stream/55443322" -> jsonResponse(
                    req,
                    """
                    {
                      "success": true,
                      "data": {
                        "quality": "high",
                        "bitRate": "128",
                        "hlsUrl": "$expectedHls",
                        "format": "m4s"
                      }
                    }
                    """.trimIndent()
                )
                host == "vodhlsgaana-ebw.akamaized.net" -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("#EXTM3U\n#EXT-X-VERSION:3\n".toResponseBody("application/x-mpegURL".toMediaType()))
                    .build()
                host.contains("jiosaavn.com") -> jsonResponse(req, """{"results":[]}""")
                host.contains("audius.co") -> jsonResponse(req, """{"data":[]}""")
                path.endsWith("/youtubei/v1/player") -> jsonResponse(
                    req,
                    """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}"""
                )
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "",
            gaanaApiBaseUrl = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        )

        val result = api.getAudioStreamsForVideo(
            videoId = "gaanaTest01",
            hintTitle = "Gaana Fallback Song",
            hintArtist = "Test Singer",
            hintDurationSec = 225
        )
        assertEquals(StreamSourceType.GAANA, result.source)
        assertEquals(expectedHls, result.bestAudioUrl)
    }

    @Test
    fun gaanaApi_handlesWafHtmlErrorAndStreamFailureGracefully() = runBlocking {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath
            when {
                path == "/api/search/songs" || path == "/api/search" -> jsonResponse(
                    req,
                    """{"error":"Unexpected token '<', \"<HTML><HEA\"... is not valid JSON"}"""
                )
                path.startsWith("/api/stream/") -> jsonResponse(
                    req,
                    """{"error":"Failed to get stream URL"}"""
                )
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "",
            gaanaApiBaseUrl = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        )

        assertTrue(api.searchGaanaSongs("Kesariya").isEmpty())
        assertTrue(api.getGaanaStreamOptions("29797868").isEmpty())
        assertNull(api.searchAndResolveGaanaSong("Kesariya"))
    }

    @Test
    fun gaanaHealthAndNewReleases_parseLiveTracksAndSkipAlbums() = runBlocking {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath
            when {
                path == "/api/health" -> jsonResponse(
                    req,
                    """{"success":true,"data":{"status":"ok"}}"""
                )
                path == "/api/new-releases" -> jsonResponse(
                    req,
                    """
                    {
                      "success": true,
                      "data": [
                        {
                          "type": "album",
                          "entity_id": "13923727",
                          "seokey": "some-album",
                          "title": "Some Album"
                        },
                        {
                          "type": "track",
                          "entity_id": "83887430",
                          "seokey": "live-hindi-track",
                          "title": "Live Hindi Track",
                          "artists": "Arijit Singh",
                          "language": "Hindi",
                          "duration": 240,
                          "artworkUrl": "https://a10.gaanacdn.com/images/albums/30/crop_480x480.jpg"
                        }
                      ]
                    }
                    """.trimIndent()
                )
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "",
            gaanaApiBaseUrl = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        )

        val health = api.checkGaanaHealth()
        assertTrue(health.ok)
        assertTrue(health.message.contains("200"))

        val tracks = api.getGaanaNewReleaseTracks("hindi", page = 0)
        assertEquals(1, tracks.size)
        assertEquals("83887430", tracks.first().trackId)
        assertEquals("live-hindi-track", tracks.first().seokey)
        assertEquals("Live Hindi Track", tracks.first().title)
        assertEquals("Arijit Singh", tracks.first().artists)
        assertEquals("Hindi", tracks.first().language)
    }

    @Test
    fun gaanaDetailedSearchAndPlaybackDiagnostics_surfaceWafAndStreamErrorsAndResolveGnId() = runBlocking {
        val expectedHls = "https://vodhlsgaana-ebw.akamaized.net/hls/55443322/index.m3u8"
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath
            when {
                path == "/api/search/songs" || path == "/api/search" -> jsonResponse(
                    req,
                    """{"error":"Unexpected token '<', \"<HTML><HEA\"... is not valid JSON"}""",
                    code = 500
                )
                path == "/api/stream/83887430" -> jsonResponse(
                    req,
                    """{"error":"Failed to get stream URL"}""",
                    code = 404
                )
                path == "/api/stream/55443322" -> jsonResponse(
                    req,
                    """
                    {
                      "quality": "high",
                      "bitRate": "128",
                      "hlsUrl": "$expectedHls",
                      "format": "m4s"
                    }
                    """.trimIndent()
                )
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "",
            gaanaApiBaseUrl = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        )

        val searchResult = api.searchGaanaSongsDetailed("Kesariya")
        assertTrue(searchResult.tracks.isEmpty())
        assertNotNull(searchResult.errorMessage)
        assertTrue(searchResult.errorMessage!!.contains("WAF"))

        val failedStream = api.resolveGaanaTrackForPlayback(
            MusicApiClient.GaanaSongMatch(
                trackId = "83887430",
                seokey = "live-hindi-track",
                title = "Live Hindi Track",
                artists = "Arijit Singh"
            )
        )
        assertTrue(failedStream.options.isEmpty())
        assertEquals("83887430", failedStream.trackId)
        assertNotNull(failedStream.errorMessage)
        assertTrue(failedStream.errorMessage!!.contains("Failed to get stream URL"))

        val directGn = api.getAudioStreamsForVideo(
            videoId = "gn_55443322",
            hintTitle = "Gaana Track",
            hintArtist = "Singer"
        )
        assertEquals(StreamSourceType.GAANA, directGn.source)
        assertEquals(expectedHls, directGn.bestAudioUrl)
    }

    @Test
    fun playableFallback_parsesSaavnTracksAndPlaysAacInsteadOfBlockedWeb() = runBlocking {
        val blockedWeb = "https://web.saavncdn.com/123/kesariya_320.mp4?Expires=999999&Signature=dead"
        val workingAac = "https://aac.saavncdn.com/123/kesariya_320.mp4"
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val call = req.url.queryParameter("__call")
            when {
                host.contains("jiosaavn.com") && call == "search.getResults" -> jsonResponse(
                    req,
                    """
                    {
                      "results": [
                        {
                          "id": "KGfDrbWe",
                          "title": "Kesariya",
                          "subtitle": "Arijit Singh",
                          "language": "hindi",
                          "image": "https://c.saavncdn.com/423/kesariya-150x150.jpg",
                          "perma_url": "https://www.jiosaavn.com/song/kesariya/xyz",
                          "more_info": {
                            "encrypted_media_url": "dummy_enc_url",
                            "duration": "268",
                            "album": "Brahmastra",
                            "artistMap": {
                              "primary_artists": [{"name": "Arijit Singh"}]
                            }
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
                host.contains("jiosaavn.com") && call == "song.generateAuthToken" -> jsonResponse(
                    req,
                    """{"status":"success","auth_url":"$blockedWeb"}"""
                )
                host == "web.saavncdn.com" -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
                host == "aac.saavncdn.com" -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .body(ByteArray(32).toResponseBody("audio/mp4".toMediaType()))
                    .build()
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "",
            gaanaApiBaseUrl = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        )

        val tracks = api.searchPlayableFallbackTracks("Kesariya", limit = 5, page = 2)
        assertEquals(1, tracks.size)
        assertEquals("sv_KGfDrbWe", tracks.first().trackId)
        assertEquals("Kesariya", tracks.first().title)
        assertTrue(tracks.first().artworkUrl.contains("500x500"))

        val stream = api.resolveDirectPlayableFallback(
            title = "Kesariya",
            artist = "Arijit Singh",
            durationSeconds = 268
        )
        assertNotNull(stream)
        assertEquals(StreamSourceType.SAAVN, stream!!.source)
        assertEquals(workingAac, stream.bestAudioUrl)
    }

    @Test
    fun searchPlayableFallbackTracks_sendsRequestedPageParameter() = runBlocking {
        var requestedPage: String? = null
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            if (req.url.host.contains("jiosaavn.com")) {
                requestedPage = req.url.queryParameter("p")
                jsonResponse(req, """{"results":[]}""")
            } else {
                jsonResponse(req, "{}")
            }
        }
        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "",
            gaanaApiBaseUrl = "https://gaana-api.sudipdebnathgff1.workers.dev/api"
        )
        api.searchPlayableFallbackTracks("latest hindi songs", limit = 20, page = 3)
        assertEquals("3", requestedPage)
    }
}
