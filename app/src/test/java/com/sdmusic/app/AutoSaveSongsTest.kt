package com.sdmusic.app

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.cache.DiscoveryDiskCacheStore
import com.sdmusic.app.data.cache.StorageCacheManager
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.AutoSaveSongsMode
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.network.MusicApiClient
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MediaCacheProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class AutoSaveSongsTest {

    private lateinit var context: Context
    private lateinit var discoveryDir: File
    private lateinit var repository: MusicRepository
    private lateinit var libraryRepository: UserLibraryRepository
    private lateinit var downloadManager: OfflineDownloadManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        MediaCacheProvider.releaseForTest()
        File(context.filesDir, "offline_tracks").deleteRecursively()
        File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME).deleteRecursively()
        discoveryDir = File(context.filesDir, "sd_discovery_cache_autosave_test").apply {
            deleteRecursively()
            mkdirs()
        }
        repository = MusicRepository(
            api = MusicApiClient(diskCacheStore = DiscoveryDiskCacheStore(discoveryDir)),
            appContext = context
        )
        libraryRepository = UserLibraryRepository(context)
        downloadManager = OfflineDownloadManager(
            context = context,
            httpClient = OkHttpClient(),
            musicRepository = repository,
            libraryRepository = libraryRepository
        )
    }

    @After
    fun tearDown() {
        MediaCacheProvider.releaseForTest()
        discoveryDir.deleteRecursively()
        File(context.filesDir, "offline_tracks").deleteRecursively()
        File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME).deleteRecursively()
    }

    @Test
    fun autoSavePreferences_defaultOffAndPersistModeLocally() = runBlocking {
        val prefsRepo = MusicPreferencesRepository(context)
        val initial = prefsRepo.preferencesFlow.first()
        assertFalse(initial.autoSaveSongsEnabled)
        assertEquals(AutoSaveSongsMode.WHEN_FULLY_CACHED, initial.autoSaveSongsMode)

        prefsRepo.setAutoSaveSongsEnabled(true)
        prefsRepo.setAutoSaveSongsMode(AutoSaveSongsMode.AFTER_30_SECONDS)
        val updated = prefsRepo.preferencesFlow.first()
        assertTrue(updated.autoSaveSongsEnabled)
        assertEquals(AutoSaveSongsMode.AFTER_30_SECONDS, updated.autoSaveSongsMode)
    }

    @Test
    fun autoSaveCache_usesSeparate2GbDirExportsFromSimpleCacheAndEvictsOldestOnly() = runBlocking {
        assertEquals(2L * 1024L * 1024L * 1024L, OfflineDownloadManager.MAX_AUTO_SAVE_CACHE_BYTES)

        val manualFile = File(File(context.filesDir, "offline_tracks").apply { mkdirs() }, "manual1.m4a")
        manualFile.writeBytes(ByteArray(24_000) { 7 })

        val cache = MediaCacheProvider.getCache(context)
        val payloadA = ByteArray(20_000) { 1 }
        val payloadB = ByteArray(20_000) { 2 }
        writeCacheEntry(cache, "sdmusic:trackA:itag_140", payloadA)
        writeCacheEntry(cache, "sdmusic:trackB:itag_140", payloadB)

        val trackA = QueueTrack(videoId = "trackA", title = "Song A", artist = "Artist A", thumbnail = "")
        val trackB = QueueTrack(videoId = "trackB", title = "Song B", artist = "Artist B", thumbnail = "")

        val savedA = downloadManager.saveCachedTrackToAutoSave(
            track = trackA,
            cacheKey = "sdmusic:trackA:itag_140",
            maxBytes = 25_000L
        )
        assertTrue(savedA.isSuccess)
        val fileA = File(savedA.getOrThrow().localPath)
        assertTrue(downloadManager.isInAutoSaveDir(fileA))
        assertEquals(20_000L, fileA.length())
        assertNotNull(downloadManager.getLocalAudioFile("trackA"))

        // Clear all normal caches: auto-saved track and manual download must stay untouched
        StorageCacheManager.clearAllCaches(context, repository, protectedAudioCacheKey = "sdmusic:trackB:itag_140")
        assertTrue(fileA.exists())
        assertTrue(manualFile.exists())

        // Backdate trackA so trackB evicts trackA under the tight cap while manualFile stays untouched
        fileA.setLastModified(1_000L)
        val savedB = downloadManager.saveCachedTrackToAutoSave(
            track = trackB,
            cacheKey = "sdmusic:trackB:itag_140",
            maxBytes = 25_000L
        )
        assertTrue(savedB.isSuccess)
        val fileB = File(savedB.getOrThrow().localPath)
        assertTrue(fileB.exists())
        assertFalse(fileA.exists())
        assertTrue(manualFile.exists())
        assertFalse(libraryRepository.state.value.offlineIds.contains("trackA"))
        assertTrue(libraryRepository.state.value.offlineIds.contains("trackB"))
    }

    private fun writeCacheEntry(cache: SimpleCache, key: String, payload: ByteArray) {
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
