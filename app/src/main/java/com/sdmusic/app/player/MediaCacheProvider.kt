package com.sdmusic.app.player

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.sdmusic.app.data.model.StreamSourceType
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Provides a process-wide Media3 [SimpleCache] and [CacheDataSource.Factory] for ExoPlayer
 * media playback and background pre-buffering.
 */
@OptIn(UnstableApi::class)
object MediaCacheProvider {

    const val CACHE_DIR_NAME = "exo_media_cache"
    const val MAX_CACHE_BYTES: Long = 150L * 1024L * 1024L
    const val DEFAULT_USER_AGENT: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val TAG = "SdMusicMediaCache"

    @Volatile
    private var cacheInstance: SimpleCache? = null

    @Volatile
    private var databaseProvider: DatabaseProvider? = null

    fun getCache(context: Context): SimpleCache {
        cacheInstance?.let { return it }
        return synchronized(this) {
            cacheInstance?.let { return@synchronized it }
            val appCtx = context.applicationContext
            val cacheDir = File(appCtx.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
            val dbProvider = databaseProvider ?: StandaloneDatabaseProvider(appCtx).also {
                databaseProvider = it
            }
            SimpleCache(
                cacheDir,
                LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
                dbProvider
            ).also {
                cacheInstance = it
            }
        }
    }

    fun buildCacheKey(
        videoId: String,
        bitrate: Int,
        source: StreamSourceType
    ): String = "sd_audio_${videoId}_${source.name}_$bitrate"

    fun getCachedBytes(
        context: Context,
        cacheKey: String,
        length: Long = Long.MAX_VALUE
    ): Long {
        if (cacheKey.isBlank()) return 0L
        return runCatching {
            getCache(context).getCachedBytes(cacheKey, 0L, length)
        }.getOrDefault(0L)
    }

    fun evictTrackCache(context: Context, videoId: String) {
        if (videoId.isBlank()) return
        val prefix = "sd_audio_${videoId}_"
        runCatching {
            val cache = getCache(context)
            val matchingKeys = cache.keys.filter { it.startsWith(prefix) }
            for (key in matchingKeys) {
                cache.removeResource(key)
            }
        }
    }

    fun buildStreamHttpClient(baseClient: OkHttpClient?): OkHttpClient {
        return (baseClient?.newBuilder() ?: OkHttpClient.Builder())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host.lowercase()
                val reqBuilder = req.newBuilder()
                    .header("Accept", "*/*")
                val ua = if (host.endsWith("googlevideo.com")) {
                    when (req.url.queryParameter("c")?.uppercase()) {
                        "IOS" -> "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
                        "ANDROID" -> "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
                        "ANDROID_VR" -> "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
                        "ANDROID_MUSIC" -> "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip"
                        "MWEB" -> {
                            reqBuilder.header("Origin", "https://www.youtube.com")
                            reqBuilder.header("Referer", "https://www.youtube.com/")
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        }
                        "WEB_REMIX" -> {
                            reqBuilder.header("Origin", "https://music.youtube.com")
                            reqBuilder.header("Referer", "https://music.youtube.com/")
                            DEFAULT_USER_AGENT
                        }
                        "WEB" -> {
                            reqBuilder.header("Origin", "https://www.youtube.com")
                            reqBuilder.header("Referer", "https://www.youtube.com/")
                            DEFAULT_USER_AGENT
                        }
                        "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> {
                            reqBuilder.header("Origin", "https://www.youtube.com")
                            reqBuilder.header("Referer", "https://www.youtube.com/")
                            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
                        }
                        else -> DEFAULT_USER_AGENT
                    }
                } else {
                    DEFAULT_USER_AGENT
                }
                val response = chain.proceed(
                    reqBuilder
                        .header("User-Agent", ua)
                        .build()
                )
                if (response.code == 403 || response.code == 410) {
                    Log.w(TAG, "ExoPlayer HTTP ${response.code} host=$host")
                }
                response
            }
            .build()
    }

    fun createUpstreamDataSourceFactory(
        context: Context,
        streamHttpClient: OkHttpClient
    ): DataSource.Factory {
        val okHttpDataSourceFactory = OkHttpDataSource.Factory(streamHttpClient)
            .setUserAgent(DEFAULT_USER_AGENT)
        return DefaultDataSource.Factory(context.applicationContext, okHttpDataSourceFactory)
    }

    fun createCacheDataSourceFactory(
        context: Context,
        streamHttpClient: OkHttpClient
    ): CacheDataSource.Factory {
        val appCtx = context.applicationContext
        val upstreamFactory = createUpstreamDataSourceFactory(appCtx, streamHttpClient)
        return CacheDataSource.Factory()
            .setCache(getCache(appCtx))
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    internal fun releaseForTests() {
        synchronized(this) {
            runCatching { cacheInstance?.release() }
            cacheInstance = null
        }
    }
}
