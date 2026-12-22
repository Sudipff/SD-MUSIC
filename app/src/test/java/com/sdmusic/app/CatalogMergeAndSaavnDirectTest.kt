package com.sdmusic.app

import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.ui.viewmodel.MusicViewModel.Companion.mergeCatalogIntoSearchResults
import com.sdmusic.app.ui.viewmodel.MusicViewModel.Companion.toCatalogSearchItem
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogMergeAndSaavnDirectTest {

    @Test
    fun isValidVideoId_acceptsSaavnIdsAndRejectsMalformedOnes() {
        assertTrue(MusicApiClient.isValidVideoId("sv_abc123XY"))
        assertTrue(MusicApiClient.isValidVideoId("sv_a1B2"))
        assertTrue(MusicApiClient.isValidVideoId("sv_track_id_12345678"))
        assertTrue(MusicApiClient.isValidVideoId("dQw4w9WgXcQ"))
        assertFalse(MusicApiClient.isValidVideoId("sv_12"))
        assertFalse(MusicApiClient.isValidVideoId("sv_bad id!"))
        assertFalse(MusicApiClient.isValidVideoId(""))
    }

    @Test
    fun getAudioStreamsForVideo_resolvesSaavnIdDirectlyWithoutCallingYouTube() = runBlocking {
        val youtubeHits = AtomicInteger(0)
        val detailsHits = AtomicInteger(0)
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            when {
                url.contains("youtubei/v1/") -> {
                    youtubeHits.incrementAndGet()
                    jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                }
                url.contains("__call=song.getDetails") -> {
                    detailsHits.incrementAndGet()
                    jsonResponse(
                        req,
                        """
                        {
                          "songs": [
                            {
                              "id": "abc123XY",
                              "title": "Kesariya",
                              "image": "https://c.saavncdn.com/123/art-150x150.jpg",
                              "more_info": {
                                "encrypted_media_url": "ENC_DIRECT_1",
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
                url.contains("__call=song.generateAuthToken") -> {
                    val kbps = req.url.queryParameter("bitrate") ?: "320"
                    jsonResponse(
                        req,
                        """{"auth_url":"https://web.saavncdn.com/audio/direct_${kbps}.mp4?token=ok"}"""
                    )
                }
                url.contains("web.saavncdn.com") -> statusResponse(req, 403)
                url.contains("aac.saavncdn.com") -> statusResponse(req, 206, "audio/mp4")
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val result = api.getAudioStreamsForVideo("sv_abc123XY", hintTitle = "Kesariya", hintArtist = "Arijit Singh")
        assertEquals(1, detailsHits.get())
        assertEquals(0, youtubeHits.get())
        assertEquals("sv_abc123XY", result.videoId)
        assertEquals(StreamSourceType.SAAVN, result.source)
        assertTrue(result.isFullTrack)
        assertTrue(result.bestAudioUrl.startsWith("https://aac.saavncdn.com/"))
        assertEquals(268, result.durationSeconds)
        assertEquals("Arijit Singh", result.artist)
        assertTrue(result.thumbnail.contains("500x500"))
    }

    @Test
    fun getAudioStreamsForVideo_saavnIdFallsBackToSearchWhenDetailsMissing() = runBlocking {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            when {
                url.contains("__call=song.getDetails") -> jsonResponse(req, """{"songs":[]}""")
                url.contains("__call=search.getResults") -> jsonResponse(
                    req,
                    """
                    {
                      "results": [
                        {
                          "id": "fallback99",
                          "title": "Tum Hi Ho",
                          "subtitle": "Arijit Singh",
                          "more_info": {
                            "encrypted_media_url": "ENC_FALLBACK",
                            "duration": "262",
                            "artistMap": {
                              "primary_artists": [{"name": "Arijit Singh"}]
                            }
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
                url.contains("__call=song.generateAuthToken") -> jsonResponse(
                    req,
                    """{"auth_url":"https://aac.saavncdn.com/audio/fallback.mp4?token=ok"}"""
                )
                url.contains("aac.saavncdn.com") -> statusResponse(req, 206, "audio/mp4")
                url.contains("youtubei/v1/") -> jsonResponse(req, """{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}""")
                else -> jsonResponse(req, "{}")
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val result = api.getAudioStreamsForVideo(
            videoId = "sv_missing01",
            hintTitle = "Tum Hi Ho",
            hintArtist = "Arijit Singh",
            hintDurationSec = 262
        )
        assertEquals(StreamSourceType.SAAVN, result.source)
        assertTrue(result.bestAudioUrl.contains("aac.saavncdn.com"))
    }

    @Test
    fun catalogSearchItemConversion_andHomeFilter_enforceCapAndKidsBlock() {
        val normal = MusicApiClient.GaanaSongMatch(
            trackId = "sv_song001",
            seokey = "song001",
            title = "Kesariya",
            artists = "Arijit Singh",
            album = "Brahmastra",
            artworkUrl = "https://c.saavncdn.com/1/art-500x500.jpg",
            durationSeconds = 268
        ).toCatalogSearchItem()
        assertEquals("sv_song001", normal.videoId)
        assertEquals("4:28", normal.duration)
        assertTrue(MusicApiClient.isAllowedOnHomeFeed(normal))

        val tooLong = MusicApiClient.GaanaSongMatch(
            trackId = "sv_long001",
            seokey = "long001",
            title = "Extended Classical Piece",
            artists = "Artist",
            durationSeconds = 600
        ).toCatalogSearchItem()
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(tooLong))

        val kids = MusicApiClient.GaanaSongMatch(
            trackId = "sv_kids001",
            seokey = "kids001",
            title = "Baby Shark Dance Nursery Rhyme",
            artists = "Kids TV",
            durationSeconds = 135
        ).toCatalogSearchItem()
        assertFalse(MusicApiClient.isAllowedOnHomeFeed(kids))
    }

    @Test
    fun mergeCatalogIntoSearchResults_dedupesTitleArtistAndSkipsHiddenIds() {
        val primary = listOf(
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "dQw4w9WgXcQ",
                title = "Kesariya",
                subtitle = "Arijit Singh",
                artists = listOf(MusicArtistRef("Arijit Singh"))
            )
        )
        val catalog = listOf(
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "sv_dup1234",
                title = "Kesariya",
                subtitle = "Arijit Singh, Pritam",
                artists = listOf(MusicArtistRef("Arijit Singh, Pritam"))
            ),
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "sv_hidden1",
                title = "Hidden Track",
                subtitle = "Someone",
                artists = listOf(MusicArtistRef("Someone"))
            ),
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "sv_fresh01",
                title = "Apna Bana Le",
                subtitle = "Arijit Singh",
                artists = listOf(MusicArtistRef("Arijit Singh"))
            )
        )

        val merged = mergeCatalogIntoSearchResults(primary, catalog, hiddenIds = setOf("sv_hidden1"))
        assertEquals(listOf("dQw4w9WgXcQ", "sv_fresh01"), merged.map { it.videoId })
    }

    private fun jsonResponse(request: okhttp3.Request, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun statusResponse(
        request: okhttp3.Request,
        code: Int,
        contentType: String = "application/octet-stream"
    ): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "Partial Content" else "Error")
            .body(ByteArray(0).toResponseBody(contentType.toMediaType()))
            .build()
}
