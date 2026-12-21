package com.sdmusic.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.firestore.ListenTogetherSessionStore
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.data.update.AppUpdateManager
import com.sdmusic.app.player.ListenTogetherSessionManager
import com.sdmusic.app.player.MusicPlayerController
import kotlinx.coroutines.Dispatchers
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class SdMusicApplication : Application(), ImageLoaderFactory {

    lateinit var sharedHttpClient: OkHttpClient
        private set

    lateinit var networkMonitor: NetworkMonitor
        private set

    val authClient: FirebaseAuthClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FirebaseAuthClient(this)
    }

    val firestoreLikedTracksRepository: FirestoreLikedTracksRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FirestoreLikedTracksRepository(this)
    }

    val firestoreUserDataRepository: FirestoreUserDataRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FirestoreUserDataRepository(this)
    }

    val listenTogetherRepository: ListenTogetherRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ListenTogetherRepository(this)
    }

    val listenTogetherSessionStore: ListenTogetherSessionStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ListenTogetherSessionStore(this)
    }

    val listenTogetherSessionManager: ListenTogetherSessionManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ListenTogetherSessionManager(
            listenTogetherRepository = listenTogetherRepository,
            playerController = playerController,
            networkMonitor = networkMonitor,
            authClient = authClient,
            sessionStore = listenTogetherSessionStore
        )
    }

    val preferencesRepository: MusicPreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MusicPreferencesRepository(this)
    }

    val discoveryDiskCacheStore: DiscoveryDiskCacheStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        DiscoveryDiskCacheStore(File(filesDir, "sd_discovery_cache"))
    }

    val musicRepository: MusicRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val apiHttpClient = sharedHttpClient.newBuilder()
            .connectTimeout(MusicApiClient.API_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(MusicApiClient.API_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(MusicApiClient.API_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .cache(Cache(File(cacheDir, "okhttp_api_cache"), 16L * 1024L * 1024L))
            .build()
        MusicRepository(
            api = MusicApiClient(
                httpClient = apiHttpClient,
                diskCacheStore = discoveryDiskCacheStore
            ),
            appContext = this,
            streamHttpClient = sharedHttpClient
        )
    }

    val userLibraryRepository: UserLibraryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UserLibraryRepository(this, sharedHttpClient)
    }

    val offlineDownloadManager: OfflineDownloadManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OfflineDownloadManager(this, sharedHttpClient, musicRepository, userLibraryRepository)
    }

    val playerController: MusicPlayerController by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        MusicPlayerController(
            context = this,
            repository = musicRepository,
            networkMonitor = networkMonitor,
            offlineDownloadManager = offlineDownloadManager
        )
    }

    val appUpdateManager: AppUpdateManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppUpdateManager(sharedHttpClient, appContext = this)
    }

    override fun onCreate() {
        super.onCreate()

        networkMonitor = NetworkMonitor(this)

        val httpDispatcher = Dispatcher().apply {
            maxRequests = 40
            maxRequestsPerHost = 10
        }
        sharedHttpClient = OkHttpClient.Builder()
            .dispatcher(httpDispatcher)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .followRedirects(true)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    override fun newImageLoader(): ImageLoader {
        val imageHttpClient = sharedHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
            .fetcherDispatcher(Dispatchers.IO)
            .decoderDispatcher(Dispatchers.Default)
            .transformationDispatcher(Dispatchers.Default)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_image_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .allowRgb565(false)
            .respectCacheHeaders(false)
            .crossfade(100)
            .build()
    }
}
