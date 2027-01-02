package com.sdmusic.app

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.cache.StorageCacheManager
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StorageCacheManagerTest {

    private lateinit var context: Context
    private lateinit var discoveryDir: File
    private lateinit var repository: MusicRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaCacheProvider.releaseForTest()
        discoveryDir = File(context.filesDir, "sd_discovery_cache_test").apply {
            deleteRecursively()
            mkdirs()
        }
        repository = MusicRepository(
            api = MusicApiClient(diskCacheStore = DiscoveryDiskCacheStore(discoveryDir)),
            appContext = context
        )
    }

    @After
    fun tearDown() {
        MediaCacheProvider.releaseForTest()
        discoveryDir.deleteRecursively()
        File(context.cacheDir, "coil_image_cache").deleteRecursively()
        File(context.cacheDir, "okhttp_api_cache").deleteRecursively()
        File(context.filesDir, "offline_tracks").deleteRecursively()
    }

    @Test
    fun clearAllCaches_preservesActiveAudioKeyAndOfflineDownloads() = runBlocking {
        // Seed image, network, discovery caches, and an offline track
        val imageFile = File(File(context.cacheDir, "coil_image_cache").apply { mkdirs() }, "cover.bin")
        imageFile.writeBytes(ByteArray(2048))
        val networkFile = File(File(context.cacheDir, "okhttp_api_cache").apply { mkdirs() }, "resp.bin")
        networkFile.writeBytes(ByteArray(1024))
        val homeDir = File(discoveryDir, "home_feeds").apply { mkdirs() }
        val homeFile = File(homeDir, "home_feed.json")
        homeFile.writeText("{}")
        val offlineFile = File(File(context.filesDir, "offline_tracks").apply { mkdirs() }, "song1.m4a")
        offlineFile.writeBytes(ByteArray(4096))

        // Seed two SimpleCache entries: active (protected) and old
        val cache = MediaCacheProvider.getCache(context)
        val activeKey = "sdmusic:active123:itag_140"
        val oldKey = "sdmusic:old456:itag_140"
        writeCacheEntry(cache, activeKey, ByteArray(1500))
        writeCacheEntry(cache, oldKey, ByteArray(1500))

        val before = StorageCacheManager.computeSnapshot(context, repository, offlineTrackCount = 1)
        assertTrue(before.audioCacheBytes >= 3000L)
        assertEquals(2, before.audioCachedTrackCount)
        assertEquals(2048L, before.imageCacheBytes)
        assertEquals(2L, before.discoveryCacheBytes)
        assertEquals(1024L, before.networkCacheBytes)
        assertEquals(4096L, before.offlineDownloadsBytes)

        StorageCacheManager.clearAllCaches(context, repository, protectedAudioCacheKey = activeKey)

        val after = StorageCacheManager.computeSnapshot(context, repository, offlineTrackCount = 1)
        assertEquals(1, after.audioCachedTrackCount)
        assertEquals(0L, after.imageCacheBytes)
        assertEquals(0L, after.discoveryCacheBytes)
        assertEquals(0L, after.networkCacheBytes)
        assertTrue(offlineFile.exists())
        assertEquals(4096L, after.offlineDownloadsBytes)
    }

    @Test
    fun formatSize_formatsHumanReadableUnits() {
        assertEquals("0 B", StorageCacheManager.formatSize(0L))
        assertEquals("512 B", StorageCacheManager.formatSize(512L))
        assertEquals("2 KB", StorageCacheManager.formatSize(2048L))
        assertEquals("1.5 MB", StorageCacheManager.formatSize((1.5 * 1024 * 1024).toLong()))
        assertEquals("1.00 GB", StorageCacheManager.formatSize(1024L * 1024L * 1024L))
    }

    @Test
    fun maxCacheLimit_is500Mb() {
        val expected = 500L * 1024L * 1024L
        assertEquals(expected, MediaCacheProvider.MAX_CACHE_BYTES)
        assertEquals(expected, StorageCacheManager.TOTAL_APP_CACHE_MAX_BYTES)
    }

    @Test
    fun enforceTotalCacheLimit_evictsOldestFilesAndProtectsActiveAndOffline(): Unit = runBlocking {
        val homeDir = File(discoveryDir, "home_feeds").apply { mkdirs() }
        val oldDiscovery = File(homeDir, "old.json").apply {
            writeBytes(ByteArray(3000))
            setLastModified(1_000L)
        }
        val newDiscovery = File(homeDir, "new.json").apply {
            writeBytes(ByteArray(1000))
            setLastModified(9_000L)
        }

        val imageDir = File(context.cacheDir, "coil_image_cache").apply { mkdirs() }
        val oldImage = File(imageDir, "old_img.bin").apply {
            writeBytes(ByteArray(2500))
            setLastModified(2_000L)
        }
        val newImage = File(imageDir, "new_img.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(8_000L)
        }

        val offlineFile = File(File(context.filesDir, "offline_tracks").apply { mkdirs() }, "saved.m4a").apply {
            writeBytes(ByteArray(4096))
        }

        val cache = MediaCacheProvider.getCache(context)
        val activeKey = "sdmusic:active_keep:itag_140"
        writeCacheEntry(cache, activeKey, ByteArray(1500))

        // Cap at 4000 bytes: should delete oldDiscovery (3000) and oldImage (2500),
        // keeping newDiscovery (1000) + newImage (1000) + activeKey (1500) = 3500 <= 4000,
        // and never touching offlineFile.
        StorageCacheManager.enforceTotalCacheLimit(
            context = context,
            repository = repository,
            protectedAudioCacheKey = activeKey,
            maxTotalBytes = 4000L
        )

        assertTrue("Oldest discovery cache file should be evicted", !oldDiscovery.exists())
        assertTrue("Oldest image cache file should be evicted", !oldImage.exists())
        assertTrue("Newer discovery cache file should remain", newDiscovery.exists())
        assertTrue("Newer image cache file should remain", newImage.exists())
        assertTrue("Offline download must never be evicted", offlineFile.exists())
        assertEquals(1, MediaCacheProvider.getAudioCacheStats(context).cachedKeyCount)
    }

    private fun writeCacheEntry(
        cache: androidx.media3.datasource.cache.SimpleCache,
        key: String,
        payload: ByteArray
    ) {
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
