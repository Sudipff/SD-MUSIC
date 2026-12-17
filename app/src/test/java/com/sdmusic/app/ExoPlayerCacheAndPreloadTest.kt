package com.sdmusic.app

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExoPlayerCacheAndPreloadTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaCacheProvider.releaseForTests()
        File(context.cacheDir, MediaCacheProvider.CACHE_DIR_NAME).deleteRecursively()
    }

    @After
    fun tearDown() {
        MediaCacheProvider.releaseForTests()
        File(context.cacheDir, MediaCacheProvider.CACHE_DIR_NAME).deleteRecursively()
    }

    @Test
    fun mediaCacheProvider_reusesSingleCacheInstanceAndEvictsTrackEntries() {
        val first = MediaCacheProvider.getCache(context)
        val second = MediaCacheProvider.getCache(context)
        assertSame(first, second)

        val payload = ByteArray(1024) { (it % 127).toByte() }
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(payload.toResponseBody("audio/mp4".toMediaType()))
                .build()
        }
        val factory = MediaCacheProvider.createCacheDataSourceFactory(
            context = context,
            streamHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        )
        val key = MediaCacheProvider.buildCacheKey("cacheTrack01", 128_000, StreamSourceType.YOUTUBE)
        val ds = factory.createDataSource()
        ds.open(
            DataSpec.Builder()
                .setUri("https://rr1.googlevideo.com/cache-sample")
                .setKey(key)
                .build()
        )
        val readBuf = ByteArray(1024)
        var total = 0
        while (total < readBuf.size) {
            val count = ds.read(readBuf, total, readBuf.size - total)
            if (count <= 0) break
            total += count
        }
        ds.close()

        assertEquals(1024, total)
        assertArrayEquals(payload, readBuf)
        assertEquals(1024L, MediaCacheProvider.getCachedBytes(context, key))

        MediaCacheProvider.evictTrackCache(context, "cacheTrack01")
        assertEquals(0L, MediaCacheProvider.getCachedBytes(context, key))
    }

    @Test
    fun musicRepository_preloadNextTracks_buffersNextThreeTracksIntoExoCacheAndServesFromCache() = runBlocking {
        val payloadById = mapOf(
            "preloadTrack1" to ByteArray(768) { 11 },
            "preloadTrack2" to ByteArray(768) { 22 },
            "preloadTrack3" to ByteArray(768) { 33 },
            "preloadTrack4" to ByteArray(768) { 44 }
        )
        val requestedAudioIds = Collections.synchronizedList(mutableListOf<String>())
        var simulateOfflineAfterPreload = false

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyJson = runCatching { JSONObject(requestBodyString(req)) }.getOrNull()
            val playerVideoId = bodyJson?.optString("videoId", "").orEmpty()

            if (simulateOfflineAfterPreload) {
                return@Interceptor Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Offline")
                    .body(ByteArray(0).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }

            when {
                url.contains("googlevideo.com/stream/") -> {
                    val vid = url.substringAfter("googlevideo.com/stream/").substringBefore("?")
                    requestedAudioIds.add(vid)
                    val bytes = payloadById[vid] ?: ByteArray(0)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(bytes.toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                url.contains("youtubei/v1/player") && playerVideoId.startsWith("preloadTrack") -> {
                    val json = """
                        {
                          "playabilityStatus": {"status": "OK"},
                          "videoDetails": {"title": "Track $playerVideoId", "author": "Artist", "lengthSeconds": "180"},
                          "streamingData": {
                            "adaptiveFormats": [
                              {"itag": 140, "url": "https://rr1.googlevideo.com/stream/$playerVideoId", "mimeType": "audio/mp4", "bitrate": 128000}
                            ]
                          }
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                }
                else -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }
        }

        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val repository = MusicRepository(
            api = MusicApiClient(httpClient = httpClient, apiBaseUrl = ""),
            appContext = context,
            streamHttpClient = httpClient
        )

        val queue = listOf(
            QueueTrack("preloadTrack0", "Current Track", "Artist"),
            QueueTrack("preloadTrack1", "Next 1", "Artist"),
            QueueTrack("preloadTrack2", "Next 2", "Artist"),
            QueueTrack("preloadTrack3", "Next 3", "Artist"),
            QueueTrack("preloadTrack4", "Beyond Window", "Artist")
        )

        val preloadBytes = 512L
        val job = repository.preloadNextTracks(
            queue = queue,
            currentIndex = 0,
            lookaheadCount = 3,
            isRepeatAll = false,
            debounceMs = 0L,
            preloadBytesPerTrack = preloadBytes
        )
        job.join()

        assertTrue("preloadTrack1" in requestedAudioIds)
        assertTrue("preloadTrack2" in requestedAudioIds)
        assertTrue("preloadTrack3" in requestedAudioIds)
        assertFalse("preloadTrack0" in requestedAudioIds)
        assertFalse("preloadTrack4" in requestedAudioIds)

        assertEquals(preloadBytes, repository.getCachedMediaBytes("preloadTrack1", 128_000, StreamSourceType.YOUTUBE, preloadBytes))
        assertEquals(preloadBytes, repository.getCachedMediaBytes("preloadTrack2", 128_000, StreamSourceType.YOUTUBE, preloadBytes))
        assertEquals(preloadBytes, repository.getCachedMediaBytes("preloadTrack3", 128_000, StreamSourceType.YOUTUBE, preloadBytes))
        assertEquals(0L, repository.getCachedMediaBytes("preloadTrack4", 128_000, StreamSourceType.YOUTUBE, preloadBytes))

        // Simulate network outage and verify ExoPlayer CacheDataSource serves pre-buffered bytes purely from SimpleCache
        simulateOfflineAfterPreload = true
        val cacheDs = MediaCacheProvider.createCacheDataSourceFactory(context, httpClient).createDataSource()
        val cacheKey = MediaCacheProvider.buildCacheKey("preloadTrack1", 128_000, StreamSourceType.YOUTUBE)
        cacheDs.open(
            DataSpec.Builder()
                .setUri("https://rr1.googlevideo.com/stream/preloadTrack1")
                .setKey(cacheKey)
                .setPosition(0L)
                .setLength(preloadBytes)
                .build()
        )
        val cachedRead = ByteArray(preloadBytes.toInt())
        var readTotal = 0
        while (readTotal < cachedRead.size) {
            val n = cacheDs.read(cachedRead, readTotal, cachedRead.size - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        cacheDs.close()

        assertEquals(preloadBytes.toInt(), readTotal)
        assertArrayEquals(ByteArray(preloadBytes.toInt()) { 11 }, cachedRead)
    }

    @Test
    fun musicRepository_selectUpcomingTracks_respectsRepeatAllAndOfflineSkip() {
        val repository = MusicRepository(MusicApiClient(apiBaseUrl = ""))
        val queue = listOf(
            QueueTrack("trk00000001", "Track 1", "Artist"),
            QueueTrack("trk00000002", "Track 2 Offline", "Artist"),
            QueueTrack("trk00000003", "Track 3", "Artist"),
            QueueTrack("trk00000004", "Track 4", "Artist")
        )

        val wrapped = repository.selectUpcomingTracks(
            queue = queue,
            currentIndex = 3,
            lookaheadCount = 3,
            isRepeatAll = true,
            isOfflineFilePresent = { it == "trk00000002" }
        )
        assertEquals(listOf("trk00000001", "trk00000003"), wrapped.map { it.videoId })

        val noWrap = repository.selectUpcomingTracks(
            queue = queue,
            currentIndex = 3,
            lookaheadCount = 3,
            isRepeatAll = false
        )
        assertTrue(noWrap.isEmpty())
    }

    private fun requestBodyString(req: Request): String {
        val body = req.body ?: return ""
        val buf = Buffer()
        body.writeTo(buf)
        return buf.readUtf8()
    }
}
