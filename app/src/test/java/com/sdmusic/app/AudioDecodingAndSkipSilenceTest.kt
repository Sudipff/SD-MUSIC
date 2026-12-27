package com.sdmusic.app

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.firestore.UserPreferencesDoc
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.player.MediaCacheProvider
import com.sdmusic.app.player.PlaybackActionDelegate
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.screens.SettingsScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.data.auth.AuthUiState
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class AudioDecodingAndSkipSilenceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private var serviceController: ServiceController<TestSkipSilenceService>? = null

    class TestSkipSilenceService : SdMusicPlaybackService() {
        var delegate: PlaybackActionDelegate = object : PlaybackActionDelegate {
            override fun hasActiveTrack(): Boolean = false
            override fun hasActiveQueue(): Boolean = false
            override fun isTransitioningTrack(): Boolean = false
            override fun shouldRetryActiveTrackOnPlay(currentMediaId: String?): Boolean = false
            override fun skipToNextFromSession() = Unit
            override fun skipToPreviousFromSession() = Unit
            override fun resumeOrRetryFromSession() = Unit
            override fun stopPlaybackOnTaskRemoved() = Unit
        }

        override fun playbackDelegate(): PlaybackActionDelegate? = delegate
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaCacheProvider.releaseForTest()
        File(context.cacheDir, "sd_media_cache").deleteRecursively()
        SdMusicPlaybackService.applySkipSilence(false)
    }

    @After
    fun tearDown() {
        SdMusicPlaybackService.applySkipSilence(false)
        serviceController?.destroy()
        serviceController = null
        MediaCacheProvider.releaseForTest()
        File(context.cacheDir, "sd_media_cache").deleteRecursively()
    }

    @Test
    fun streamOkHttpClient_sendsIdentityAcceptEncodingHeader() {
        val capturedEncoding = AtomicReference<String?>(null)
        val streamClient = MediaCacheProvider.buildStreamOkHttpClient()
            .newBuilder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedEncoding.set(req.header("Accept-Encoding"))
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("audio/mp4".toMediaType()))
                    .build()
            })
            .build()

        val req = Request.Builder()
            .url("https://rr1---sn-test.googlevideo.com/videoplayback?id=abc")
            .build()
        streamClient.newCall(req).execute().use { resp ->
            assertEquals(200, resp.code)
        }
        assertEquals("identity", capturedEncoding.get())
    }

    @Test
    fun evictCacheForVideo_removesMatchingKeysAndPreservesOtherTracks() {
        val cache = MediaCacheProvider.getCache(context)
        val keyA = MediaCacheProvider.buildStableCacheKey("vid_bad", itag = 140, mimeType = "audio/mp4")!!
        val keyB = MediaCacheProvider.buildStableCacheKey("vid_keep", itag = 140, mimeType = "audio/mp4")!!
        val payload = ByteArray(1024) { 42 }

        val mockHttp = MediaCacheProvider.buildStreamOkHttpClient()
            .newBuilder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes 0-${payload.size - 1}/${payload.size}")
                    .body(payload.toResponseBody("audio/mp4".toMediaType()))
                    .build()
            })
            .build()
        val cacheDs = MediaCacheProvider.createCacheDataSourceFactory(
            context = context,
            upstreamHttpFactory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(mockHttp)
        ).createDataSource()

        fun writeEntry(key: String) {
            val spec = DataSpec.Builder()
                .setUri(Uri.parse("https://example.com/$key"))
                .setKey(key)
                .setPosition(0L)
                .setLength(payload.size.toLong())
                .build()
            cacheDs.open(spec)
            val buf = ByteArray(payload.size)
            var total = 0
            while (total < payload.size) {
                val read = cacheDs.read(buf, total, payload.size - total)
                if (read <= 0) break
                total += read
            }
            cacheDs.close()
        }

        writeEntry(keyA)
        writeEntry(keyB)
        assertTrue(cache.getCachedBytes(keyA, 0L, payload.size.toLong()) > 0L)
        assertTrue(cache.getCachedBytes(keyB, 0L, payload.size.toLong()) > 0L)

        val removed = MediaCacheProvider.evictCacheForVideo(context, videoId = "vid_bad", cacheKey = keyA)
        assertEquals(1, removed)
        assertEquals(0L, cache.getCachedBytes(keyA, 0L, payload.size.toLong()))
        assertTrue(cache.getCachedBytes(keyB, 0L, payload.size.toLong()) > 0L)
    }

    @Test
    fun extractorsFactory_enablesCbrFallbackWithoutForcingAlwaysOnVbr() {
        val factory = SdMusicPlaybackService.createExtractorsFactory()
        val cbrEnabled = DefaultExtractorsFactory::class.java.getDeclaredField("constantBitrateSeekingEnabled").apply {
            isAccessible = true
        }.getBoolean(factory)
        val cbrAlways = DefaultExtractorsFactory::class.java.getDeclaredField("constantBitrateSeekingAlwaysEnabled").apply {
            isAccessible = true
        }.getBoolean(factory)

        assertTrue(cbrEnabled)
        assertFalse(cbrAlways)
    }

    @Test
    fun skipSilencePreference_defaultsOffAndRoundTripsCloudDoc() {
        val defaults = MusicUserPreferences()
        assertFalse(defaults.skipSilenceEnabled)

        val enabledPrefs = defaults.copy(skipSilenceEnabled = true)
        assertFalse(defaults.sameSettingsAs(enabledPrefs))

        val doc = UserPreferencesDoc(skipSilenceEnabled = true)
        assertTrue(doc.toMusicUserPreferences().skipSilenceEnabled)

        val map = UserPreferencesDoc.toCreateMap(
            userId = "user_1",
            prefs = enabledPrefs,
            displayName = "Test",
            updatedAtMs = 123L
        )
        assertEquals(true, map["skipSilenceEnabled"])
    }

    @Test
    fun skipSilenceSetting_defaultsOffAndUpdatesExoPlayerSkipSilenceEnabled() {
        val controller = Robolectric.buildService(TestSkipSilenceService::class.java)
        serviceController = controller
        controller.create()

        val exo = SdMusicPlaybackService.unwrapPlayer(SdMusicPlaybackService.activePlayerFlow.value) as ExoPlayer
        assertFalse(exo.skipSilenceEnabled)

        SdMusicPlaybackService.applySkipSilence(true)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(exo.skipSilenceEnabled)

        SdMusicPlaybackService.applySkipSilence(false)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(exo.skipSilenceEnabled)
    }

    @Test
    fun settingsScreen_skipSilenceToggleDefaultsOffAndInvokesCallback() {
        var latestValue: Boolean? = null
        var prefsState by mutableStateOf(MusicUserPreferences())

        composeRule.setContent {
            SdMusicTheme {
                SettingsScreen(
                    prefs = prefsState,
                    authState = AuthUiState(),
                    libraryState = UserLibraryState(),
                    hasMiniPlayer = false,
                    onBack = {},
                    onOpenAccount = {},
                    onSignOut = {},
                    onUpdateDisplayName = {},
                    onSyncLibraryNow = {},
                    onSelectSearchSource = {},
                    onToggleLanguage = {},
                    onResetLanguages = {},
                    onSelectThemeMode = {},
                    onSelectNowPlayingStyle = {},
                    onSelectAppIconStyle = {},
                    onSelectLyricsStyle = {},
                    onSetAnimatedLyricsBackground = {},
                    onSetPulseToTheBeat = {},
                    onSetEndlessQueue = {},
                    onSetSkipSilenceEnabled = { enabled ->
                        latestValue = enabled
                        prefsState = prefsState.copy(skipSilenceEnabled = enabled)
                    },
                    onSelectAudioQuality = {},
                    onSelectLyricsProvider = {},
                    onRefreshFeed = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_lazy_list")
            .performScrollToNode(hasTestTag("settings_skip_silence_toggle"))

        composeRule.onNodeWithTag("settings_skip_silence_toggle")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Skip silence", substring = true)
            .performClick()

        composeRule.waitForIdle()
        assertEquals(true, latestValue)
        assertTrue(prefsState.skipSilenceEnabled)
    }
}
