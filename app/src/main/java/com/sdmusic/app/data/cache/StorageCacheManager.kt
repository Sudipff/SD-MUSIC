package com.sdmusic.app.data.cache

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class StorageCacheSnapshot(
    val audioCacheBytes: Long = 0L,
    val audioCachedTrackCount: Int = 0,
    val audioMaxBytes: Long = MediaCacheProvider.MAX_CACHE_BYTES,
    val imageCacheBytes: Long = 0L,
    val imageMaxBytes: Long = StorageCacheManager.IMAGE_CACHE_MAX_BYTES,
    val discoveryCacheBytes: Long = 0L,
    val networkCacheBytes: Long = 0L,
    val networkMaxBytes: Long = StorageCacheManager.NETWORK_CACHE_MAX_BYTES,
    val offlineDownloadsBytes: Long = 0L,
    val offlineTrackCount: Int = 0,
    val isLoading: Boolean = false
) {
    val totalCacheBytes: Long
        get() = (audioCacheBytes + imageCacheBytes + discoveryCacheBytes + networkCacheBytes).coerceAtLeast(0L)
}

/**
 * Inspects and safely clears SD Music's four cache buckets without ever touching
 * user-saved offline downloads, likes, playlists, settings, or the currently playing track.
 */
object StorageCacheManager {

    const val IMAGE_CACHE_MAX_BYTES: Long = 64L * 1024L * 1024L
    const val NETWORK_CACHE_MAX_BYTES: Long = 16L * 1024L * 1024L
    private const val IMAGE_CACHE_DIR_NAME = "coil_image_cache"
    private const val NETWORK_CACHE_DIR_NAME = "okhttp_api_cache"
    private const val OFFLINE_TRACKS_DIR_NAME = "offline_tracks"
    private const val LEGACY_OFFLINE_DIR_NAME = "sd_offline_audio"

    @OptIn(UnstableApi::class)
    suspend fun computeSnapshot(
        context: Context,
        repository: MusicRepository,
        offlineTrackCount: Int
    ): StorageCacheSnapshot = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val audioStats = runCatching { MediaCacheProvider.getAudioCacheStats(appContext) }
            .getOrDefault(MediaCacheProvider.AudioCacheStats(0L, 0, 0))
        val imageBytes = dirSizeBytes(File(appContext.cacheDir, IMAGE_CACHE_DIR_NAME))
        val discoveryBytes = runCatching { repository.discoveryCacheSizeBytes() }.getOrDefault(0L)
        val networkBytes = dirSizeBytes(File(appContext.cacheDir, NETWORK_CACHE_DIR_NAME))
        val offlineBytes = dirSizeBytes(File(appContext.filesDir, OFFLINE_TRACKS_DIR_NAME)) +
            dirSizeBytes(File(appContext.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME)) +
            dirSizeBytes(File(appContext.filesDir, LEGACY_OFFLINE_DIR_NAME))

        StorageCacheSnapshot(
            audioCacheBytes = audioStats.totalBytes,
            audioCachedTrackCount = audioStats.fullyCachedTrackCount,
            audioMaxBytes = MediaCacheProvider.MAX_CACHE_BYTES,
            imageCacheBytes = imageBytes,
            imageMaxBytes = IMAGE_CACHE_MAX_BYTES,
            discoveryCacheBytes = discoveryBytes,
            networkCacheBytes = networkBytes,
            networkMaxBytes = NETWORK_CACHE_MAX_BYTES,
            offlineDownloadsBytes = offlineBytes,
            offlineTrackCount = offlineTrackCount.coerceAtLeast(0),
            isLoading = false
        )
    }

    @OptIn(UnstableApi::class)
    suspend fun clearAudioCache(
        context: Context,
        protectedCacheKey: String?
    ): Int = withContext(Dispatchers.IO) {
        MediaCacheProvider.clearAudioCache(context.applicationContext, protectedCacheKey)
    }

    @kotlin.OptIn(ExperimentalCoilApi::class)
    suspend fun clearImageCache(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        runCatching {
            val loader = Coil.imageLoader(appContext)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        val imageDir = File(appContext.cacheDir, IMAGE_CACHE_DIR_NAME)
        if (imageDir.exists()) {
            imageDir.listFiles()?.forEach { file ->
                runCatching { file.deleteRecursively() }
            }
        }
    }

    suspend fun clearDiscoveryCache(repository: MusicRepository) = withContext(Dispatchers.IO) {
        repository.clearDiscoveryAndSearchCaches()
    }

    suspend fun clearNetworkCache(
        context: Context,
        repository: MusicRepository
    ) = withContext(Dispatchers.IO) {
        runCatching { repository.clearNetworkHttpCache() }
        val networkDir = File(context.applicationContext.cacheDir, NETWORK_CACHE_DIR_NAME)
        if (networkDir.exists()) {
            networkDir.listFiles()?.forEach { file ->
                runCatching { file.deleteRecursively() }
            }
        }
    }

    suspend fun clearAllCaches(
        context: Context,
        repository: MusicRepository,
        protectedAudioCacheKey: String?
    ) = withContext(Dispatchers.IO) {
        clearAudioCache(context, protectedAudioCacheKey)
        clearImageCache(context)
        clearDiscoveryCache(repository)
        clearNetworkCache(context, repository)
    }

    fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return runCatching {
            dir.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length() }
        }.getOrDefault(0L)
    }

    fun formatSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }
}
