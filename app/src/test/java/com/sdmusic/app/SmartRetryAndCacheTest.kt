package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Binder
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.SdMusicPlaybackService
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmartRetryAndCacheTest {

    private lateinit var context: Context
    private var controller: MusicPlayerController? = null

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        val httpClient = OkHttpClient.Builder().build()
        val api = MusicApiClient(httpClient = httpClient, apiBaseUrl = "")
        val repository = MusicRepository(api)
        val libraryRepo = UserLibraryRepository(context, httpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, httpClient, repository, libraryRepo)
        controller = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
    }

    @After
    fun tearDown() {
        controller?.release()
        controller = null
    }

    @Test
    fun streamCacheTtl_isShortenedToFourMinutes() {
        val api = MusicApiClient(httpClient = OkHttpClient.Builder().build(), apiBaseUrl = "")
        assertEquals(4 * 60_000L, api.streamCacheTtlMs)
    }

    @Test
    fun stableCacheKey_isConsistentAcrossRotatingUrlsAndDetectsAdaptiveManifests() {
        assertEquals(
            "sdmusic:dQw4w9WgXcQ:itag_140",
            MediaCacheProvider.buildStableCacheKey("dQw4w9WgXcQ", itag = 140, mimeType = "audio/mp4")
        )
        assertEquals(
            "sdmusic:dQw4w9WgXcQ:audio_webm",
            MediaCacheProvider.buildStableCacheKey(" dQw4w9WgXcQ ", itag = null, mimeType = "audio/webm; codecs=opus")
        )
        assertEquals(
            "sdmusic:dQw4w9WgXcQ:default",
            MediaCacheProvider.buildStableCacheKey("dQw4w9WgXcQ", itag = 0, mimeType = "")
        )
        assertNull(MediaCacheProvider.buildStableCacheKey("   ", itag = 140))

        assertTrue(MediaCacheProvider.isAdaptiveManifestUrl("https://example.com/playlist.m3u8?token=1"))
        assertTrue(MediaCacheProvider.isAdaptiveManifestUrl("https://example.com/stream.mpd"))
        assertTrue(
            MediaCacheProvider.isAdaptiveManifestUrl(
                "https://example.com/audio",
                mimeType = "application/x-mpegURL"
            )
        )
        assertFalse(
            MediaCacheProvider.isAdaptiveManifestUrl(
                "https://rr1.googlevideo.com/videoplayback?itag=140&expire=123",
                mimeType = "audio/mp4"
            )
        )
    }

    @Test
    fun getAudioStreamsForVideo_excludesFailedUrlAndSkipsStaleCache() = runBlocking {
        val badUrl = "https://rr1.googlevideo.com/videoplayback?itag=140&sig=bad_expired"
        val goodUrl = "https://rr2.googlevideo.com/videoplayback?itag=251&sig=fresh_working"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            if (req.url.host.contains("worker.test")) {
                val json = """
                    {
                      "videoId": "dQw4w9WgXcQ",
                      "title": "Test Song",
                      "artist": "Test Artist",
                      "durationSeconds": 200,
                      "streams": [
                        {
                          "url": "$badUrl",
                          "mimeType": "audio/mp4",
                          "itag": 140,
                          "bitrate": 128000,
                          "audioQuality": "AUDIO_QUALITY_MEDIUM"
                        },
                        {
                          "url": "$goodUrl",
                          "mimeType": "audio/webm",
                          "itag": 251,
                          "bitrate": 160000,
                          "audioQuality": "AUDIO_QUALITY_HIGH"
                        }
                      ]
                    }
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            } else {
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Unavailable")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = "https://worker.test"
        )

        val initial = api.getAudioStreamsForVideo("dQw4w9WgXcQ")
        assertTrue(initial.streams.any { it.url == badUrl })

        val retried = api.getAudioStreamsForVideo(
            videoId = "dQw4w9WgXcQ",
            excludeUrls = setOf(badUrl)
        )
        assertFalse(retried.streams.any { it.url == badUrl })
        assertTrue(retried.streams.any { it.url == goodUrl })
    }

    @Test
    fun shouldSmartRetryOrAdvance_retriesOnceThenAdvancesWhenAnotherTrackExists() {
        val ctrl = controller!!
        val retryField = MusicPlayerController::class.java.getDeclaredField("smartAutoRetryCount").apply {
            isAccessible = true
        }
        val stateField = MusicPlayerController::class.java.getDeclaredField("_state").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val stateFlow = stateField.get(ctrl) as kotlinx.coroutines.flow.MutableStateFlow<com.sdmusic.app.player.MusicPlayerUiState>

        val t1 = QueueTrack("dQw4w9WgXcQ", "Song 1", "Artist 1", durationSeconds = 180)
        val t2 = QueueTrack("9bZkp7q19f0", "Song 2", "Artist 2", durationSeconds = 200)

        stateFlow.value = stateFlow.value.copy(
            queue = listOf(t1, t2),
            currentTrackIndex = 0,
            activeTrack = t1
        )
        retryField.setInt(ctrl, 0)

        // First failure while online -> auto retry once
        assertEquals(
            MusicPlayerController.SmartRecoveryAction.AUTO_RETRY_ONCE,
            ctrl.shouldSmartRetryOrAdvance(isOnline = true, isOfflineTrack = false)
        )

        // After 1 auto retry -> advance to next track if queue has another track
        retryField.setInt(ctrl, MusicPlayerController.MAX_SMART_AUTO_RETRIES)
        assertEquals(
            MusicPlayerController.SmartRecoveryAction.SKIP_TO_NEXT,
            ctrl.shouldSmartRetryOrAdvance(isOnline = true, isOfflineTrack = false)
        )

        // Offline or local offline track -> show error immediately
        assertEquals(
            MusicPlayerController.SmartRecoveryAction.SHOW_ERROR,
            ctrl.shouldSmartRetryOrAdvance(isOnline = false, isOfflineTrack = false)
        )
        assertEquals(
            MusicPlayerController.SmartRecoveryAction.SHOW_ERROR,
            ctrl.shouldSmartRetryOrAdvance(isOnline = true, isOfflineTrack = true)
        )

        // Single-track queue after 1 auto retry -> show error (no next song to skip to)
        stateFlow.value = stateFlow.value.copy(
            queue = listOf(t1),
            currentTrackIndex = 0,
            activeTrack = t1
        )
        assertEquals(
            MusicPlayerController.SmartRecoveryAction.SHOW_ERROR,
            ctrl.shouldSmartRetryOrAdvance(isOnline = true, isOfflineTrack = false)
        )
    }

    @Test
    fun cachedStatusAndPrefixHelpers_handleEmptyAndUncachedKeysSafely() {
        assertEquals(0L, MediaCacheProvider.getContiguousCachedPrefixBytes(context, ""))
        assertEquals(0L, MediaCacheProvider.getContiguousCachedPrefixBytes(context, "sdmusic:missing_key:itag_140"))
        assertFalse(MediaCacheProvider.isKeyFullyCached(context, ""))
        assertFalse(MediaCacheProvider.isKeyFullyCached(context, "sdmusic:missing_key:itag_140"))
        assertFalse(controller!!.state.value.isActiveTrackCached)
    }

    @Test
    fun shouldAutoResumeOnReconnect_triggersOnlyAfterNetworkDropTransition() {
        val ctrl = controller!!
        val pausedForDropField = MusicPlayerController::class.java.getDeclaredField("pausedForNetworkDrop").apply {
            isAccessible = true
        }

        // Without a network-drop pause, coming online must NOT auto-resume
        pausedForDropField.setBoolean(ctrl, false)
        assertFalse(ctrl.shouldAutoResumeOnReconnect(wasOnline = false, isNowOnline = true, isPlayingOffline = false))

        // After a real network drop, offline -> online transition triggers auto-resume for online tracks only
        pausedForDropField.setBoolean(ctrl, true)
        assertTrue(ctrl.shouldAutoResumeOnReconnect(wasOnline = false, isNowOnline = true, isPlayingOffline = false))
        assertFalse(ctrl.shouldAutoResumeOnReconnect(wasOnline = true, isNowOnline = true, isPlayingOffline = false))
        assertFalse(ctrl.shouldAutoResumeOnReconnect(wasOnline = false, isNowOnline = false, isPlayingOffline = false))
        assertFalse(ctrl.shouldAutoResumeOnReconnect(wasOnline = false, isNowOnline = true, isPlayingOffline = true))
    }
}
