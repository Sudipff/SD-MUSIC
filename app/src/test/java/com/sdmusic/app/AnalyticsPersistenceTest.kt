package com.sdmusic.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.core.network.NetworkMonitor
import com.sdmusic.app.data.analytics.AnalyticsRepository
import com.sdmusic.app.data.analytics.local.AnalyticsDatabase
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.data.repository.MusicRepository
import com.sdmusic.app.player.MusicPlayerController
import com.sdmusic.app.ui.viewmodel.AnalyticsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AnalyticsPersistenceTest {

    private lateinit var context: Context
    private lateinit var dbFile: File
    private val openDatabases = mutableListOf<AnalyticsDatabase>()

    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now(zone)

    private fun tsDaysAgo(daysAgo: Long, hour: Int = 12, minute: Int = 0): Long =
        today.minusDays(daysAgo).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setup() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        context = ApplicationProvider.getApplicationContext()
        dbFile = File(context.filesDir, "test_analytics_${UUID.randomUUID()}.db")
        context.getSharedPreferences("sd_music_analytics_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @After
    fun tearDown() {
        openDatabases.forEach { db -> runCatching { db.close() } }
        openDatabases.clear()
        dbFile.delete()
        File(dbFile.path + "-wal").delete()
        File(dbFile.path + "-shm").delete()
        Dispatchers.resetMain()
    }

    private fun openRepo(): AnalyticsRepository {
        val db = Room.databaseBuilder(
            context,
            AnalyticsDatabase::class.java,
            dbFile.absolutePath
        ).allowMainThreadQueries().build()
        openDatabases.add(db)
        return AnalyticsRepository(
            appContext = context,
            dao = db.analyticsDao(),
            writeDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined
        )
    }

    private fun track(id: String, title: String, artist: String = "Arijit Singh") = QueueTrack(
        videoId = id,
        title = title,
        artist = artist,
        artists = listOf(MusicArtistRef(artist, "UC_$id")),
        album = MusicAlbumRef("Album 2024", "ALB_$id"),
        thumbnail = "https://img.example/$id.jpg",
        durationSeconds = 210
    )

    @Test
    fun repository_persistsPlaybackEventsAndDurationsAcrossDatabaseReopen() = runBlocking {
        val repo1 = openRepo()
        val vm1 = AnalyticsViewModel(repo1)

        val eventId = repo1.recordPlaybackEvent(
            track = track("v_persist_1", "Persistent Melody"),
            timestampMs = tsDaysAgo(0, 14, 0),
            listenedMs = 0L
        )
        repo1.recordListenedDuration(eventId, "v_persist_1", 125_000L)
        vm1.selectRange(AnalyticsTimeRange.LAST_30_DAYS)

        // Close initial database instance (simulating app closure / process kill / update)
        openDatabases.removeAt(0).close()

        // Reopen with a brand-new repository and ViewModel instance pointing to the same SQLite DB
        val repo2 = openRepo()
        val vm2 = AnalyticsViewModel(repo2)

        assertEquals(AnalyticsTimeRange.LAST_30_DAYS, vm2.selectedRange.value)
        val events = repo2.queryEventsForTimeRange(AnalyticsTimeRange.LAST_30_DAYS)
        assertEquals(1, events.size)
        assertEquals("v_persist_1", events.first().videoId)
        assertEquals(125_000L, events.first().listenedMs)

        val snap = withTimeout(5_000L) {
            vm2.snapshot.first { it.totalPlays == 1 }
        }
        assertEquals("Persistent Melody", snap.topTrack?.track?.title)
        assertEquals(125_000L, snap.quickFacts.totalListenedMs)
    }

    @Test
    fun repositoryAndViewModel_queryAllTimeRangesAccurately() = runBlocking {
        val repo = openRepo()
        val vm = AnalyticsViewModel(repo)

        // Spread plays across windows:
        // - 2 days ago (inside 7d, 30d, 90d, this year, all time)
        // - 20 days ago (inside 30d, 90d, all time; may be this year unless Jan)
        // - 60 days ago (inside 90d, all time)
        // - 420 days ago (previous year / older -> ONLY all time, plus enables backward stepping!)
        val events = listOf(
            ListeningEvent(
                id = "ev_2d",
                videoId = "v1",
                title = "Recent Song",
                artist = "Artist 1",
                durationSeconds = 200,
                listenedMs = 180_000L,
                timestampMs = tsDaysAgo(2, 11)
            ),
            ListeningEvent(
                id = "ev_20d",
                videoId = "v2",
                title = "Month Song",
                artist = "Artist 2",
                durationSeconds = 200,
                listenedMs = 180_000L,
                timestampMs = tsDaysAgo(20, 11)
            ),
            ListeningEvent(
                id = "ev_60d",
                videoId = "v3",
                title = "Quarter Song",
                artist = "Artist 3",
                durationSeconds = 200,
                listenedMs = 180_000L,
                timestampMs = tsDaysAgo(60, 11)
            ),
            ListeningEvent(
                id = "ev_420d",
                videoId = "v4",
                title = "Classic Oldie",
                artist = "Artist 4",
                durationSeconds = 200,
                listenedMs = 180_000L,
                timestampMs = tsDaysAgo(420, 11)
            )
        )
        repo.importEvents(events)

        val expectedThisYearCount = events.count { ev ->
            java.time.Instant.ofEpochMilli(ev.timestampMs).atZone(zone).year == today.year
        }

        // 1. Last 7 days
        assertEquals(1, vm.queryEventsForRange(AnalyticsTimeRange.LAST_7_DAYS).size)
        val snap7 = vm.querySnapshotForRange(AnalyticsTimeRange.LAST_7_DAYS)
        assertEquals(1, snap7.totalPlays)
        assertTrue("Should allow stepping backward when older all-time records exist", snap7.canGoBackward)

        // 2. Last 30 days
        assertEquals(2, vm.queryEventsForRange(AnalyticsTimeRange.LAST_30_DAYS).size)
        assertEquals(2, vm.querySnapshotForRange(AnalyticsTimeRange.LAST_30_DAYS).totalPlays)

        // 3. Last 90 days
        assertEquals(3, vm.queryEventsForRange(AnalyticsTimeRange.LAST_90_DAYS).size)
        assertEquals(3, vm.querySnapshotForRange(AnalyticsTimeRange.LAST_90_DAYS).totalPlays)

        // 4. This year
        assertEquals(expectedThisYearCount, vm.queryEventsForRange(AnalyticsTimeRange.THIS_YEAR).size)
        assertEquals(expectedThisYearCount, vm.querySnapshotForRange(AnalyticsTimeRange.THIS_YEAR).totalPlays)

        // 5. All time
        assertEquals(4, vm.queryEventsForRange(AnalyticsTimeRange.ALL_TIME).size)
        assertEquals(4, vm.querySnapshotForRange(AnalyticsTimeRange.ALL_TIME).totalPlays)
    }

    @Test
    fun backgroundAnalyticsHooks_surviveActivityLifecycleClearanceAndHistoryClear() = runBlocking {
        val repo = openRepo()
        val okHttp = OkHttpClient()
        val musicRepo = MusicRepository(
            api = com.sdmusic.app.data.network.MusicApiClient(httpClient = okHttp),
            appContext = context,
            streamHttpClient = okHttp
        )
        val controller = MusicPlayerController(
            context = context,
            repository = musicRepo,
            networkMonitor = NetworkMonitor(context)
        )
        repo.attachPlayerController(controller)

        // Simulate MusicViewModel registering its Activity-scoped lifecycle callbacks and then closing
        val owner = Any()
        controller.markLifecycleCallbackOwner(owner)
        controller.onTrackStarted = { }
        controller.clearLifecycleCallbacksIfOwner(owner)

        // Background playback continues without Activity: analytics callback MUST still remain attached!
        assertNotNull(controller.onAnalyticsTrackStarted)
        controller.onAnalyticsTrackStarted?.invoke(track("bg_1", "Background Track"))

        val stored = withTimeout(3_000L) {
            repo.observeEventsForTimeRange(AnalyticsTimeRange.ALL_TIME).first { it.isNotEmpty() }
        }
        assertEquals(1, stored.size)
        assertEquals("bg_1", stored.first().videoId)

        // Clearing library listening history must NOT wipe analytics SQLite records
        val libraryRepo = UserLibraryRepository(context, okHttp)
        libraryRepo.clearHistory(null)
        assertEquals(1, repo.queryEventsForTimeRange(AnalyticsTimeRange.ALL_TIME).size)
    }

    @Test
    fun legacyMigration_preservesExistingUserLibraryEventsWithoutDuplication() = runBlocking {
        val okHttp = OkHttpClient()
        val libraryRepo = UserLibraryRepository(context, okHttp)
        val legacyTrack = track("legacy_vid_1", "Migrated Classic")
        libraryRepo.recordHistory(legacyTrack, session = null)
        libraryRepo.recordPlayDuration("legacy_vid_1", 95_000L)

        // Re-create repository so processStartMs is after the legacy event timestamp
        Thread.sleep(15L)
        val repo = openRepo()
        repo.migrateLegacyLibraryDataIfNeeded(libraryRepo)
        // Second call must be idempotent
        repo.migrateLegacyLibraryDataIfNeeded(libraryRepo)

        val migrated = repo.queryEventsForTimeRange(AnalyticsTimeRange.ALL_TIME)
        assertEquals(1, migrated.size)
        assertEquals("legacy_vid_1", migrated.first().videoId)
        assertEquals(95_000L, migrated.first().listenedMs)
    }
}
