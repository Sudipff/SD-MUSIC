package com.sdmusic.app

import android.app.Application
import android.content.ComponentCallbacks2
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.sdmusic.app.core.config.RuntimeConfigManager
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.core.security.RuntimeSecurityGuard
import com.sdmusic.app.core.security.SecurityPosture
import com.sdmusic.app.data.analytics.AnalyticsRepository
import com.sdmusic.app.data.analytics.local.AnalyticsDatabase
import com.sdmusic.app.data.auth.FirebaseAuthClient
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.firestore.FirestoreLikedTracksRepository
import com.sdmusic.app.data.firestore.FirestoreUserDataRepository
import com.sdmusic.app.data.firestore.ListenTogetherRepository
import com.sdmusic.app.data.firestore.ListenTogetherSessionStore
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.local.OfflineDownloadsDatabase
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
import okhttp3.brotli.BrotliInterceptor
import java.io.File
import java.util.concurrent.TimeUnit

class SdMusicApplication : Application(), ImageLoaderFactory {

    lateinit var sharedHttpClient: OkHttpClient
        private set

    lateinit var networkMonitor: NetworkMonitor
        private set

    lateinit var securityPosture: SecurityPosture
        private set

    lateinit var runtimeConfigManager: RuntimeConfigManager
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

    val collaborativeTasteRepository: com.sdmusic.app.data.firestore.CollaborativeTasteRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.sdmusic.app.data.firestore.CollaborativeTasteRepository(this)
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
            .addInterceptor(BrotliInterceptor)
            .cache(Cache(File(cacheDir, "okhttp_api_cache"), 16L * 1024L * 1024L))
            .build()
        MusicRepository(
            api = MusicApiClient(
                httpClient = apiHttpClient,
                gaanaApiBaseUrl = runtimeConfigManager.current().gaanaApiBaseUrl,
                diskCacheStore = discoveryDiskCacheStore
            ),
            appContext = this,
            streamHttpClient = sharedHttpClient
        )
    }

    val offlineDownloadsDatabase: OfflineDownloadsDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OfflineDownloadsDatabase.getInstance(this)
    }

    val userLibraryRepository: UserLibraryRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        UserLibraryRepository(
            context = this,
            httpClient = sharedHttpClient,
            offlineTrackDao = offlineDownloadsDatabase.offlineTrackDao()
        )
    }

    val analyticsDatabase: AnalyticsDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AnalyticsDatabase.getInstance(this)
    }

    val analyticsRepository: AnalyticsRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AnalyticsRepository(
            appContext = this,
            dao = analyticsDatabase.analyticsDao()
        )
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
        ).also { controller ->
            analyticsRepository.attachPlayerController(controller)
        }
    }

    val appUpdateManager: AppUpdateManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        AppUpdateManager(
            baseHttpClient = sharedHttpClient,
            versionFileUrl = runtimeConfigManager.current().updateUrl,
            appContext = this,
            versionFileUrlProvider = { runtimeConfigManager.current().updateUrl }
        )
    }

    val appNotificationStore: com.sdmusic.app.data.update.AppNotificationStore by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        com.sdmusic.app.data.update.AppNotificationStore(appContext = this)
    }

    override fun onCreate() {
        super.onCreate()
        MusicPreferencesRepository.registerAppContext(this)

        securityPosture = RuntimeSecurityGuard.evaluate(this)
        networkMonitor = NetworkMonitor(this)

        val httpDispatcher = Dispatcher().apply {
            maxRequests = 40
            maxRequestsPerHost = 10
        }
        sharedHttpClient = OkHttpClient.Builder()
            .dispatcher(httpDispatcher)
            .connectionPool(ConnectionPool(8, 60, TimeUnit.SECONDS))
            .pingInterval(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
        runtimeConfigManager = RuntimeConfigManager(this, sharedHttpClient)
        runtimeConfigManager.refreshAsync()
        networkMonitor.onConnectionReset = {
            runCatching { sharedHttpClient.connectionPool.evictAll() }
        }
        com.sdmusic.app.data.update.ReleaseUpdateCheckWorker.schedule(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        handleMemoryPressure(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        handleMemoryPressure(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
    }

    @Suppress("DEPRECATION")
    internal fun handleMemoryPressure(level: Int) {
        runCatching {
            val cache = Coil.imageLoader(this).memoryCache ?: return
            if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
            ) {
                cache.clear()
            } else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                cache.trimMemory(level)
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val imageDispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        val imageHttpClient = sharedHttpClient.newBuilder()
            .dispatcher(imageDispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request()
                val updated = req.newBuilder().apply {
                    if (req.header("User-Agent") == null) {
                        header(
                            "User-Agent",
                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                        )
                    }
                    if (req.header("Accept") == null) {
                        header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    }
                }.build()
                chain.proceed(updated)
            }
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
