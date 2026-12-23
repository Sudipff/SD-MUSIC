package com.sdmusic.app

import com.sdmusic.app.data.youtube.YouTubeApiException
import com.sdmusic.app.data.youtube.YouTubeLibraryRepository
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class YouTubeLibraryRepositoryTest {

    @Test
    fun parsePlaylistsResponse_readsMetadataBestThumbnailAndCount() {
        val json = JSONObject(
            """
            {
              "items": [
                {
                  "id": "PL_ONE",
                  "snippet": {
                    "title": "Evening Vibes",
                    "thumbnails": {
                      "default": { "url": "https://img/default.jpg" },
                      "medium": { "url": "https://img/medium.jpg" },
                      "high": { "url": "https://img/high.jpg" }
                    }
                  },
                  "contentDetails": { "itemCount": 14 }
                },
                {
                  "id": "PL_TWO",
                  "snippet": {
                    "title": "",
                    "thumbnails": {
                      "medium": { "url": "https://img/med2.jpg" }
                    }
                  },
                  "contentDetails": { "itemCount": -3 }
                },
                {
                  "id": "",
                  "snippet": { "title": "Should Skip" }
                }
              ]
            }
            """.trimIndent()
        )

        val playlists = YouTubeLibraryRepository.parsePlaylistsResponse(json)
        assertEquals(2, playlists.size)

        assertEquals("PL_ONE", playlists[0].id)
        assertEquals("Evening Vibes", playlists[0].title)
        assertEquals("https://img/high.jpg", playlists[0].thumbnail)
        assertEquals(14, playlists[0].itemCount)

        assertEquals("PL_TWO", playlists[1].id)
        assertEquals("Untitled Playlist", playlists[1].title)
        assertEquals("https://img/med2.jpg", playlists[1].thumbnail)
        assertEquals(0, playlists[1].itemCount)
    }

    @Test
    fun parsePlaylistItemsResponse_skipsDeletedPrivateStripsTopicAndFallsBackVideoId() {
        val json = JSONObject(
            """
            {
              "items": [
                {
                  "snippet": {
                    "title": "Deleted video",
                    "resourceId": { "videoId": "del123" }
                  }
                },
                {
                  "snippet": {
                    "title": "Private video",
                    "resourceId": { "videoId": "priv123" }
                  }
                },
                {
                  "snippet": {
                    "title": "Ocean Eyes",
                    "videoOwnerChannelTitle": "Billie Eilish - Topic",
                    "thumbnails": { "high": { "url": "https://img/ocean.jpg" } },
                    "resourceId": { "videoId": "vid_fallback" }
                  }
                },
                {
                  "snippet": {
                    "title": "Monsoon Drive",
                    "channelTitle": "Arijit Singh - topic",
                    "thumbnails": { "default": { "url": "https://img/monsoon.jpg" } }
                  },
                  "contentDetails": { "videoId": "vid_primary" }
                }
              ]
            }
            """.trimIndent()
        )

        val tracks = YouTubeLibraryRepository.parsePlaylistItemsResponse(json)
        assertEquals(2, tracks.size)

        assertEquals("vid_fallback", tracks[0].videoId)
        assertEquals("Ocean Eyes", tracks[0].title)
        assertEquals("Billie Eilish", tracks[0].artist)
        assertEquals("https://img/ocean.jpg", tracks[0].thumbnail)

        assertEquals("vid_primary", tracks[1].videoId)
        assertEquals("Monsoon Drive", tracks[1].title)
        assertEquals("Arijit Singh", tracks[1].artist)
        assertEquals("https://img/monsoon.jpg", tracks[1].thumbnail)
    }

    @Test
    fun parseLikedVideosResponse_andIsoDurationParsing() {
        assertEquals(225, YouTubeLibraryRepository.parseIso8601DurationSeconds("PT3M45S"))
        assertEquals(3723, YouTubeLibraryRepository.parseIso8601DurationSeconds("PT1H2M3S"))
        assertEquals(45, YouTubeLibraryRepository.parseIso8601DurationSeconds("PT45S"))
        assertNull(YouTubeLibraryRepository.parseIso8601DurationSeconds("PT0S"))
        assertNull(YouTubeLibraryRepository.parseIso8601DurationSeconds("INVALID"))

        val json = JSONObject(
            """
            {
              "items": [
                {
                  "id": "like1",
                  "snippet": {
                    "title": "Midnight Rain",
                    "channelTitle": "Taylor Swift - Topic",
                    "thumbnails": { "high": { "url": "https://img/like1.jpg" } }
                  },
                  "contentDetails": { "duration": "PT3M45S" }
                },
                {
                  "id": "like2",
                  "snippet": {
                    "title": "Full Live Set",
                    "channelTitle": "Ambient Lab"
                  },
                  "contentDetails": { "duration": "PT1H2M3S" }
                }
              ]
            }
            """.trimIndent()
        )

        val tracks = YouTubeLibraryRepository.parseLikedVideosResponse(json)
        assertEquals(2, tracks.size)

        assertEquals("like1", tracks[0].videoId)
        assertEquals("Taylor Swift", tracks[0].artist)
        assertEquals(225, tracks[0].durationSeconds)
        assertEquals("3:45", tracks[0].duration)

        assertEquals("like2", tracks[1].videoId)
        assertEquals("Ambient Lab", tracks[1].artist)
        assertEquals(3723, tracks[1].durationSeconds)
        assertEquals("1:02:03", tracks[1].duration)
    }

    @Test
    fun fetchMyPlaylists_mapsHttp401And403ToYouTubeApiException() = runBlocking {
        val repo401 = YouTubeLibraryRepository(httpClientReturning(401, """{"error":"unauth"}"""))
        try {
            repo401.fetchMyPlaylists("expired_token")
            fail("Expected YouTubeApiException for HTTP 401")
        } catch (e: YouTubeApiException) {
            assertEquals(401, e.statusCode)
            assertTrue(e.message.orEmpty().contains("expired", ignoreCase = true))
        }

        val repo403 = YouTubeLibraryRepository(httpClientReturning(403, """{"error":"forbidden"}"""))
        try {
            repo403.fetchMyPlaylists("limited_token")
            fail("Expected YouTubeApiException for HTTP 403")
        } catch (e: YouTubeApiException) {
            assertEquals(403, e.statusCode)
            assertTrue(e.message.orEmpty().contains("access denied", ignoreCase = true))
        }
    }

    private fun httpClientReturning(code: Int, body: String): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                assertEquals("Bearer ${chain.request().header("Authorization")?.removePrefix("Bearer ")}", chain.request().header("Authorization"))
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("Mock")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
    }
}
