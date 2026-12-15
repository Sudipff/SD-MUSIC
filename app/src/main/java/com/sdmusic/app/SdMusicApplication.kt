package com.sdmusic.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.auth.SupabaseAuthClient
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController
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

    lateinit var authClient: SupabaseAuthClient
        private set

    lateinit var preferencesRepository: MusicPreferencesRepository
        private set

    lateinit var musicRepository: MusicRepository
        private set

    lateinit var playerController: MusicPlayerController
        private set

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

        val apiHttpClient = sharedHttpClient.newBuilder()
            .cache(Cache(File(cacheDir, "okhttp_api_cache"), 16L * 1024L * 1024L))
            .build()

        val authHttpClient = sharedHttpClient.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()

        authClient = SupabaseAuthClient(this, authHttpClient)
        preferencesRepository = MusicPreferencesRepository(this)
        musicRepository = MusicRepository(MusicApiClient(apiHttpClient))
        playerController = MusicPlayerController(this, musicRepository, networkMonitor)
    }

    override fun newImageLoader(): ImageLoader {
        val imageHttpClient = sharedHttpClient.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageHttpClient)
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
            .allowRgb565(true)
            .respectCacheHeaders(false)
            .crossfade(100)
            .build()
    }
}
