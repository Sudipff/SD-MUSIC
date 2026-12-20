package com.sdmusic.app

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaCacheAndTimeoutTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaCacheProvider.releaseForTest()
        File(context.cacheDir, "sd_media_cache").deleteRecursively()
    }

    @After
    fun tearDown() {
        MediaCacheProvider.releaseForTest()
        File(context.cacheDir, "sd_media_cache").deleteRecursively()
    }

    @Test
    fun mediaCacheProvider_reusesSingletonCacheAndServesCachedMediaWithoutSecondNetworkCall() = runBlocking {
        val cacheA = MediaCacheProvider.getCache(context)
        val cacheB = MediaCacheProvider.getCache(context)
        assertSame(cacheA, cacheB)

        val payload = ByteArray(16 * 1024) { idx -> (idx % 251).toByte() }
        val streamHits = AtomicInteger(0)
        val streamUrl = "https://rr1---sn-cache.googlevideo.com/videoplayback?id=cache01&c=IOS"

        val mockInterceptor = Interceptor { chain ->
            val req = chain.request()
            val host = req.url.host.lowercase()
            val path = req.url.encodedPath
            when {
                path.endsWith("/youtubei/v1/player") -> {
                    val json = JSONObject().apply {
                        put("playabilityStatus", JSONObject().put("status", "OK"))
                        put(
                            "videoDetails",
                            JSONObject().apply {
                                put("title", "Cached Song")
                                put("author", "Cache Artist")
                                put("lengthSeconds", "180")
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
                                        put("mimeType", "audio/mp4")
                                        put("bitrate", 128000)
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
                        .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                }
                host.contains("googlevideo.com") && req.header("Range") == "bytes=0-1023" -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .body(payload.copyOfRange(0, 1024).toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                host.contains("googlevideo.com") -> {
                    streamHits.incrementAndGet()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(206)
                        .message("Partial Content")
                        .header("Content-Range", "bytes 0-${payload.size - 1}/${payload.size}")
                        .body(payload.toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                else -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("{}".toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                }
            }
        }

        val baseClient = OkHttpClient.Builder()
            .addInterceptor(mockInterceptor)
            .build()

        val repo = MusicRepository(
            api = MusicApiClient(httpClient = baseClient, apiBaseUrl = ""),
            appContext = context,
            streamHttpClient = baseClient
        )

        val job = repo.preloadTracks(
            tracks = listOf(
                QueueTrack(
                    videoId = "dQw4w9WgXcQ",
                    title = "Cached Song",
                    artist = "Cache Artist",
                    thumbnail = ""
                )
            ),
            preloadBytesPerTrack = payload.size.toLong()
        )
        assertEquals(1, streamHits.get())
        assertTrue(MediaCacheProvider.getCachedBytes(context, streamUrl, payload.size.toLong()) >= payload.size)

        // Reading back through CacheDataSource hits the local SimpleCache without hitting the network again
        val streamClient = MediaCacheProvider.buildStreamOkHttpClient(baseClient)
        val cacheDataSource = MediaCacheProvider.createCacheDataSourceFactory(
            context = context,
            upstreamHttpFactory = OkHttpDataSource.Factory(streamClient)
                .setUserAgent(MediaCacheProvider.DEFAULT_USER_AGENT)
        ).createDataSource()

        val spec = DataSpec.Builder()
            .setUri(Uri.parse(streamUrl))
            .setPosition(0L)
            .setLength(payload.size.toLong())
            .build()
        val readBuf = ByteArray(payload.size)
        cacheDataSource.open(spec)
        var totalRead = 0
        while (totalRead < payload.size) {
            val count = cacheDataSource.read(readBuf, totalRead, payload.size - totalRead)
            if (count <= 0) break
            totalRead += count
        }
        cacheDataSource.close()

        assertEquals(payload.size, totalRead)
        assertArrayEquals(payload, readBuf)
        assertEquals(1, streamHits.get())
    }

    @Test
    fun streamAndApiClients_enforceExtended30SecondTimeouts() {
        val streamClient = MediaCacheProvider.buildStreamOkHttpClient()
        assertEquals(30_000, streamClient.connectTimeoutMillis)
        assertEquals(30_000, streamClient.readTimeoutMillis)
        assertEquals(30_000, streamClient.writeTimeoutMillis)

        val apiClient = MusicApiClient()
        assertEquals(30_000, apiClient.configuredConnectTimeoutMillis)
        assertEquals(30_000, apiClient.configuredReadTimeoutMillis)
        assertEquals(30_000, apiClient.configuredWriteTimeoutMillis)
    }

    @Test
    fun buildStreamOkHttpClient_usesDedicatedDispatcherAndConnectionPool() {
        val baseClient = OkHttpClient.Builder().build()
        val streamClient = MediaCacheProvider.getOrCreateStreamOkHttpClient(baseClient)
        val sameStreamClient = MediaCacheProvider.getOrCreateStreamOkHttpClient(baseClient)

        assertTrue(streamClient === sameStreamClient)
        assertTrue(streamClient.dispatcher !== baseClient.dispatcher)
        assertTrue(streamClient.connectionPool !== baseClient.connectionPool)
        assertEquals(MediaCacheProvider.STREAM_MAX_REQUESTS, streamClient.dispatcher.maxRequests)
        assertEquals(MediaCacheProvider.STREAM_MAX_REQUESTS_PER_HOST, streamClient.dispatcher.maxRequestsPerHost)
    }
}
