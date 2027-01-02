package com.sdmusic.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Binder
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.player.SdMusicPlaybackService
import com.sdmusic.app.ui.viewmodel.MusicScreen
import com.sdmusic.app.ui.viewmodel.MusicViewModel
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LandscapeDockedNavigationPersistenceTest {

    private fun createViewModel(context: Context): MusicViewModel {
        Shadows.shadowOf(context as Application).setComponentNameAndServiceForBindService(
            ComponentName(context, SdMusicPlaybackService::class.java),
            Binder()
        )
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val mockHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val diskCacheStore = DiscoveryDiskCacheStore(
            File(context.cacheDir, "docked_nav_test_${System.nanoTime()}")
        )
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
            preferencesRepository = MusicPreferencesRepository(context),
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

    @Test
    fun landscapeDockedMode_keepsNowPlayingAcrossTabsUntilClosed() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = createViewModel(context)
        val track = QueueTrack(
            videoId = "nav_persist_1",
            title = "Saiyaara",
            artist = "Shreya Ghoshal",
            thumbnail = "",
            duration = "3:03",
            durationSeconds = 183
        )

        vm.autoOpenPlayerOnPlay = false
        vm.preserveNowPlayingInStack = true
        vm.playTracksQueue(listOf(track), startIndex = 0)
        assertTrue(vm.uiState.value.navStack.none { it is MusicScreen.NowPlaying })

        vm.openNowPlaying()
        assertEquals(listOf(MusicScreen.Home, MusicScreen.NowPlaying), vm.uiState.value.navStack)

        vm.openMixTab()
        assertEquals(listOf(MusicScreen.NowPlaying, MusicScreen.Mix), vm.uiState.value.navStack)

        vm.openAnalyticsTab()
        assertEquals(listOf(MusicScreen.NowPlaying, MusicScreen.Analytics), vm.uiState.value.navStack)

        vm.openLibraryTab()
        assertEquals(listOf(MusicScreen.NowPlaying, MusicScreen.Library), vm.uiState.value.navStack)

        vm.openSearchScreen()
        assertEquals(
            listOf(MusicScreen.NowPlaying, MusicScreen.Library, MusicScreen.Search),
            vm.uiState.value.navStack
        )

        assertTrue(vm.navigateBack())
        assertEquals(listOf(MusicScreen.NowPlaying, MusicScreen.Library), vm.uiState.value.navStack)

        assertTrue(vm.navigateBack())
        assertEquals(listOf(MusicScreen.NowPlaying, MusicScreen.Home), vm.uiState.value.navStack)

        vm.openMixTab()
        vm.openNowPlaying()
        assertEquals(
            "openNowPlaying should deduplicate NowPlaying entries",
            1,
            vm.uiState.value.navStack.count { it is MusicScreen.NowPlaying }
        )
        assertEquals(listOf(MusicScreen.Mix, MusicScreen.NowPlaying), vm.uiState.value.navStack)

        vm.openAnalyticsTab()
        vm.closeNowPlaying()
        assertEquals(listOf(MusicScreen.Analytics), vm.uiState.value.navStack)
        assertFalse(vm.uiState.value.navStack.any { it is MusicScreen.NowPlaying })
    }

    @Test
    fun landscapeDockedMode_backFromHome_closesDockedPlayerCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = createViewModel(context)
        val track = QueueTrack(
            videoId = "nav_persist_2",
            title = "Song Two",
            artist = "Artist",
            thumbnail = "",
            duration = "2:45",
            durationSeconds = 165
        )

        vm.preserveNowPlayingInStack = true
        vm.playTracksQueue(listOf(track), startIndex = 0)
        vm.openMixTab()
        vm.openNowPlaying()
        vm.openHomeTab()
        assertEquals(listOf(MusicScreen.NowPlaying, MusicScreen.Home), vm.uiState.value.navStack)

        assertTrue(vm.navigateBack())
        assertEquals(listOf(MusicScreen.Home), vm.uiState.value.navStack)
    }

    @Test
    fun portraitMode_switchingTabsClosesNowPlaying() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = createViewModel(context)
        val track = QueueTrack(
            videoId = "nav_persist_3",
            title = "Song Three",
            artist = "Artist",
            thumbnail = "",
            duration = "3:15",
            durationSeconds = 195
        )

        vm.preserveNowPlayingInStack = false
        vm.playTracksQueue(listOf(track), startIndex = 0)
        vm.openNowPlaying()
        assertTrue(vm.uiState.value.navStack.any { it is MusicScreen.NowPlaying })

        vm.openMixTab()
        assertEquals(listOf(MusicScreen.Mix), vm.uiState.value.navStack)
    }
}
