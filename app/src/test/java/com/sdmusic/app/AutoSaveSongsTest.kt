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
    fun autoSaveCache_usesPrivateSdmediaDirExportsFromSimpleCacheAndOnlyEvictsWhenOptedIn() = runBlocking {
        assertEquals(2L * 1024L * 1024L * 1024L, OfflineDownloadManager.MAX_AUTO_SAVE_CACHE_BYTES)

        val manualFile = File(File(context.filesDir, "offline_tracks").apply { mkdirs() }, "manual1.sdmedia")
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
        assertTrue("Expected private .sdmedia extension, got ${fileA.name}", fileA.name.endsWith(".sdmedia"))
        assertEquals(20_000L, fileA.length())
        assertNotNull(downloadManager.getLocalAudioFile("trackA"))

        // Clear all normal caches: auto-saved track and manual download must stay untouched
        StorageCacheManager.clearAllCaches(context, repository, protectedAudioCacheKey = "sdmusic:trackB:itag_140")
        assertTrue(fileA.exists())
        assertTrue(manualFile.exists())

        // With default settings (allowAutoEviction = false), neither trackA nor manualFile is auto-deleted
        fileA.setLastModified(1_000L)
        val savedB = downloadManager.saveCachedTrackToAutoSave(
            track = trackB,
            cacheKey = "sdmusic:trackB:itag_140",
            maxBytes = 25_000L
        )
        assertTrue(savedB.isSuccess)
        val fileB = File(savedB.getOrThrow().localPath)
        assertTrue(fileB.exists())
        assertTrue("Auto-saved trackA must stay until manually deleted", fileA.exists())
        assertTrue(manualFile.exists())
        assertTrue(libraryRepository.state.value.offlineIds.contains("trackA"))
        assertTrue(libraryRepository.state.value.offlineIds.contains("trackB"))

        // Only explicit manual delete removes trackA
        downloadManager.deleteDownload("trackA")
        assertFalse(fileA.exists())
        assertFalse(libraryRepository.state.value.offlineIds.contains("trackA"))
        assertTrue(fileB.exists())
        assertTrue(manualFile.exists())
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

        // Trigger explicit opt-in eviction and verify .nomedia survives
        File(savedPath).setLastModified(1_000L)
        val savedB = downloadManager.saveCachedTrackToAutoSave(
            track = trackB,
            cacheKey = "sdmusic:nomediaB:itag_140",
            maxBytes = 25_000L,
            allowAutoEviction = true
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

        val newManualFile = File(File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME), "legacyManual.sdmedia")
        val newAutoFile = File(File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME), "legacyAuto.sdmedia")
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
    fun sniffAudioMimeType_detectsFormatsOnPrivateSdmediaFiles() {
        val dir = File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME).apply { mkdirs() }
        val mp4File = File(dir, "t1.sdmedia").apply { writeBytes(byteArrayOf(0, 0, 0, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())) }
        val mp3File = File(dir, "t2.sdmedia").apply { writeBytes(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0)) }
        val webmFile = File(dir, "t3.sdmedia").apply { writeBytes(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())) }
        val oggFile = File(dir, "t4.sdmedia").apply { writeBytes(byteArrayOf('O'.code.toByte(), 'g'.code.toByte(), 'g'.code.toByte(), 'S'.code.toByte())) }
        val aacFile = File(dir, "t5.sdmedia").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50, 0x80.toByte())) }

        assertEquals("audio/mp4", com.sdmusic.app.player.MusicPlayerController.sniffAudioMimeType(mp4File))
        assertEquals("audio/mpeg", com.sdmusic.app.player.MusicPlayerController.sniffAudioMimeType(mp3File))
        assertEquals("audio/webm", com.sdmusic.app.player.MusicPlayerController.sniffAudioMimeType(webmFile))
        assertEquals("audio/ogg", com.sdmusic.app.player.MusicPlayerController.sniffAudioMimeType(oggFile))
        assertEquals("audio/aac", com.sdmusic.app.player.MusicPlayerController.sniffAudioMimeType(aacFile))
    }

    @Test
    fun mediaStoreVault_pathsContentUriDetectionAndMimeSniffing() {
        val manualPath = com.sdmusic.app.data.library.MediaStoreVault.relativePathFor(isAutoSave = false)
        val autoPath = com.sdmusic.app.data.library.MediaStoreVault.relativePathFor(isAutoSave = true)

        assertTrue(manualPath.contains(com.sdmusic.app.data.library.MediaStoreVault.MANUAL_SUBDIR))
        assertTrue(autoPath.contains(com.sdmusic.app.data.library.MediaStoreVault.AUTO_SUBDIR))
        assertFalse("MediaStore relative path must not start subdir with a dot", manualPath.contains("/."))
        assertFalse("MediaStore relative path must not start subdir with a dot", autoPath.contains("/."))

        assertTrue(com.sdmusic.app.data.library.MediaStoreVault.isContentUri("content://media/external/downloads/42"))
        assertFalse(com.sdmusic.app.data.library.MediaStoreVault.isContentUri("/data/user/0/com.sdmusic.app/files/a.sdmedia"))
        assertFalse(com.sdmusic.app.data.library.MediaStoreVault.isContentUri(null))

        val flacHeader = byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte())
        val wavHeader = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0, 0, 0, 0,
            'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte()
        )
        assertEquals(
            "audio/flac",
            com.sdmusic.app.player.MusicPlayerController.sniffAudioMimeTypeFromBytes(flacHeader, "song.sdmedia")
        )
        assertEquals(
            "audio/wav",
            com.sdmusic.app.player.MusicPlayerController.sniffAudioMimeTypeFromBytes(wavHeader, "song.sdmedia")
        )
    }

    @Test
    fun getLocalAudioUri_returnsFallbackUriAndClearsOnManualDelete() = runBlocking {
        val dir = File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME).apply { mkdirs() }
        val file = File(dir, "vaultFallback1.sdmedia").apply { writeBytes(ByteArray(20_000) { 8 }) }
        val track = QueueTrack(videoId = "vaultFallback1", title = "Fallback", artist = "Artist", thumbnail = "")
        libraryRepository.saveOfflineTrack(
            com.sdmusic.app.data.model.OfflineTrack(
                track = track,
                localPath = file.absolutePath,
                sizeBytes = file.length()
            )
        )

        val resolvedUri = downloadManager.getLocalAudioUri("vaultFallback1")
        assertNotNull(resolvedUri)
        assertTrue("Expected private file:// URI, got $resolvedUri", resolvedUri!!.startsWith("file://"))

        downloadManager.deleteDownload("vaultFallback1")
        assertFalse(libraryRepository.state.value.offlineIds.contains("vaultFallback1"))
        assertFalse(file.exists())
        assertEquals(null, downloadManager.getLocalAudioUri("vaultFallback1"))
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
        assertTrue("Expected .sdmedia extension, got ${savedFile.name}", savedFile.name.endsWith(".sdmedia"))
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
