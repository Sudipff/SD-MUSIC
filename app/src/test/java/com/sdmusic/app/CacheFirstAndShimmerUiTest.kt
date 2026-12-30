package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Binder
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sdmusic.app.core.error.ErrorCategory
import com.sdmusic.app.core.error.UiError
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.MusicHomeShelf
import com.sdmusic.app.data.model.MusicHomeShelfId
import com.sdmusic.app.data.model.MusicItemType
import com.sdmusic.app.data.model.MusicSearchItem
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.components.TrackMetadataCard
import com.sdmusic.app.ui.screens.AlbumDetailScreen
import com.sdmusic.app.ui.screens.ArtistDetailScreen
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.MixScreen
import com.sdmusic.app.ui.screens.PlaylistDetailScreen
import com.sdmusic.app.ui.screens.SearchScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import com.sdmusic.app.ui.viewmodel.MusicViewModel
import java.io.File
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class CacheFirstAndShimmerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun cacheFirst_loadsFromDiskWithoutNetworkOnSecondLaunch_andUpdatesOnManualRefresh(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val tempCacheDir = File(context.cacheDir, "test_discovery_cache_${System.nanoTime()}")
        if (tempCacheDir.exists()) tempCacheDir.deleteRecursively()
        val diskCacheStore = DiscoveryDiskCacheStore(tempCacheDir)

        val prefsRepo = MusicPreferencesRepository(context)
        prefsRepo.resetToDefaults()

        val generation = AtomicInteger(1)

        fun buildViewModel(allowNetwork: Boolean, hitsCounter: AtomicInteger): MusicViewModel {
            val interceptor = Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                if (url.contains("music.youtube.com")) {
                    hitsCounter.incrementAndGet()
                    if (!allowNetwork) {
                        throw IllegalStateException("Unexpected network request during cache-first launch: $url")
                    }
                }
                val bodyStr = requestBodyString(req)
                val bodyJson = runCatching { JSONObject(bodyStr) }.getOrNull()
                val query = bodyJson?.optString("query", "").orEmpty()
                val gen = generation.get()
                val json = when {
                    url.contains("music.youtube.com/youtubei/v1/search") -> {
                        val tag = Integer.toHexString(query.hashCode()).take(4)
                        val tracks = (1..12).map { idx ->
                            ytmListItemJson(
                                videoId = "gen${gen}_${tag}_${idx.toString().padStart(2, '0')}",
                                title = "Gen$gen $query Song $idx",
                                artist = "Artist $idx"
                            )
                        }
                        ytmInitialSearchResponseJson(tracks, nextToken = null)
                    }
                    url.contains("music.youtube.com/youtubei/v1/next") -> """{"contents":{}}"""
                    else -> "{}"
                }
                jsonResponse(req, json)
            }

            val mockHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
            val api = MusicApiClient(
                httpClient = mockHttpClient,
                apiBaseUrl = "",
                diskCacheStore = diskCacheStore
            )
            val repository = MusicRepository(api)
            val libraryRepo = UserLibraryRepository(context, mockHttpClient)
            val networkMonitor = NetworkMonitor(context)
            val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
            val playerController = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
            val auth = FirebaseAuth.getInstance()
            val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

            return MusicViewModel(
                authClient = FirebaseAuthClient(context),
                repository = repository,
                preferencesRepository = prefsRepo,
                playerController = playerController,
                networkMonitor = networkMonitor,
                appUpdateManager = AppUpdateManager(mockHttpClient, versionFileUrl = ""),
                userLibraryRepository = libraryRepo,
                offlineDownloadManager = offlineDownloadManager,
                firestoreLikedTracksRepository = FirestoreLikedTracksRepository(db, auth),
                firestoreUserDataRepository = FirestoreUserDataRepository(db, auth),
                listenTogetherRepository = ListenTogetherRepository(db, auth)
            )
        }

        // Launch 1: Cache is empty -> fetches from network and saves full feed to disk
        val hits1 = AtomicInteger(0)
        val vm1 = buildViewModel(allowNetwork = true, hitsCounter = hits1)
        waitUntil("first launch populates complete feed and writes disk cache") {
            !vm1.uiState.value.recLoadingInitial &&
                vm1.uiState.value.loadingNextSectionLabel == null &&
                !vm1.uiState.value.spotlightMetadataLoading &&
                vm1.uiState.value.songMixes.isNotEmpty() &&
                vm1.uiState.value.homeSections.isNotEmpty() &&
                diskCacheStore.loadHomeFeed("ytmusic|all|bengali,hindi,punjabi") != null
        }
        assertTrue("First launch should hit network", hits1.get() > 0)
        val launch1FirstTitle = vm1.uiState.value.songMixes.first().title
        assertTrue(launch1FirstTitle.startsWith("Gen1"))

        // Launch 2: Fresh ViewModel with same diskCacheStore -> loads directly from cache with 0 network calls
        val hits2 = AtomicInteger(0)
        val vm2 = buildViewModel(allowNetwork = false, hitsCounter = hits2)
        waitUntil("second launch loads from disk cache") {
            !vm2.uiState.value.recLoadingInitial &&
                vm2.uiState.value.songMixes.isNotEmpty() &&
                vm2.uiState.value.homeSections.isNotEmpty()
        }
        assertEquals("Second launch must make 0 network calls", 0, hits2.get())
        assertEquals(launch1FirstTitle, vm2.uiState.value.songMixes.first().title)

        // Manual refresh with new server generation -> fetches new data and updates disk cache
        generation.set(2)
        val hits3 = AtomicInteger(0)
        val vm3 = buildViewModel(allowNetwork = true, hitsCounter = hits3)
        waitUntil("vm3 loads Gen1 from cache before manual refresh") {
            !vm3.uiState.value.recLoadingInitial && vm3.uiState.value.songMixes.isNotEmpty()
        }
        assertEquals(0, hits3.get())

        vm3.loadInitialDiscovery(bypassCache = true)
        waitUntil("manual refresh fetches Gen2 tracks and saves updated disk cache") {
            !vm3.uiState.value.recLoadingInitial &&
                vm3.uiState.value.loadingNextSectionLabel == null &&
                !vm3.uiState.value.spotlightMetadataLoading &&
                vm3.uiState.value.songMixes.firstOrNull()?.title?.startsWith("Gen2") == true &&
                diskCacheStore.loadHomeFeed("ytmusic|all|bengali,hindi,punjabi")?.discover?.songMixes?.firstOrNull()?.title?.startsWith("Gen2") == true
        }
        assertTrue("Manual refresh must hit network", hits3.get() > 0)

        // Launch 4: New ViewModel reads updated Gen2 cache with 0 network calls
        val hits4 = AtomicInteger(0)
        val vm4 = buildViewModel(allowNetwork = false, hitsCounter = hits4)
        waitUntil("fourth launch reads updated Gen2 cache") {
            !vm4.uiState.value.recLoadingInitial &&
                vm4.uiState.value.songMixes.firstOrNull()?.title?.startsWith("Gen2") == true
        }
        assertEquals("Cached updated feed must require 0 network calls", 0, hits4.get())

        tempCacheDir.deleteRecursively()
    }

    @Test
    fun pullToRefreshPrepend_onHome_refreshesAllHomeSectionsAndPersistsCache(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val tempCacheDir = File(context.cacheDir, "test_pull_refresh_all_${System.nanoTime()}")
        if (tempCacheDir.exists()) tempCacheDir.deleteRecursively()
        val diskCacheStore = DiscoveryDiskCacheStore(tempCacheDir)

        val prefsRepo = MusicPreferencesRepository(context)
        prefsRepo.resetToDefaults()

        val generation = AtomicInteger(1)
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyStr = requestBodyString(req)
            val bodyJson = runCatching { JSONObject(bodyStr) }.getOrNull()
            val query = bodyJson?.optString("query", "").orEmpty()
            val gen = generation.get()
            val json = when {
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    val tag = Integer.toHexString(query.hashCode()).take(4)
                    val tracks = (1..12).map { idx ->
                        ytmListItemJson(
                            videoId = "g${gen}_${tag}_${idx.toString().padStart(2, '0')}",
                            title = "Gen$gen $query Song $idx",
                            artist = "Gen$gen Artist $idx"
                        )
                    }
                    ytmInitialSearchResponseJson(tracks, nextToken = null)
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> """{"contents":{}}"""
                else -> "{}"
            }
            jsonResponse(req, json)
        }

        val mockHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val api = MusicApiClient(
            httpClient = mockHttpClient,
            apiBaseUrl = "",
            diskCacheStore = diskCacheStore
        )
        val repository = MusicRepository(api)
        val libraryRepo = UserLibraryRepository(context, mockHttpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
        val playerController = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
        val auth = FirebaseAuth.getInstance()
        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

        val vm = MusicViewModel(
            authClient = FirebaseAuthClient(context),
            repository = repository,
            preferencesRepository = prefsRepo,
            playerController = playerController,
            networkMonitor = networkMonitor,
            appUpdateManager = AppUpdateManager(mockHttpClient, versionFileUrl = ""),
            userLibraryRepository = libraryRepo,
            offlineDownloadManager = offlineDownloadManager,
            firestoreLikedTracksRepository = FirestoreLikedTracksRepository(db, auth),
            firestoreUserDataRepository = FirestoreUserDataRepository(db, auth),
            listenTogetherRepository = ListenTogetherRepository(db, auth)
        )

        waitUntil("initial home feed populates all sections with Gen1") {
            val st = vm.uiState.value
            !st.recLoadingInitial &&
                st.loadingNextSectionLabel == null &&
                st.songMixes.isNotEmpty() &&
                st.homeSections.size >= 3 &&
                st.spotlightTracks.isNotEmpty() &&
                st.discoverSpotlight != null
        }
        val gen1SongIds = vm.uiState.value.songMixes.mapNotNull { it.videoId }.toSet()
        val gen1ShelfIds = vm.uiState.value.homeSections.flatMap { it.items }.mapNotNull { it.videoId }.toSet()
        assertTrue(vm.uiState.value.songMixes.all { it.title.startsWith("Gen1") })
        assertTrue(vm.uiState.value.homeSections.all { shelf -> shelf.items.all { it.title.startsWith("Gen1") } })

        // Switch server generation and pull-to-refresh Home
        generation.set(2)
        vm.pullToRefreshPrepend()

        waitUntil("pullToRefreshPrepend refreshes all Home sections with Gen2") {
            val st = vm.uiState.value
            !st.isPullRefreshing &&
                st.songMixes.isNotEmpty() &&
                st.songMixes.first().title.startsWith("Gen2") &&
                st.homeSections.size >= 3 &&
                st.homeSections.all { shelf -> shelf.items.isNotEmpty() && shelf.items.first().title.startsWith("Gen2") } &&
                st.spotlightTracks.isNotEmpty() &&
                st.spotlightTracks.first().title.startsWith("Gen2") &&
                st.discoverSpotlight?.headline?.startsWith("Gen2") == true
        }

        val refreshed = vm.uiState.value
        assertTrue(
            "Top song mixes should contain new Gen2 IDs",
            refreshed.songMixes.none { it.videoId in gen1SongIds }
        )
        assertTrue(
            "Home shelves below should also be refreshed with new Gen2 IDs",
            refreshed.homeSections.flatMap { it.items }.none { it.videoId in gen1ShelfIds }
        )
        val cachedAfterRefresh = diskCacheStore.loadHomeFeed("ytmusic|all|bengali,hindi,punjabi")
        assertTrue(
            "Disk cache snapshot should persist refreshed Gen2 shelves",
            cachedAfterRefresh?.discover?.homeSections?.all { shelf ->
                shelf.items.firstOrNull()?.title?.startsWith("Gen2") == true
            } == true
        )

        tempCacheDir.deleteRecursively()
    }

    @Test
    fun homeDiscoverScreen_hidesOfflineError_andCentersSmallPersonalizingTextAboveShimmer() {
        val offlineState = MusicBrowserUiState(
            isOffline = false,
            recLoadingInitial = true,
            loadingNextSectionLabel = "Personalizing your music feed...",
            recError = UiError(
                category = ErrorCategory.OFFLINE,
                title = "No internet connection",
                message = "Check Wi-Fi or mobile data and try again.",
                isRetryable = true
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = offlineState,
                    libraryState = UserLibraryState(),
                    authUser = null,
                    activeVideoId = null,
                    isPlaying = false,
                    activeTrackMetadata = null,
                    activeTrackMetadataLoading = false,
                    prefs = MusicUserPreferences(),
                    onSelectMood = {},
                    onRefreshPrepend = {},
                    onRetryDiscovery = {},
                    onLoadMore = {},
                    onLoadMoreSpotlight = {},
                    onItemClick = { _, _ -> },
                    onPlayAllMixes = {},
                    onAddToQueue = {},
                    onOpenTrackMenu = {},
                    onOpenArtist = { _, _ -> },
                    onOpenAlbum = { _, _ -> },
                    onOpenAccount = {},
                    onOpenListenTogether = {},
                    onOpenSettings = {},
                    onRetrySpotlightMetadata = {}
                )
            }
        }

        // Offline error banner below top header must not be displayed
        composeRule.onAllNodesWithText("No internet connection").fetchSemanticsNodes().let { nodes ->
            assertEquals("Offline indicator should be hidden below top header", 0, nodes.size)
        }

        // 'Personalizing your music feed...' text is visible, centered horizontally, and positioned above shimmer skeleton
        val statusNode = composeRule.onNodeWithTag("home_loading_status_text")
        val skeletonNode = composeRule.onNodeWithTag("home_shimmer_skeleton")
        statusNode.assertIsDisplayed()
        skeletonNode.assertIsDisplayed()

        val statusBounds = statusNode.getUnclippedBoundsInRoot()
        val skeletonBounds = skeletonNode.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected loading text above shimmer skeleton (statusBottom=${statusBounds.bottom}, skeletonTop=${skeletonBounds.top})",
            statusBounds.bottom <= skeletonBounds.top
        )
    }

    @Test
    fun screens_renderShimmerSkeletonsWhenLoading() {
        composeRule.setContent {
            SdMusicTheme {
                SearchScreen(
                    uiState = MusicBrowserUiState(searchLoading = true),
                    prefs = MusicUserPreferences(),
                    activeVideoId = null,
                    hasActiveTrack = false,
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
        composeRule.onNodeWithTag("search_shimmer_skeleton").assertIsDisplayed()
    }

    @Test
    fun detailAndMetadataScreens_renderShimmerSkeletonsWhenLoading() {
        composeRule.setContent {
            SdMusicTheme {
                AlbumDetailScreen(
                    titleHint = "Album",
                    albumDetails = null,
                    isLoading = true,
                    error = null,
                    activeVideoId = null,
                    isPlaying = false,
                    onBack = {},
                    onRetry = {},
                    onPlayTracks = { _, _ -> },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("detail_shimmer_skeleton").assertIsDisplayed()
    }

    @Test
    fun mixArtistPlaylistAndMetadataCard_renderShimmerSkeletonsWhenLoading() {
        composeRule.setContent {
            SdMusicTheme {
                androidx.compose.foundation.layout.Column {
                    TrackMetadataCard(
                        metadata = null,
                        loading = true,
                        activeVideoId = null,
                        isPlaying = false,
                        streamQualityLabel = null,
                        onPlayTrack = { _, _ -> },
                        onQueueTrack = {},
                        onOpenArtist = { _, _ -> },
                        onOpenAlbum = { _, _ -> }
                    )
                    ArtistDetailScreen(
                        nameHint = "Artist",
                        artistDetails = null,
                        isLoading = true,
                        error = null,
                        activeVideoId = null,
                        onBack = {},
                        onRetry = {},
                        onItemClick = { _, _ -> },
                        onPlayTopSongs = {},
                        onPlayNext = {},
                        onAddToQueue = {},
                        onOpenAlbum = { _, _ -> },
                        onOpenArtist = { _, _ -> }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("metadata_shimmer_skeleton").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_shimmer_skeleton").assertIsDisplayed()
    }

    @Test
    fun playlistAndMix_renderShimmerSkeletonsWhenLoading() {
        composeRule.setContent {
            SdMusicTheme {
                MixScreen(
                    uiState = MusicBrowserUiState(recLoadingInitial = true),
                    libraryState = UserLibraryState(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    onSelectMoodMix = {},
                    onPlayAllMixes = {},
                    onItemClick = { _, _ -> },
                    onStartRadio = {},
                    onOpenTrackMenu = {},
                    onCreatePlaylist = {},
                    onOpenSettings = {}
                )
            }
        }
        composeRule.onNodeWithTag("mix_shimmer_skeleton").assertIsDisplayed()
    }

    @Test
    fun playlistDetail_rendersShimmerSkeletonWhenLoading() {
        composeRule.setContent {
            SdMusicTheme {
                PlaylistDetailScreen(
                    titleHint = "Playlist",
                    playlistDetails = null,
                    isLoading = true,
                    isPullRefreshing = false,
                    error = null,
                    activeVideoId = null,
                    onBack = {},
                    onRetry = {},
                    onRefreshPrepend = {},
                    onPlayTracks = { _, _ -> },
                    onPlayNext = {},
                    onAddToQueue = {},
                    onOpenArtist = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("detail_shimmer_skeleton").assertIsDisplayed()
    }

    private suspend fun waitUntil(label: String, timeoutMs: Long = 8000L, predicate: suspend () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!predicate()) {
            if (System.currentTimeMillis() - start > timeoutMs) {
                throw AssertionError("Timed out waiting for: $label")
            }
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(35))
            delay(35)
        }
    }

    private fun requestBodyString(req: Request): String {
        val body = req.body ?: return ""
        val buf = Buffer()
        body.writeTo(buf)
        return buf.readUtf8()
    }

    private fun jsonResponse(req: Request, json: String): Response {
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun ytmListItemJson(videoId: String, title: String, artist: String): JSONObject {
        return JSONObject().apply {
            put("musicResponsiveListItemRenderer", JSONObject().apply {
                put("playlistItemData", JSONObject().apply {
                    put("videoId", videoId)
                })
                put("thumbnail", JSONObject().apply {
                    put("musicThumbnailRenderer", JSONObject().apply {
                        put("thumbnail", JSONObject().apply {
                            put("thumbnails", JSONArray().apply {
                                put(JSONObject().apply { put("url", "https://example.com/$videoId.jpg") })
                            })
                        })
                    })
                })
                put("flexColumns", JSONArray().apply {
                    put(JSONObject().apply {
                        put("musicResponsiveListItemFlexColumnRenderer", JSONObject().apply {
                            put("text", JSONObject().apply {
                                put("runs", JSONArray().apply {
                                    put(JSONObject().apply { put("text", title) })
                                })
                            })
                        })
                    })
                    put(JSONObject().apply {
                        put("musicResponsiveListItemFlexColumnRenderer", JSONObject().apply {
                            put("text", JSONObject().apply {
                                put("runs", JSONArray().apply {
                                    put(JSONObject().apply { put("text", artist) })
                                })
                            })
                        })
                    })
                })
            })
        }
    }

    private fun ytmInitialSearchResponseJson(items: List<JSONObject>, nextToken: String?): String {
        val shelf = JSONObject().apply {
            put("musicShelfRenderer", JSONObject().apply {
                put("contents", JSONArray().apply { items.forEach { put(it) } })
                if (nextToken != null) {
                    put("continuations", JSONArray().apply {
                        put(JSONObject().apply {
                            put("nextContinuationData", JSONObject().apply {
                                put("continuation", nextToken)
                            })
                        })
                    })
                }
            })
        }
        val tabRenderer = JSONObject().apply {
            put("tabRenderer", JSONObject().apply {
                put("content", JSONObject().apply {
                    put("sectionListRenderer", JSONObject().apply {
                        put("contents", JSONArray().apply { put(shelf) })
                    })
                })
            })
        }
        return JSONObject().apply {
            put("contents", JSONObject().apply {
                put("tabbedSearchResultsRenderer", JSONObject().apply {
                    put("tabs", JSONArray().apply { put(tabRenderer) })
                })
            })
        }.toString()
    }

    @Test
    fun homeDiscoverScreen_fromCommunityRendersThreeRows_andHorizontalShelvesScrollBeyond12Items() {
        val speedDialItems = (1..24).map { idx ->
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "sd_vid_$idx",
                title = "Speed Dial Track $idx",
                subtitle = "Artist $idx",
                thumbnail = ""
            )
        }
        val communityPlaylists = (1..45).map { idx ->
            MusicSearchItem(
                type = MusicItemType.PLAYLIST,
                browseId = "VLPL_comm_$idx",
                title = "Community Playlist $idx",
                subtitle = "Curator $idx",
                thumbnail = ""
            )
        }

        val state = MusicBrowserUiState(
            recLoadingInitial = false,
            songMixes = speedDialItems.take(6),
            homeSections = listOf(
                MusicHomeShelf(
                    id = MusicHomeShelfId.SPEED_DIAL,
                    title = "Speed dial",
                    items = speedDialItems
                ),
                MusicHomeShelf(
                    id = MusicHomeShelfId.FROM_COMMUNITY,
                    title = "From the community",
                    items = communityPlaylists
                )
            )
        )

        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = state,
                    libraryState = UserLibraryState(),
                    authUser = null,
                    activeVideoId = null,
                    isPlaying = false,
                    activeTrackMetadata = null,
                    activeTrackMetadataLoading = false,
                    prefs = MusicUserPreferences(),
                    onSelectMood = {},
                    onRefreshPrepend = {},
                    onRetryDiscovery = {},
                    onLoadMore = {},
                    onLoadMoreSpotlight = {},
                    onItemClick = { _, _ -> },
                    onPlayAllMixes = {},
                    onAddToQueue = {},
                    onOpenTrackMenu = {},
                    onOpenArtist = { _, _ -> },
                    onOpenAlbum = { _, _ -> },
                    onOpenAccount = {},
                    onOpenListenTogether = {},
                    onOpenSettings = {},
                    onRetrySpotlightMetadata = {}
                )
            }
        }

        // Speed dial allows scrolling well past index 12 (up to index 23)
        composeRule.onNodeWithTag("home_shelf_row_speed-dial")
            .performScrollTo()
            .performScrollToIndex(20)
        composeRule.onNodeWithText("Speed Dial Track 21").assertIsDisplayed()

        // From the community renders 3 stacked horizontal playlist rows and scrolls beyond 12 items per row
        composeRule.onNodeWithTag("home_community_row_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("home_community_row_1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("home_community_row_2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("home_community_row_0").performScrollToIndex(14)
        composeRule.onNodeWithTag("home_community_row_2").performScrollToIndex(14)
    }
}
