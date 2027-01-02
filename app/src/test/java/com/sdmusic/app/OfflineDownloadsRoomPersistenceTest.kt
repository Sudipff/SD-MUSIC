package com.sdmusic.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.library.OfflineDownloadManager
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.library.local.OfflineDownloadsDatabase
import com.sdmusic.app.data.library.local.toEntity
import com.sdmusic.app.data.model.OfflineTrack
import com.sdmusic.app.data.model.QueueTrack
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class OfflineDownloadsRoomPersistenceTest {

    private lateinit var context: Context
    private lateinit var db: OfflineDownloadsDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME).deleteRecursively()
        File(context.filesDir, OfflineDownloadManager.AUTO_SAVE_DIR_NAME).deleteRecursively()
        File(context.filesDir, "sd_library").deleteRecursively()
        context.cacheDir.deleteRecursively()
        context.cacheDir.mkdirs()

        db = Room.inMemoryDatabaseBuilder(context, OfflineDownloadsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun offlineDownload_persistsInRoomAndFilesDir_whenCacheDirIsCleared() = runTest {
        val offlineDir = File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME).apply { mkdirs() }
        val audioFile = File(offlineDir, "track_abc.sdmedia").apply { writeBytes(ByteArray(4096) { 7 }) }
        val track = QueueTrack(videoId = "track_abc", title = "Protected Song", artist = "SD Artist", thumbnail = "")
        val offline = OfflineTrack(
            track = track,
            localPath = audioFile.absolutePath,
            sizeBytes = audioFile.length(),
            downloadedAtMs = 1_700_000_000_000L
        )

        val repo = UserLibraryRepository(context, offlineTrackDao = db.offlineTrackDao())
        repo.saveOfflineTrack(offline)

        // Simulate Speed Boost / cleaner app wiping cacheDir and stale JSON cache
        context.cacheDir.deleteRecursively()
        context.cacheDir.mkdirs()
        File(context.filesDir, "sd_library").deleteRecursively()

        val freshRepo = UserLibraryRepository(context, offlineTrackDao = db.offlineTrackDao())
        freshRepo.loadFromDisk()

        val loaded = freshRepo.state.value.offlineTracks
        assertEquals(1, loaded.size)
        assertEquals("track_abc", loaded.first().track.videoId)
        assertEquals(audioFile.absolutePath, loaded.first().localPath)
        assertTrue(audioFile.exists())
    }

    @Test
    fun offlineDownload_healsStaleCacheDirPath_toProtectedFilesDirFile() = runTest {
        val offlineDir = File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME).apply { mkdirs() }
        val realAudio = File(offlineDir, "heal_me.sdmedia").apply { writeBytes(ByteArray(5000) { 3 }) }
        val staleCachePath = File(context.cacheDir, "offline_tracks/heal_me.m4a").absolutePath

        db.offlineTrackDao().upsert(
            OfflineTrack(
                track = QueueTrack(videoId = "heal_me", title = "Healed Song", artist = "Artist", thumbnail = ""),
                localPath = staleCachePath,
                sizeBytes = 100L,
                downloadedAtMs = 1_700_000_001_000L
            ).toEntity(isManualDownload = true)
        )

        val repo = UserLibraryRepository(context, offlineTrackDao = db.offlineTrackDao())
        repo.loadFromDisk()

        val loaded = repo.state.value.offlineTracks
        assertEquals(1, loaded.size)
        assertEquals(realAudio.absolutePath, loaded.first().localPath)
        assertEquals(realAudio.length(), loaded.first().sizeBytes)
        assertEquals(realAudio.absolutePath, db.offlineTrackDao().getById("heal_me")?.localPath)
    }

    @Test
    fun removeOfflineTrack_deletesBothRoomRecordAndPrivateFile() = runTest {
        val offlineDir = File(context.filesDir, OfflineDownloadManager.OFFLINE_TRACKS_DIR_NAME).apply { mkdirs() }
        val audioFile = File(offlineDir, "delete_me.sdmedia").apply { writeBytes(ByteArray(2048) { 1 }) }

        val repo = UserLibraryRepository(context, offlineTrackDao = db.offlineTrackDao())
        repo.saveOfflineTrack(
            OfflineTrack(
                track = QueueTrack(videoId = "delete_me", title = "Remove Song", artist = "Artist", thumbnail = ""),
                localPath = audioFile.absolutePath,
                sizeBytes = audioFile.length(),
                downloadedAtMs = 1_700_000_002_000L
            )
        )

        repo.removeOfflineTrack("delete_me")

        assertTrue(repo.state.value.offlineTracks.isEmpty())
        assertEquals(null, db.offlineTrackDao().getById("delete_me"))
        assertFalse(audioFile.exists())
    }
}
