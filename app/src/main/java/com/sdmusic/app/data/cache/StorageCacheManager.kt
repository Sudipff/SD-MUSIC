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
    val totalMaxBytes: Long = StorageCacheManager.TOTAL_APP_CACHE_MAX_BYTES,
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

    const val TOTAL_APP_CACHE_MAX_BYTES: Long = 500L * 1024L * 1024L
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
        runCatching {
            MediaCacheProvider.clearAudioCache(context.applicationContext, protectedCacheKey)
        }.getOrDefault(0)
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
        runCatching { repository.clearDiscoveryAndSearchCaches() }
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

    /**
     * Enforces the combined app cache limit ([maxTotalBytes], default 500 MB) by deleting
     * the oldest cached files across discovery, image, network, and non-protected audio caches.
     * Never touches `offline_tracks`, `sd_auto_saved_audio`, likes, playlists, or settings.
     */
    @OptIn(UnstableApi::class)
    suspend fun enforceTotalCacheLimit(
        context: Context,
        repository: MusicRepository,
        protectedAudioCacheKey: String? = null,
        maxTotalBytes: Long = TOTAL_APP_CACHE_MAX_BYTES
    ): Long = withContext(Dispatchers.IO) {
        val safeMax = maxTotalBytes.coerceAtLeast(0L)
        val appContext = context.applicationContext
        val imageDir = File(appContext.cacheDir, IMAGE_CACHE_DIR_NAME)
        val networkDir = File(appContext.cacheDir, NETWORK_CACHE_DIR_NAME)

        fun currentTotalBytes(): Long {
            val audio = runCatching { MediaCacheProvider.getAudioCacheStats(appContext).totalBytes }.getOrDefault(0L)
            val image = dirSizeBytes(imageDir)
            val discovery = runCatching { repository.discoveryCacheSizeBytes() }.getOrDefault(0L)
            val network = dirSizeBytes(networkDir)
            return (audio + image + discovery + network).coerceAtLeast(0L)
        }

        val initialTotal = currentTotalBytes()
        if (initialTotal <= safeMax) return@withContext 0L

        var bytesToFree = initialTotal - safeMax
        var totalFreed = 0L

        // Sort evictable files across discovery, image, and network caches globally by oldest first.
        val discoveryEntries = runCatching { repository.discoveryEvictableFiles() }
            .getOrDefault(emptyList())
            .map { (file, modifiedMs) ->
                val len = runCatching { if (file.isFile) file.length() else 0L }.getOrDefault(0L)
                EvictableCacheEntry(file, modifiedMs, len, isDiscovery = true)
            }
        val imageEntries = listEvictableFilesInDir(imageDir)
            .map { (file, modifiedMs) ->
                val len = runCatching { if (file.isFile) file.length() else 0L }.getOrDefault(0L)
                EvictableCacheEntry(file, modifiedMs, len, isDiscovery = false)
            }
        val networkEntries = listEvictableFilesInDir(networkDir)
            .map { (file, modifiedMs) ->
                val len = runCatching { if (file.isFile) file.length() else 0L }.getOrDefault(0L)
                EvictableCacheEntry(file, modifiedMs, len, isDiscovery = false)
            }

        val sortedCandidates = (discoveryEntries + imageEntries + networkEntries)
            .sortedWith(compareBy<EvictableCacheEntry>({ it.lastModifiedMs }, { it.file.name }))

        val discoveryToDelete = linkedSetOf<File>()
        var plannedFree = 0L
        for (entry in sortedCandidates) {
            if (plannedFree >= bytesToFree) break
            if (entry.isDiscovery) {
                discoveryToDelete.add(entry.file)
                plannedFree += entry.lengthBytes
            } else if (runCatching { entry.file.delete() }.getOrDefault(false)) {
                totalFreed += entry.lengthBytes
                plannedFree += entry.lengthBytes
            }
        }
        if (discoveryToDelete.isNotEmpty()) {
            totalFreed += runCatching { repository.deleteEvictedDiscoveryFiles(discoveryToDelete) }
                .getOrDefault(0L)
        }
        bytesToFree = (initialTotal - totalFreed - safeMax).coerceAtLeast(0L)

        if (bytesToFree > 0L) {
            val audioNow = runCatching { MediaCacheProvider.getAudioCacheStats(appContext).totalBytes }.getOrDefault(0L)
            val targetAudioMax = (audioNow - bytesToFree).coerceAtLeast(0L)
            runCatching {
                MediaCacheProvider.evictOldestAudioCacheToFit(
                    context = appContext,
                    maxBytes = targetAudioMax,
                    protectedCacheKey = protectedAudioCacheKey
                )
            }
            val audioAfter = runCatching { MediaCacheProvider.getAudioCacheStats(appContext).totalBytes }.getOrDefault(0L)
            totalFreed += (audioNow - audioAfter).coerceAtLeast(0L)
        }

        totalFreed
    }

    private data class EvictableCacheEntry(
        val file: File,
        val lastModifiedMs: Long,
        val lengthBytes: Long,
        val isDiscovery: Boolean
    )

    private fun listEvictableFilesInDir(dir: File): List<Pair<File, Long>> {
        if (!dir.exists()) return emptyList()
        return runCatching {
            dir.walkTopDown()
                .filter { it.isFile && it.name != "journal" && it.name != "journal.tmp" }
                .map { it to it.lastModified() }
                .toList()
        }.getOrDefault(emptyList())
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
