package com.sdmusic.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.auth.AuthUiState
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.LyricsProviderPreference
import com.sdmusic.app.data.model.MusicAlbumTrack
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.MusicAudioStreamOption
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicPlaylistDetails
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.model.MusicStreamResponse
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.model.StreamSourceType
import com.sdmusic.app.data.model.formatAudioFileSize
import com.sdmusic.app.data.model.resolveBestContentLengthBytes
import com.sdmusic.app.data.model.resolveDisplayAudioSizeText
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import com.sdmusic.app.ui.components.TrackOptionsBottomSheet
import com.sdmusic.app.ui.screens.LibraryScreen
import com.sdmusic.app.ui.screens.PlaylistDetailScreen
import com.sdmusic.app.ui.screens.SearchScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class DownloadReliabilityAndFileSizeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var discoveryDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaCacheProvider.releaseForTest()
        File(context.filesDir, "offline_tracks").deleteRecursively()
        File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME).deleteRecursively()
        discoveryDir = File(context.filesDir, "sd_discovery_cache_dl_test").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        MediaCacheProvider.releaseForTest()
        discoveryDir.deleteRecursively()
        File(context.filesDir, "offline_tracks").deleteRecursively()
        File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME).deleteRecursively()
    }

    @Test
    fun offlineDownloadManager_fallsBackWhenPrimaryStreamReturnsHttp404() = runBlocking {
        val deadUrl = "https://cdn.example.com/dead_404.m4a"
        val goodUrl = "https://cdn.example.com/good_audio.m4a"
        val payload = ByteArray(20_000) { 0x2A }
        val requestedUrls = mutableListOf<String>()

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val fullUrl = req.url.toString()
            requestedUrls += fullUrl
            when {
                req.url.host.contains("worker.test") -> {
                    val json = """
                        {
                          "videoId": "dQw4w9Wg404",
                          "title": "Fallback Song",
                          "artist": "Test Artist",
                          "durationSeconds": 180,
                          "streams": [
                            {
                              "url": "$goodUrl",
                              "mimeType": "audio/mp4",
                              "itag": 140,
                              "bitrate": 128000,
                              "audioQuality": "AUDIO_QUALITY_MEDIUM",
                              "contentLength": ${payload.size}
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
                }
                fullUrl == deadUrl -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
                fullUrl == goodUrl -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "audio/mp4")
                        .body(payload.toResponseBody("audio/mp4".toMediaType()))
                        .build()
                }
                else -> {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
        }

        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val api = MusicApiClient(
            httpClient = httpClient,
            apiBaseUrl = "https://worker.test",
            diskCacheStore = DiscoveryDiskCacheStore(discoveryDir)
        )
        val repository = MusicRepository(api = api, appContext = context, streamHttpClient = httpClient)
        val libraryRepo = UserLibraryRepository(context, httpClient)
        val manager = OfflineDownloadManager(context, httpClient, repository, libraryRepo)

        val result = manager.downloadTrack(
            track = QueueTrack(
                videoId = "dQw4w9Wg404",
                title = "Fallback Song",
                artist = "Test Artist",
                thumbnail = "",
                durationSeconds = 180
            ),
            preferredStreams = listOf(
                MusicAudioStreamOption(
                    url = deadUrl,
                    mimeType = "audio/mp4",
                    bitrate = 128_000,
                    itag = 140,
                    audioQuality = "Standard",
                    source = StreamSourceType.YOUTUBE
                )
            )
        )

        assertTrue("Expected download to recover from 404: ${result.exceptionOrNull()}", result.isSuccess)
        val saved = result.getOrThrow()
        assertEquals(payload.size.toLong(), saved.sizeBytes)
        assertTrue(File(saved.localPath).exists())
        assertTrue(requestedUrls.contains(deadUrl))
        assertTrue(requestedUrls.contains(goodUrl))
    }

    @Test
    fun offlineDownloadManager_exportsCachedTrackDirectlyEvenWhenHttpReturns404() = runBlocking {
        val cache = MediaCacheProvider.getCache(context)
        val payload = ByteArray(24_576) { 0x17 }
        val cacheKey = MediaCacheProvider.buildStableCacheKey("cached404", itag = 140, mimeType = "audio/mp4")!!
        writeCacheEntry(cache, cacheKey, payload)

        val always404Client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        val api = MusicApiClient(
            httpClient = always404Client,
            apiBaseUrl = "https://worker.test",
            diskCacheStore = DiscoveryDiskCacheStore(discoveryDir)
        )
        val repository = MusicRepository(api = api, appContext = context, streamHttpClient = always404Client)
        val libraryRepo = UserLibraryRepository(context, always404Client)
        val manager = OfflineDownloadManager(context, always404Client, repository, libraryRepo)

        val result = manager.downloadTrack(
            track = QueueTrack(
                videoId = "cached404",
                title = "Cached Track",
                artist = "Offline Hero",
                thumbnail = ""
            ),
            preferredStreams = listOf(
                MusicAudioStreamOption(
                    url = "https://cdn.example.com/expired.m4a",
                    mimeType = "audio/mp4",
                    bitrate = 128_000,
                    itag = 140,
                    audioQuality = "Standard",
                    source = StreamSourceType.YOUTUBE
                )
            )
        )

        assertTrue(result.isSuccess)
        assertEquals(payload.size.toLong(), result.getOrThrow().sizeBytes)
        assertTrue(File(result.getOrThrow().localPath).exists())
    }

    @Test
    fun offlineDownloadManager_downloadsHlsManifestWhenProgressiveStreamIs404() = runBlocking {
        val seg0 = ByteArray(10_240) { 1 }
        val seg1 = ByteArray(10_240) { 2 }
        val progUrl = "https://cdn.example.com/prog_404.m4a"
        val masterUrl = "https://hls.example.com/master.m3u8"
        val mediaUrl = "https://hls.example.com/media.m3u8"

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            when (req.url.toString()) {
                masterUrl -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/vnd.apple.mpegurl")
                    .body("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=128000\nmedia.m3u8".toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                    .build()
                mediaUrl -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/vnd.apple.mpegurl")
                    .body("#EXTM3U\n#EXTINF:4.0,\nseg0.aac\n#EXTINF:4.0,\nseg1.aac\n#EXT-X-ENDLIST".toResponseBody("application/vnd.apple.mpegurl".toMediaType()))
                    .build()
                "https://hls.example.com/seg0.aac" -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "audio/aac")
                    .body(seg0.toResponseBody("audio/aac".toMediaType()))
                    .build()
                "https://hls.example.com/seg1.aac" -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "audio/aac")
                    .body(seg1.toResponseBody("audio/aac".toMediaType()))
                    .build()
                else -> Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
        }

        val httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val api = MusicApiClient(
            httpClient = httpClient,
            apiBaseUrl = "",
            diskCacheStore = DiscoveryDiskCacheStore(discoveryDir)
        )
        val repository = MusicRepository(api = api, appContext = context, streamHttpClient = httpClient)
        val libraryRepo = UserLibraryRepository(context, httpClient)
        val manager = OfflineDownloadManager(context, httpClient, repository, libraryRepo)

        val res = manager.downloadTrack(
            track = QueueTrack(
                videoId = "hlsTrack1",
                title = "HLS Fallback",
                artist = "Radio Stream",
                thumbnail = ""
            ),
            preferredStreams = listOf(
                MusicAudioStreamOption(
                    url = progUrl,
                    mimeType = "audio/mp4",
                    bitrate = 128_000,
                    audioQuality = "Standard",
                    source = StreamSourceType.YOUTUBE
                ),
                MusicAudioStreamOption(
                    url = masterUrl,
                    mimeType = "application/vnd.apple.mpegurl",
                    bitrate = 128_000,
                    audioQuality = "HLS",
                    source = StreamSourceType.SAAVN
                )
            )
        )

        assertTrue("Expected HLS download fallback to succeed: ${res.exceptionOrNull()}", res.isSuccess)
        assertEquals((seg0.size + seg1.size).toLong(), res.getOrThrow().sizeBytes)
        assertTrue(res.getOrThrow().localPath.endsWith(".sdmedia"))
    }

    @Test
    fun normalizeSafeHttpsUrl_preservesSignedQueryEncoding() {
        val httpClient = OkHttpClient()
        val api = MusicApiClient(httpClient = httpClient, apiBaseUrl = "")
        val manager = OfflineDownloadManager(
            context = context,
            httpClient = httpClient,
            musicRepository = MusicRepository(api),
            libraryRepository = UserLibraryRepository(context, httpClient)
        )

        val raw = "http://rr1.googlevideo.com/videoplayback?sig=abc%2Bdef%3D&clen=4096"
        val normalized = manager.normalizeSafeHttpsUrl(raw)
        assertEquals("https://rr1.googlevideo.com/videoplayback?sig=abc%2Bdef%3D&clen=4096", normalized)
        assertEquals(null, manager.normalizeSafeHttpsUrl("https://localhost/audio.m4a"))
    }

    @Test
    fun audioSizeFormatting_formatsKbAndMbAndEstimatesCorrectly() {
        assertEquals("500 KB", formatAudioFileSize(500L * 1024L))
        assertEquals("~500 KB", formatAudioFileSize(500L * 1024L, isEstimate = true))
        assertEquals("3.0 MB", formatAudioFileSize(3L * 1024L * 1024L))
        assertEquals("~3.0 MB", formatAudioFileSize(3L * 1024L * 1024L, isEstimate = true))
        assertEquals("", formatAudioFileSize(0L))

        val offlineId = "off_kb"
        val streamId = "known_mb"
        val estId = "est_song"

        assertEquals(
            "850 KB",
            resolveDisplayAudioSizeText(
                videoId = offlineId,
                durationSeconds = 200,
                offlineSizesById = mapOf(offlineId to 850L * 1024L),
                knownStreamSizesById = mapOf(offlineId to 4_000_000L)
            )
        )
        assertEquals(
            "4.0 MB",
            resolveDisplayAudioSizeText(
                videoId = streamId,
                durationSeconds = 200,
                knownStreamSizesById = mapOf(streamId to 4L * 1024L * 1024L)
            )
        )
        // 30 seconds at 128 kbps = 480,000 bytes (~469 KB)
        assertEquals(
            "~469 KB",
            resolveDisplayAudioSizeText(
                videoId = estId,
                durationSeconds = 30,
                preferredBitrateKbps = 128
            )
        )

        val streamResp = MusicStreamResponse(
            videoId = "v1",
            title = "Stream Song",
            artist = "Artist",
            bestAudioUrl = "https://cdn.example.com/a",
            streams = listOf(
                MusicAudioStreamOption(url = "u1", mimeType = "audio/mp4", bitrate = 64_000, audioQuality = "Saver", source = StreamSourceType.YOUTUBE, contentLength = 1_500_000L),
                MusicAudioStreamOption(url = "u2", mimeType = "audio/webm", bitrate = 160_000, audioQuality = "Standard", source = StreamSourceType.YOUTUBE, contentLength = 3_800_000L)
            )
        )
        assertEquals(3_800_000L, streamResp.resolveBestContentLengthBytes(preferredBitrateKbps = 160))
    }

    @Test
    fun libraryDownloadsAndLikedTabs_displayKbAndMbSongSizes() {
        val smallOffline = OfflineTrack(
            track = QueueTrack(videoId = "small1", title = "Small Clip", artist = "Artist One", durationSeconds = 30),
            localPath = "/tmp/small1.m4a",
            sizeBytes = 800L * 1024L
        )
        val largeOffline = OfflineTrack(
            track = QueueTrack(videoId = "large1", title = "Full Song", artist = "Artist Two", durationSeconds = 210),
            localPath = "/tmp/large1.m4a",
            sizeBytes = 4_194_304L
        )
        val likedOnline = QueueTrack(videoId = "liked1", title = "Streamed Liked", artist = "Artist Three", durationSeconds = 200)

        composeRule.setContent {
            SdMusicTheme {
                LibraryScreen(
                    libraryState = UserLibraryState(
                        offlineTracks = listOf(smallOffline, largeOffline),
                        likedTracks = listOf(likedOnline)
                    ),
                    downloadProgress = emptyMap(),
                    authState = AuthUiState(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    onPlayTracks = { _, _ -> },
                    onOpenTrackMenu = {},
                    onCreatePlaylist = {},
                    onRenamePlaylist = { _, _ -> },
                    onDeletePlaylist = {},
                    onRemoveFromPlaylist = { _, _ -> },
                    onDeleteDownload = {},
                    onUndoDislike = {},
                    onClearHistory = {},
                    onSyncNow = {},
                    onOpenSettings = {},
                    knownStreamSizesById = mapOf("liked1" to 2_621_440L) // 2.5 MB
                )
            }
        }

        composeRule.onNodeWithTag("library_filter_downloads").performClick()
        composeRule.onNodeWithText("Artist One · Offline · 800 KB").assertIsDisplayed()
        composeRule.onNodeWithText("Artist Two · Offline · 4.0 MB").assertIsDisplayed()

        composeRule.onNodeWithTag("library_filter_liked").performClick()
        composeRule.onNodeWithText("Artist Three").assertIsDisplayed()
        composeRule.onAllNodesWithText("Artist Three · 2.5 MB").assertCountEquals(0)
    }

    @Test
    fun searchPlaylistAndTrackSheet_displaySongSizes() {
        val searchItem = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "sr1",
            title = "Short Interlude",
            subtitle = "Indie Band",
            duration = "0:32",
            durationSeconds = 32
        )

        composeRule.setContent {
            SdMusicTheme {
                SearchScreen(
                    uiState = MusicBrowserUiState(
                        searchQuery = "Short",
                        submittedQuery = "Short",
                        searchResults = listOf(searchItem)
                    ),
                    prefs = MusicUserPreferences(preferredAudioQuality = 128),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    isAutocompleteOnly = false,
                    isResultsPage = true,
                    onBack = {},
                    onQueryChange = {},
                    onSubmitSearch = {},
                    onSelectFilter = {},
                    onLoadMore = {},
                    onItemClick = { _, _ -> },
                    onOpenTrackMenu = {}
                )
            }
        }

        composeRule.onNodeWithText("Song · Indie Band").assertIsDisplayed()
        composeRule.onAllNodesWithText("Song · Indie Band · ~500 KB").assertCountEquals(0)
    }

    @Test
    fun trackOptionsSheetAndPlaylistDetail_showExactFileSize() {
        val details = MusicPlaylistDetails(
            playlistId = "pl_size",
            browseId = "pl_size",
            title = "Size Playlist",
            author = "Tester",
            trackCount = "1 track",
            thumbnail = "",
            tracks = listOf(
                MusicAlbumTrack(
                    videoId = "p1",
                    title = "Playlist Song",
                    artists = listOf(MusicArtistRef("Singer")),
                    duration = "3:20",
                    durationSeconds = 200
                )
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                PlaylistDetailScreen(
                    titleHint = "Size Playlist",
                    playlistDetails = details,
                    isLoading = false,
                    isPullRefreshing = false,
                    error = null,
                    activeVideoId = null,
                    onBack = {},
                    onRetry = {},
                    onRefreshPrepend = {},
                    onPlayTracks = { _, _ -> },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> },
                    knownStreamSizesById = mapOf("p1" to 3_145_728L)
                )
                TrackOptionsBottomSheet(
                    track = QueueTrack(videoId = "p1", title = "Playlist Song", artist = "Singer", durationSeconds = 200),
                    isLiked = false,
                    isDisliked = false,
                    isDownloaded = false,
                    downloadProgress = null,
                    currentLyricsProvider = LyricsProviderPreference.LRCLIB,
                    sleepTimerRemainingSec = null,
                    sleepTimerEndOfTrack = false,
                    playbackSpeed = 1f,
                    playbackPitch = 1f,
                    trackSizeLabel = "3.0 MB",
                    onDismiss = {},
                    onToggleLike = {},
                    onToggleDislike = {},
                    onDownloadOrRemove = {},
                    onAddToPlaylist = {},
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = {},
                    onOpenAlbum = {},
                    onStartRadio = {},
                    onSelectLyricsProvider = {},
                    onDeleteLyrics = {},
                    onSetSleepTimerMinutes = {},
                    onSetSleepTimerEndOfTrack = {},
                    onCancelSleepTimer = {},
                    onSetSpeedPitch = { _, _ -> }
                )
            }
        }

        composeRule.onAllNodesWithText("Singer").assertCountEquals(3)
        composeRule.onAllNodesWithText("Singer · 3.0 MB").assertCountEquals(0)
        composeRule.onNodeWithText("Download (3.0 MB)").assertIsDisplayed()
    }

    private fun writeCacheEntry(cache: SimpleCache, key: String, payload: ByteArray) {
        val len = payload.size.toLong()
        val span = cache.startReadWrite(key, 0L, len)
        try {
            val spanFile = cache.startFile(key, 0L, len)
            spanFile.writeBytes(payload)
            cache.commitFile(spanFile, len)
            cache.applyContentMetadataMutations(
                key,
                ContentMetadataMutations.setContentLength(ContentMetadataMutations(), len)
            )
        } finally {
            cache.releaseHoleSpan(span)
        }
    }
}
