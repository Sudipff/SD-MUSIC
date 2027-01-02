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

    @Test
    fun internalStorage_hasNoMediaMarkersAndExcludesThemFromSizeAndEviction() = runBlocking {
        val manualDir = File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME)
        val autoDir = File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME)

        val cache = MediaCacheProvider.getCache(context)
        writeCacheEntry(cache, "sdmusic:nomediaA:itag_140", ByteArray(20_000) { 3 })
        writeCacheEntry(cache, "sdmusic:nomediaB:itag_140", ByteArray(20_000) { 4 })

        val trackA = QueueTrack(videoId = "nomediaA", title = "Song A", artist = "Artist A", thumbnail = "")
        val trackB = QueueTrack(videoId = "nomediaB", title = "Song B", artist = "Artist B", thumbnail = "")

        val savedA = downloadManager.saveCachedTrackToAutoSave(
            track = trackA,
            cacheKey = "sdmusic:nomediaA:itag_140",
            maxBytes = 25_000L
        )
        assertTrue(savedA.isSuccess)
        val savedPath = savedA.getOrThrow().localPath
        assertTrue(
            "Expected auto-saved file in filesDir, got $savedPath",
            File(savedPath).canonicalPath.startsWith(context.filesDir.canonicalPath + File.separator)
        )
        assertFalse(
            "Auto-saved file must NOT be inside cacheDir",
            File(savedPath).canonicalPath.startsWith(context.cacheDir.canonicalPath + File.separator)
        )
        assertTrue(File(manualDir, OfflineDownloadManager.NOMEDIA_FILE_NAME).exists())
        assertTrue(File(autoDir, OfflineDownloadManager.NOMEDIA_FILE_NAME).exists())
        assertEquals(20_000L, downloadManager.autoSaveCacheSizeBytes())

        // Trigger eviction and verify .nomedia survives
        File(savedPath).setLastModified(1_000L)
        val savedB = downloadManager.saveCachedTrackToAutoSave(
            track = trackB,
            cacheKey = "sdmusic:nomediaB:itag_140",
            maxBytes = 25_000L
        )
        assertTrue(savedB.isSuccess)
        assertTrue(File(autoDir, OfflineDownloadManager.NOMEDIA_FILE_NAME).exists())
        assertEquals(20_000L, downloadManager.autoSaveCacheSizeBytes())
    }

    @Test
    fun legacyCacheAndOfflineDirs_areMigratedToPrivateInternalStorage() = runBlocking {
        // Ensure the setUp() instance finishes its initial migration before seeding legacy fixtures.
        downloadManager.migrateLegacyDownloadsToInternalStorage()
        val legacyManualCacheDir = File(context.cacheDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME).apply { mkdirs() }
        val legacyAutoCacheDir = File(context.cacheDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME).apply { mkdirs() }
        val legacyManualFile = File(legacyManualCacheDir, "legacyManual.m4a").apply {
            writeBytes(ByteArray(20_000) { 5 })
        }
        val legacyAutoFile = File(legacyAutoCacheDir, "legacyAuto.m4a").apply {
            writeBytes(ByteArray(18_000) { 6 })
        }

        val trackManual = QueueTrack(videoId = "legacyManual", title = "Legacy Manual", artist = "Artist", thumbnail = "")
        val trackAuto = QueueTrack(videoId = "legacyAuto", title = "Legacy Auto", artist = "Artist", thumbnail = "")
        libraryRepository.saveOfflineTrack(
            com.sdmusic.app.data.model.OfflineTrack(
                track = trackManual,
                localPath = legacyManualFile.absolutePath,
                sizeBytes = legacyManualFile.length()
            )
        )
        libraryRepository.saveOfflineTrack(
            com.sdmusic.app.data.model.OfflineTrack(
                track = trackAuto,
                localPath = legacyAutoFile.absolutePath,
                sizeBytes = legacyAutoFile.length()
            )
        )

        val migratingManager = OfflineDownloadManager(
            context = context,
            httpClient = OkHttpClient(),
            musicRepository = repository,
            libraryRepository = libraryRepository
        )
        migratingManager.migrateLegacyDownloadsToInternalStorage()

        val newManualFile = File(File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME), "legacyManual.m4a")
        val newAutoFile = File(File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME), "legacyAuto.m4a")
        assertTrue(newManualFile.exists())
        assertTrue(newAutoFile.exists())
        assertFalse(legacyManualFile.exists())
        assertFalse(legacyAutoFile.exists())
        assertEquals(
            newManualFile.absolutePath,
            libraryRepository.state.value.offlineTracks.first { it.track.videoId == "legacyManual" }.localPath
        )
        assertEquals(
            newAutoFile.absolutePath,
            libraryRepository.state.value.offlineTracks.first { it.track.videoId == "legacyAuto" }.localPath
        )
        legacyManualCacheDir.deleteRecursively()
        legacyAutoCacheDir.deleteRecursively()
        Unit
    }

    @Test
    fun downloadTrackToAutoSave_savesDirectlyIntoPrivateAutoSaveDirWithoutCache() = runBlocking {
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val payload = ByteArray(24_000) { 9 }
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "audio/mp4")
                    .body(okhttp3.ResponseBody.create(null, payload))
                    .build()
            }
            .build()
        val mgr = OfflineDownloadManager(
            context = context,
            httpClient = mockClient,
            musicRepository = repository,
            libraryRepository = libraryRepository
        )
        val track = QueueTrack(videoId = "directAuto1", title = "Direct Auto", artist = "Artist", thumbnail = "")
        val stream = com.sdmusic.app.data.model.MusicAudioStreamOption(
            url = "https://example.com/audio/directAuto1.m4a",
            mimeType = "audio/mp4",
            bitrate = 128_000,
            audioQuality = "Standard",
            source = com.sdmusic.app.data.model.StreamSourceType.SAAVN
        )

        val result = mgr.downloadTrackToAutoSave(track = track, preferredStreams = listOf(stream))
        assertTrue("Expected direct auto-save download success: ${result.exceptionOrNull()}", result.isSuccess)
        val savedFile = File(result.getOrThrow().localPath)
        assertTrue(savedFile.exists())
        assertTrue(mgr.isInAutoSaveDir(savedFile))
        assertTrue(savedFile.canonicalPath.startsWith(context.filesDir.canonicalPath + File.separator))
        assertFalse(savedFile.canonicalPath.startsWith(context.cacheDir.canonicalPath + File.separator))
        assertTrue(File(savedFile.parentFile, OfflineDownloadManager.NOMEDIA_FILE_NAME).exists())
        assertTrue(mgr.downloadProgress.value.isEmpty())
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
