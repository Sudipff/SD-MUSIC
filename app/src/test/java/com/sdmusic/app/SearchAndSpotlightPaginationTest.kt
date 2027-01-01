package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Binder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sdmusic.app.player.SdMusicPlaybackService
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.UserLibraryState
import com.sdmusic.app.data.model.*
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.prefs.MusicUserPreferences
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.ui.screens.HomeDiscoverScreen
import com.sdmusic.app.ui.screens.SearchScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import com.sdmusic.app.ui.viewmodel.MusicBrowserUiState
import com.sdmusic.app.ui.viewmodel.MusicScreen
import com.sdmusic.app.ui.viewmodel.MusicViewModel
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class SearchAndSpotlightPaginationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rankSearchResults_prioritizesSongsBySearchedArtistAndNameAtTop() {
        val items = listOf(
            MusicSearchItem(
                type = MusicItemType.PLAYLIST,
                playlistId = "PL_ARIJIT",
                title = "Best of Arijit Singh",
                subtitle = "Playlist · 50 songs"
            ),
            MusicSearchItem(
                type = MusicItemType.ALBUM,
                browseId = "MPREb_ALBUM1",
                title = "Arijit Singh Hits",
                subtitle = "Album · Arijit Singh"
            ),
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "vid_jukebox01",
                title = "Arijit Singh Nonstop Jukebox 1 Hour",
                subtitle = "Various Artists",
                artists = listOf(MusicArtistRef("Various Artists"))
            ),
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "vid_exact001",
                title = "Tum Hi Ho",
                subtitle = "Arijit Singh",
                artists = listOf(MusicArtistRef("Arijit Singh"))
            ),
            MusicSearchItem(
                type = MusicItemType.VIDEO,
                videoId = "vid_video001",
                title = "Tum Hi Ho Live Video",
                subtitle = "T-Series",
                artists = listOf(MusicArtistRef("T-Series"))
            )
        )

        val rankedByArtist = MusicViewModel.rankSearchResults(items, "Arijit Singh", "")
        assertEquals("vid_exact001", rankedByArtist.first().videoId)
        assertEquals(MusicItemType.SONG, rankedByArtist.first().type)
        assertTrue(
            rankedByArtist.indexOfFirst { it.videoId == "vid_exact001" } <
                rankedByArtist.indexOfFirst { it.videoId == "vid_jukebox01" }
        )

        val rankedBySongName = MusicViewModel.rankSearchResults(items, "Tum Hi Ho", "")
        assertEquals("vid_exact001", rankedBySongName.first().videoId)
    }

    @Test
    fun mergeRankedWithRelatedSongs_placesRelatedSongsAfterDirectMatchAheadOfVariantsAndPlaylists() {
        val rankedDirect = listOf(
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "vid_exact001",
                title = "Tum Hi Ho",
                subtitle = "Arijit Singh",
                artists = listOf(MusicArtistRef("Arijit Singh"))
            ),
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "vid_slowed01",
                title = "Tum Hi Ho (Slowed Reverb)",
                subtitle = "Lofi Mix"
            ),
            MusicSearchItem(
                type = MusicItemType.PLAYLIST,
                playlistId = "PL_AASH2",
                title = "Tum Hi Ho Playlist",
                subtitle = "Playlist"
            )
        )
        val related = (1..14).map { idx ->
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "vid_rel_${idx.toString().padStart(2, '0')}",
                title = "Related Song $idx",
                subtitle = "Arijit Singh",
                artists = listOf(MusicArtistRef("Arijit Singh"))
            )
        } + listOf(
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "vid_exact001",
                title = "Tum Hi Ho",
                subtitle = "Duplicate"
            ),
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "vid_hidden01",
                title = "Hidden Track",
                subtitle = "Blocked Artist"
            )
        )

        val merged = MusicViewModel.mergeRankedWithRelatedSongs(
            rankedDirect = rankedDirect,
            relatedSongs = related,
            hiddenIds = setOf("vid_hidden01")
        )

        assertEquals("vid_exact001", merged.first().videoId)
        val firstTwelve = merged.take(12)
        assertEquals(12, firstTwelve.size)
        assertTrue(firstTwelve.all { it.type == MusicItemType.SONG && it.videoId != "vid_slowed01" })
        assertTrue(merged.none { it.videoId == "vid_hidden01" })
        assertEquals(merged.size, merged.map { MusicViewModel.searchItemKey(it) }.distinct().size)
        assertTrue(
            merged.indexOfFirst { it.videoId == "vid_rel_11" } <
                merged.indexOfFirst { it.videoId == "vid_slowed01" }
        )
    }

    @Test
    fun musicApiClient_parsesContinuationTokensAndLoadsMoreWithout40Cap() = runBlocking {
        val page1Tracks = (1..25).map { idx ->
            ytmListItemJson(
                videoId = "vid_page1_${idx.toString().padStart(2, '0')}",
                title = "Track $idx",
                artist = "Arijit Singh"
            )
        }
        val page2Tracks = (26..35).map { idx ->
            ytmListItemJson(
                videoId = "vid_page2_${idx.toString().padStart(2, '0')}",
                title = "Track $idx",
                artist = "Arijit Singh"
            )
        }

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyStr = requestBodyString(req)
            val json = when {
                url.contains("/api/search") -> """{"results":[]}"""
                url.contains("ctoken=NEXT_PAGE_TOKEN") || bodyStr.contains("NEXT_PAGE_TOKEN") -> {
                    ytmContinuationResponseJson(page2Tracks, nextToken = "SECOND_PAGE_TOKEN")
                }
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    ytmInitialSearchResponseJson(page1Tracks, nextToken = "NEXT_PAGE_TOKEN")
                }
                else -> "{}"
            }
            jsonResponse(req, json)
        }

        val api = MusicApiClient(
            httpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
            apiBaseUrl = ""
        )

        val page1 = api.searchYouTubeMusic("Arijit Singh", filter = "songs", bypassCache = true)
        assertEquals(25, page1.results.size)
        assertEquals("NEXT_PAGE_TOKEN", page1.continuationToken)
        assertTrue(page1.hasMore)

        val page2 = api.searchYouTubeMusicMore("Arijit Singh", filter = "songs", continuationToken = page1.continuationToken)
        assertEquals(10, page2.results.size)
        assertEquals("SECOND_PAGE_TOKEN", page2.continuationToken)
        assertTrue(page2.hasMore)
    }

    @Test
    fun viewModel_submitSearchStaysOnSearchScreen_andSeeMoreAppendsSearchAndSpotlightTracks() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val initialSearchItems = (1..25).map { idx ->
            ytmListItemJson(
                videoId = "srch_p1_${idx.toString().padStart(2, '0')}",
                title = "Melody $idx",
                artist = "Arijit Singh"
            )
        }
        val nextSearchItems = (26..35).map { idx ->
            ytmListItemJson(
                videoId = "srch_p2_${idx.toString().padStart(2, '0')}",
                title = "Melody $idx",
                artist = "Arijit Singh"
            )
        }

        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyStr = requestBodyString(req)
            val bodyJson = runCatching { JSONObject(bodyStr) }.getOrNull()
            val query = bodyJson?.optString("query", "").orEmpty()
            val json = when {
                url.contains("ctoken=SRCH_CONT_1") || bodyStr.contains("SRCH_CONT_1") -> {
                    ytmContinuationResponseJson(nextSearchItems, nextToken = null)
                }
                url.contains("music.youtube.com/youtubei/v1/search") && query.contains("arijit", ignoreCase = true) -> {
                    ytmInitialSearchResponseJson(initialSearchItems, nextToken = "SRCH_CONT_1")
                }
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    val tag = Integer.toHexString(query.hashCode()).take(4)
                    val feedTracks = (1..12).map { idx ->
                        ytmListItemJson(
                            videoId = "feed_${tag}_${idx.toString().padStart(2, '0')}",
                            title = "$query Song $idx",
                            artist = "Feed Artist $idx"
                        )
                    }
                    ytmInitialSearchResponseJson(feedTracks, nextToken = null)
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> """{"contents":{}}"""
                else -> "{}"
            }
            jsonResponse(req, json)
        }

        val mockHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val api = MusicApiClient(
            httpClient = mockHttpClient,
            apiBaseUrl = ""
        )
        val repository = MusicRepository(api)
        val prefsRepo = MusicPreferencesRepository(context)
        prefsRepo.resetToDefaults()
        val libraryRepo = UserLibraryRepository(context, mockHttpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
        val playerController = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
        val auth = FirebaseAuth.getInstance()
        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

        val viewModel = MusicViewModel(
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

        // Wait for initial discovery feed to populate
        waitUntil("initial discovery") {
            !viewModel.uiState.value.recLoadingInitial && viewModel.uiState.value.spotlightTracks.isNotEmpty()
        }
        val initialSpotlightCount = viewModel.uiState.value.spotlightTracks.size
        assertTrue("Expected initial spotlight tracks to be seeded", initialSpotlightCount > 0)

        // Clicking Spotlight 'See More' loads and appends next set of tracks
        viewModel.loadMoreSpotlightTracks()
        waitUntil("spotlight loadMore") {
            !viewModel.uiState.value.spotlightLoadingMore && viewModel.uiState.value.spotlightTracks.size > initialSpotlightCount
        }
        assertTrue(
            "Expected spotlightTracks to grow after loadMoreSpotlightTracks",
            viewModel.uiState.value.spotlightTracks.size > initialSpotlightCount
        )

        // Open search and submit search -> navigates to dedicated SearchResults page
        viewModel.openSearchScreen()
        assertEquals(MusicScreen.Search, viewModel.uiState.value.currentScreen)

        viewModel.submitSearch("Arijit Singh")
        assertEquals(MusicScreen.SearchResults("Arijit Singh"), viewModel.uiState.value.currentScreen)

        waitUntil("initial search") {
            !viewModel.uiState.value.searchLoading && viewModel.uiState.value.searchResults.isNotEmpty()
        }
        assertEquals(MusicScreen.SearchResults("Arijit Singh"), viewModel.uiState.value.currentScreen)
        assertEquals(12, viewModel.uiState.value.searchResults.size)
        assertTrue(viewModel.uiState.value.searchHasMore)

        // Clicking Search 'See More' appends next songs without duplicates
        viewModel.loadMoreSearchResults()
        waitUntil("search loadMore 1") {
            !viewModel.uiState.value.searchLoadingMore && viewModel.uiState.value.searchResults.size > 12
        }
        assertEquals(24, viewModel.uiState.value.searchResults.size)
        assertTrue(viewModel.uiState.value.searchHasMore)

        viewModel.loadMoreSearchResults()
        waitUntil("search loadMore 2") {
            !viewModel.uiState.value.searchLoadingMore && viewModel.uiState.value.searchResults.size > 24
        }
        assertEquals(35, viewModel.uiState.value.searchResults.size)
        assertEquals(35, viewModel.uiState.value.searchResults.mapNotNull { it.videoId }.distinct().size)

        // Single Back press from SearchResults returns straight to Home (not intermediate empty Search)
        assertTrue(viewModel.navigateBack())
        assertEquals(MusicScreen.Home, viewModel.uiState.value.currentScreen)
        assertEquals("", viewModel.uiState.value.submittedQuery)
        assertFalse(viewModel.navigateBack())
    }

    @Test
    fun searchScreen_displaysSeeMoreButtonAndInvokesCallback() {
        val sampleResults = (1..4).map { idx ->
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "s_vid_$idx",
                title = "Song Title $idx",
                subtitle = "Arijit Singh",
                artists = listOf(MusicArtistRef("Arijit Singh"))
            )
        }
        var loadMoreClicks = 0

        composeRule.setContent {
            SdMusicTheme {
                SearchScreen(
                    uiState = MusicBrowserUiState(
                        searchQuery = "Arijit Singh",
                        submittedQuery = "Arijit Singh",
                        searchResults = sampleResults,
                        searchHasMore = true
                    ),
                    prefs = MusicUserPreferences(),
                    activeVideoId = null,
                    hasActiveTrack = false,
                    onBack = {},
                    onQueryChange = {},
                    onSubmitSearch = {},
                    onSelectFilter = {},
                    onLoadMore = { loadMoreClicks++ },
                    onItemClick = { _, _ -> },
                    onOpenTrackMenu = {}
                )
            }
        }

        composeRule.onNodeWithTag("search_results_list")
            .performScrollToNode(hasTestTag("search_see_more_button"))
        composeRule.onNodeWithTag("search_see_more_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertEquals(1, loadMoreClicks)
    }

    @Test
    fun homeDiscoverScreen_spotlightSeeMoreAppendsAndDisplaysNewTracks() {
        val initialTracks = (1..3).map { idx ->
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "sp_init_$idx",
                title = "Spotlight Initial $idx",
                subtitle = "Artist $idx",
                artists = listOf(MusicArtistRef("Artist $idx"))
            )
        }
        val extraTrack = MusicSearchItem(
            type = MusicItemType.SONG,
            videoId = "sp_more_1",
            title = "Newly Loaded Spotlight Track",
            subtitle = "Artist Next",
            artists = listOf(MusicArtistRef("Artist Next"))
        )
        var spotlightTracksState by mutableStateOf(initialTracks)

        composeRule.setContent {
            SdMusicTheme {
                HomeDiscoverScreen(
                    uiState = MusicBrowserUiState(
                        recLoadingInitial = false,
                        spotlightTracks = spotlightTracksState,
                        spotlightHasMore = true
                    ),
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
                    onLoadMoreSpotlight = {
                        spotlightTracksState = spotlightTracksState + extraTrack
                    },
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

        composeRule.onAllNodesWithText("Newly Loaded Spotlight Track").assertCountEquals(0)
        composeRule.onNodeWithTag("home_discover_lazy_column")
            .performScrollToNode(hasTestTag("home_spotlight_see_more_button"))
        composeRule.onNodeWithTag("home_spotlight_see_more_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_discover_lazy_column")
            .performScrollToNode(hasText("Newly Loaded Spotlight Track"))
        composeRule.onAllNodesWithText("Newly Loaded Spotlight Track").assertCountEquals(1)
    }

    @Test
    fun indexOfflineTracksForSearch_matchesTitleArtistAlbumAndRespectsFilters() {
        val offlinePool = listOf(
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "off_song_1",
                title = "Midnight Horizon",
                subtitle = "Nova Pulse",
                artists = listOf(MusicArtistRef("Nova Pulse")),
                album = MusicAlbumRef("Starlight EP")
            ),
            MusicSearchItem(
                type = MusicItemType.SONG,
                videoId = "off_song_2",
                title = "Ocean Breeze",
                subtitle = "Arjun Sen",
                artists = listOf(MusicArtistRef("Arjun Sen")),
                album = MusicAlbumRef("Monsoon Notes")
            )
        )

        val byTitle = MusicViewModel.indexOfflineTracksForSearch(offlinePool, "horizon", "")
        assertEquals(listOf("off_song_1"), byTitle.map { it.videoId })

        val byArtist = MusicViewModel.indexOfflineTracksForSearch(offlinePool, "arjun", "songs")
        assertEquals(listOf("off_song_2"), byArtist.map { it.videoId })

        val byAlbum = MusicViewModel.indexOfflineTracksForSearch(offlinePool, "starlight", "songs")
        assertEquals(listOf("off_song_1"), byAlbum.map { it.videoId })

        // Albums / Artists / Playlists filters exclude song-only offline entries
        assertTrue(MusicViewModel.indexOfflineTracksForSearch(offlinePool, "horizon", "albums").isEmpty())
        assertTrue(MusicViewModel.indexOfflineTracksForSearch(offlinePool, "horizon", "artists").isEmpty())
        assertTrue(MusicViewModel.indexOfflineTracksForSearch(offlinePool, "horizon", "playlists").isEmpty())

        // YouTube source uses "videos" as its primary track filter
        assertTrue(
            MusicViewModel.indexOfflineTracksForSearch(
                offlinePool,
                "horizon",
                "videos",
                MusicSearchSource.YTMUSIC
            ).isEmpty()
        )
        assertEquals(
            listOf("off_song_1"),
            MusicViewModel.indexOfflineTracksForSearch(
                offlinePool,
                "horizon",
                "videos",
                MusicSearchSource.YOUTUBE
            ).map { it.videoId }
        )
    }

    @Test
    fun viewModel_searchAndFilterIndexesOfflineDownloadedSongsBothOnlineAndOffline() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        // Mark network online initially
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val onlineTrack = ytmListItemJson("online_match_1", "Sunrise Road", "Online Band")
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val json = when {
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    ytmInitialSearchResponseJson(listOf(onlineTrack), nextToken = null)
                }
                url.contains("music.youtube.com/youtubei/v1/next") -> """{"contents":{}}"""
                else -> "{}"
            }
            jsonResponse(req, json)
        }

        val mockHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val api = MusicApiClient(httpClient = mockHttpClient, apiBaseUrl = "")
        val repository = MusicRepository(api)
        val prefsRepo = MusicPreferencesRepository(context)
        prefsRepo.resetToDefaults()
        val libraryRepo = UserLibraryRepository(context, mockHttpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
        val playerController = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
        val auth = FirebaseAuth.getInstance()
        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

        val viewModel = MusicViewModel(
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

        waitUntil("initial discovery") { !viewModel.uiState.value.recLoadingInitial }

        libraryRepo.saveOfflineTrack(
            OfflineTrack(
                track = QueueTrack(
                    videoId = "offline_dl_99",
                    title = "Sunrise Acoustic",
                    artist = "Offline Singer",
                    artists = listOf(MusicArtistRef("Offline Singer")),
                    album = MusicAlbumRef("Quiet Mornings")
                ),
                localPath = "/data/user/0/com.sdmusic.app/files/offline_tracks/offline_dl_99.m4a",
                sizeBytes = 2_000_000L
            )
        )

        // 1. Online search includes matching offline downloaded songs alongside online results
        viewModel.executeSearch("Sunrise")
        waitUntil("online search with offline match") {
            !viewModel.uiState.value.searchLoading && viewModel.uiState.value.searchResults.isNotEmpty()
        }
        val onlineIds = viewModel.uiState.value.searchResults.mapNotNull { it.videoId }
        assertTrue(onlineIds.contains("online_match_1"))
        assertTrue(onlineIds.contains("offline_dl_99"))

        // 2. Offline search & filter finds offline downloaded songs by album/artist/title without errors
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, ShadowNetworkCapabilities.newInstance())
        viewModel.onConnectivityChanged(false)
        viewModel.confirmConnectivityPrompt()
        assertTrue(viewModel.uiState.value.isOffline)

        viewModel.onSearchQueryChanged("Quiet Mornings")
        waitUntil("offline suggestions") { viewModel.uiState.value.suggestions.isNotEmpty() }
        assertTrue(viewModel.uiState.value.suggestions.any { it.contains("Quiet Mornings", ignoreCase = true) || it.contains("Sunrise Acoustic", ignoreCase = true) })

        viewModel.executeSearch("Quiet Mornings", filterOverride = "songs")
        waitUntil("offline filtered songs search") { !viewModel.uiState.value.searchLoading }
        assertEquals(null, viewModel.uiState.value.searchError)
        assertEquals(listOf("offline_dl_99"), viewModel.uiState.value.searchResults.map { it.videoId })

        // Switching to a non-song filter excludes song items cleanly without failing
        viewModel.onSearchFilterSelected("albums")
        waitUntil("offline albums filter") { !viewModel.uiState.value.searchLoading }
        assertEquals(null, viewModel.uiState.value.searchError)
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())

        // Switching back to "All" restores the offline downloaded track
        viewModel.onSearchFilterSelected("")
        waitUntil("offline all filter") {
            !viewModel.uiState.value.searchLoading && viewModel.uiState.value.searchResults.isNotEmpty()
        }
        assertEquals(listOf("offline_dl_99"), viewModel.uiState.value.searchResults.map { it.videoId })
    }

    @Test
    fun viewModel_homeRefreshResetsAllSeeMoreSectionsToInitialState() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val onlineCaps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(onlineCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(onlineCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, onlineCaps)

        var reqCounter = 0
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val bodyStr = requestBodyString(req)
            val query = runCatching { JSONObject(bodyStr).optString("query", "") }.getOrNull().orEmpty()
            val json = when {
                url.contains("music.youtube.com/youtubei/v1/search") -> {
                    reqCounter++
                    val tag = "r${reqCounter}_${Integer.toHexString(query.hashCode()).take(3)}"
                    val tracks = (1..12).map { idx ->
                        ytmListItemJson(
                            videoId = "${tag}_${idx.toString().padStart(2, '0')}",
                            title = "$query Song $idx",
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
        val api = MusicApiClient(httpClient = mockHttpClient, apiBaseUrl = "")
        val repository = MusicRepository(api)
        val prefsRepo = MusicPreferencesRepository(context)
        prefsRepo.resetToDefaults()
        val libraryRepo = UserLibraryRepository(context, mockHttpClient)
        val networkMonitor = NetworkMonitor(context)
        val offlineDownloadManager = OfflineDownloadManager(context, mockHttpClient, repository, libraryRepo)
        val playerController = MusicPlayerController(context, repository, networkMonitor, offlineDownloadManager)
        val auth = FirebaseAuth.getInstance()
        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

        val viewModel = MusicViewModel(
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

        waitUntil("initial discovery") {
            !viewModel.uiState.value.recLoadingInitial && viewModel.uiState.value.spotlightTracks.isNotEmpty()
        }
        val initialSpotlightCount = viewModel.uiState.value.spotlightTracks.size
        assertTrue(initialSpotlightCount in 1..8)
        assertTrue(viewModel.uiState.value.recBatches.isEmpty())

        // Expand both "See More Mixes" and "See More" (Spotlight) multiple times
        repeat(2) { round ->
            viewModel.loadMoreRecommendations()
            waitUntil("rec loadMore $round") {
                !viewModel.uiState.value.recLoadingMore && viewModel.uiState.value.recBatches.isNotEmpty()
            }
            val prevSpotlightCount = viewModel.uiState.value.spotlightTracks.size
            viewModel.loadMoreSpotlightTracks()
            waitUntil("spotlight loadMore $round") {
                !viewModel.uiState.value.spotlightLoadingMore && viewModel.uiState.value.spotlightTracks.size > prevSpotlightCount
            }
        }
        assertTrue(viewModel.uiState.value.recBatches.isNotEmpty())
        assertTrue(viewModel.uiState.value.spotlightTracks.size > initialSpotlightCount)

        // Refresh Home -> both "See More Mixes" batches & "See More" spotlight tracks reset immediately and stay reset
        viewModel.pullToRefreshPrepend()
        assertTrue("See More Mixes batches must clear immediately on refresh", viewModel.uiState.value.recBatches.isEmpty())
        assertTrue("Spotlight tracks must collapse back to <= 8 immediately on refresh", viewModel.uiState.value.spotlightTracks.size <= 8)

        waitUntil("home pull refresh complete") {
            !viewModel.uiState.value.isPullRefreshing
        }
        assertTrue("recBatches must remain empty after refresh completes", viewModel.uiState.value.recBatches.isEmpty())
        assertTrue("spotlightTracks must stay <= 8 after refresh completes", viewModel.uiState.value.spotlightTracks.size <= 8)
        assertTrue(viewModel.uiState.value.recHasMore)
        assertTrue(viewModel.uiState.value.spotlightHasMore)

        // Repeat expand -> refresh a second time to verify repeatability
        viewModel.loadMoreSpotlightTracks()
        waitUntil("spotlight loadMore after refresh") {
            !viewModel.uiState.value.spotlightLoadingMore && viewModel.uiState.value.spotlightTracks.size > 8
        }
        viewModel.pullToRefreshPrepend()
        waitUntil("second home pull refresh complete") {
            !viewModel.uiState.value.isPullRefreshing
        }
        assertTrue(viewModel.uiState.value.recBatches.isEmpty())
        assertTrue(viewModel.uiState.value.spotlightTracks.size <= 8)
        assertTrue(viewModel.uiState.value.recHasMore)
        assertTrue(viewModel.uiState.value.spotlightHasMore)
    }

    private suspend fun waitUntil(label: String, timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!predicate()) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() - start > timeoutMs) {
                throw AssertionError("Timed out waiting for: $label")
            }
            delay(30L)
        }
    }

    private fun requestBodyString(req: Request): String {
        val body = req.body ?: return ""
        val buf = Buffer()
        body.writeTo(buf)
        return buf.readUtf8()
    }

    private fun jsonResponse(req: Request, json: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun ytmListItemJson(videoId: String, title: String, artist: String): JSONObject {
        val titleCol = JSONObject().put(
            "musicResponsiveListItemFlexColumnRenderer",
            JSONObject().put(
                "text",
                JSONObject().put(
                    "runs",
                    JSONArray().put(
                        JSONObject()
                            .put("text", title)
                            .put("navigationEndpoint", JSONObject().put("watchEndpoint", JSONObject().put("videoId", videoId)))
                    )
                )
            )
        )
        val artistCol = JSONObject().put(
            "musicResponsiveListItemFlexColumnRenderer",
            JSONObject().put(
                "text",
                JSONObject().put(
                    "runs",
                    JSONArray()
                        .put(JSONObject().put("text", "Song"))
                        .put(JSONObject().put("text", " • "))
                        .put(JSONObject().put("text", artist))
                )
            )
        )
        return JSONObject().put(
            "musicResponsiveListItemRenderer",
            JSONObject()
                .put("playlistItemData", JSONObject().put("videoId", videoId))
                .put("flexColumns", JSONArray().put(titleCol).put(artistCol))
        )
    }

    private fun ytmInitialSearchResponseJson(items: List<JSONObject>, nextToken: String?): String {
        val contents = JSONArray()
        items.forEach { contents.put(it) }
        val shelf = JSONObject()
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Songs"))))
            .put("contents", contents)
        if (nextToken != null) {
            shelf.put(
                "continuations",
                JSONArray().put(
                    JSONObject().put(
                        "nextContinuationData",
                        JSONObject().put("continuation", nextToken)
                    )
                )
            )
        }
        return JSONObject().put(
            "contents",
            JSONObject().put(
                "tabbedSearchResultsRenderer",
                JSONObject().put(
                    "tabs",
                    JSONArray().put(
                        JSONObject().put(
                            "tabRenderer",
                            JSONObject().put(
                                "content",
                                JSONObject().put(
                                    "sectionListRenderer",
                                    JSONObject().put(
                                        "contents",
                                        JSONArray().put(JSONObject().put("musicShelfRenderer", shelf))
                                    )
                                )
                            )
                        )
                    )
                )
            )
        ).toString()
    }

    private fun ytmContinuationResponseJson(items: List<JSONObject>, nextToken: String?): String {
        val contents = JSONArray()
        items.forEach { contents.put(it) }
        val shelfCont = JSONObject()
            .put("title", JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Songs"))))
            .put("contents", contents)
        if (nextToken != null) {
            shelfCont.put(
                "continuations",
                JSONArray().put(
                    JSONObject().put(
                        "nextContinuationData",
                        JSONObject().put("continuation", nextToken)
                    )
                )
            )
        }
        return JSONObject().put(
            "continuationContents",
            JSONObject().put("musicShelfContinuation", shelfCont)
        ).toString()
    }
}
