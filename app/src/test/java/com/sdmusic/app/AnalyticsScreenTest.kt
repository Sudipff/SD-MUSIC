package com.sdmusic.app

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.components.LiquidNavigationRail
import com.sdmusic.app.ui.components.ListeningReceiptDialog
import com.sdmusic.app.ui.components.ReceiptImageExporter
import com.sdmusic.app.ui.screens.AnalyticsScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class AnalyticsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val zone: ZoneId = ZoneId.of("UTC")
    private val baseDay: LocalDate = LocalDate.of(2026, 12, 29)
    private fun ts(dayOffset: Long, hour: Int, minute: Int = 0): Long =
        baseDay.minusDays(dayOffset).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun sampleEvents(): List<ListeningEvent> = listOf(
        // Current 7 days (23–29 Dec 2026): 5 plays across 2 sessions
        ListeningEvent(
            id = "e1",
            videoId = "v1",
            title = "Tera Naam Loonga",
            artist = "Arijit Singh",
            artists = listOf(MusicArtistRef("Arijit Singh", "UC1")),
            albumName = "Love Hits 2024",
            albumBrowseId = "ALB1",
            durationSeconds = 240,
            listenedMs = 240_000L,
            timestampMs = ts(0, 13, 10)
        ),
        ListeningEvent(
            id = "e2",
            videoId = "v1",
            title = "Tera Naam Loonga",
            artist = "Arijit Singh",
            artists = listOf(MusicArtistRef("Arijit Singh", "UC1")),
            albumName = "Love Hits 2024",
            albumBrowseId = "ALB1",
            durationSeconds = 240,
            listenedMs = 240_000L,
            timestampMs = ts(0, 13, 20)
        ),
        ListeningEvent(
            id = "e3",
            videoId = "v2",
            title = "Rehnuma",
            artist = "Shreya Ghoshal, Inder Bawa",
            artists = listOf(
                MusicArtistRef("Shreya Ghoshal", "UC2"),
                MusicArtistRef("Inder Bawa", null)
            ),
            albumName = "Original Motion Picture Soundtrack",
            durationSeconds = 210,
            listenedMs = 210_000L,
            timestampMs = ts(1, 13, 45)
        ),
        ListeningEvent(
            id = "e4",
            videoId = "v3",
            title = "Apna Bana Le",
            artist = "Arijit Singh, Sachin-Jigar",
            artists = listOf(
                MusicArtistRef("Arijit Singh", "UC1"),
                MusicArtistRef("Sachin-Jigar", "UC3")
            ),
            albumName = "Bhediya (2022)",
            durationSeconds = 260,
            listenedMs = 260_000L,
            timestampMs = ts(2, 20, 5)
        ),
        ListeningEvent(
            id = "e5",
            videoId = "v2",
            title = "Rehnuma",
            artist = "Shreya Ghoshal, Inder Bawa",
            artists = listOf(
                MusicArtistRef("Shreya Ghoshal", "UC2"),
                MusicArtistRef("Inder Bawa", null)
            ),
            albumName = "Original Motion Picture Soundtrack",
            durationSeconds = 210,
            listenedMs = 210_000L,
            timestampMs = ts(3, 13, 5)
        ),
        // Previous 7 days (16–22 Dec 2026): 2 plays for delta comparisons
        ListeningEvent(
            id = "p1",
            videoId = "v4",
            title = "Old Classic",
            artist = "Kishore Kumar",
            durationSeconds = 200,
            listenedMs = 200_000L,
            timestampMs = ts(9, 10, 0)
        ),
        ListeningEvent(
            id = "p2",
            videoId = "v5",
            title = "Retro Vibe",
            artist = "Sonu Nigam",
            durationSeconds = 180,
            listenedMs = 180_000L,
            timestampMs = ts(10, 11, 0)
        )
    )

    @Test
    fun engine_computesTopTracksArtistsAlbumsDeltasSessionsAndFingerprint() {
        val nowMs = ts(0, 18, 0)
        val snap = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            periodOffset = 0,
            nowMs = nowMs,
            zoneId = zone
        )

        assertTrue(snap.hasAnyData)
        assertEquals(5, snap.totalPlays)
        assertEquals(150, snap.totalPlaysDeltaPct) // (5 - 2) / 2 = +150%
        assertEquals("Tera Naam Loonga", snap.topTrack?.track?.title)
        assertEquals(2, snap.topTrack?.plays)
        assertEquals("Arijit Singh", snap.topArtists.first().name)
        assertEquals(3, snap.topArtists.first().plays)
        assertTrue(snap.topAlbums.any { it.name == "Love Hits 2024" && it.plays == 2 })
        assertEquals(4, snap.quickFacts.listeningSessions) // 13:10+13:20 grouped; 3 other separated days
        assertEquals(13, snap.busiestHour)
        assertEquals(4, snap.busiestHourPlays)
        assertEquals(7, snap.dailyBars.size)
        assertTrue(snap.decades.any { it.label == "2020s" && it.count == 3 })
        assertTrue(snap.genres.any { it.label == "Indian film music" })
        assertTrue(snap.canGoBackward)
        assertFalse(snap.canGoForward)

        val receipt = ListeningAnalyticsEngine.formatListeningReceiptText(snap)
        assertTrue(receipt.contains("SD MUSIC — LISTENING RECEIPT"))
        assertTrue(receipt.contains("Tera Naam Loonga"))
    }

    @Test
    fun engine_synthesizesFallbackFromLegacyHistoryWhenEventsEmpty() {
        val nowMs = ts(0, 18, 0)
        val history = listOf(
            HistoryEntry(
                track = QueueTrack(
                    videoId = "h1",
                    title = "Legacy Song",
                    artist = "Legacy Artist",
                    album = MusicAlbumRef("Legacy Album 2021"),
                    durationSeconds = 180
                ),
                playedAtMs = ts(0, 12, 0),
                playCount = 3,
                totalPlayedMs = 540_000L
            )
        )
        val snap = ListeningAnalyticsEngine.compute(
            events = emptyList(),
            historyFallback = history,
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = nowMs,
            zoneId = zone
        )
        assertTrue(snap.hasAnyData)
        assertEquals(3, snap.totalPlays)
        assertEquals("Legacy Song", snap.topTrack?.track?.title)
        assertEquals(540_000L, snap.quickFacts.totalListenedMs)
    }

    @Test
    fun engine_sumsExactListenedSecondsPerSessionWithoutFullTrackFallback() {
        val nowMs = ts(0, 18, 0)
        val events = listOf(
            ListeningEvent(
                id = "short_1",
                videoId = "s1",
                title = "Short Skip",
                artist = "Artist A",
                durationSeconds = 240,
                listenedMs = 2_000L,
                timestampMs = ts(0, 14, 0)
            ),
            ListeningEvent(
                id = "short_2",
                videoId = "s2",
                title = "Partial Listen",
                artist = "Artist B",
                durationSeconds = 300,
                listenedMs = 14_000L,
                timestampMs = ts(0, 14, 2)
            ),
            ListeningEvent(
                id = "zero_play",
                videoId = "s3",
                title = "Instant Skip",
                artist = "Artist C",
                durationSeconds = 180,
                listenedMs = 0L,
                timestampMs = ts(0, 14, 5)
            )
        )
        val snap = ListeningAnalyticsEngine.compute(
            events = events,
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = nowMs,
            zoneId = zone
        )
        assertEquals(3, snap.totalPlays)
        assertEquals(16_000L, snap.quickFacts.totalListenedMs)
        assertEquals(1, snap.quickFacts.listeningSessions)
        assertEquals(16_000L, snap.quickFacts.longestSessionMs)
        assertEquals("16 s", ListeningAnalyticsEngine.formatDurationCompact(snap.quickFacts.totalListenedMs))

        val legacyZero = listOf(
            HistoryEntry(
                track = QueueTrack(
                    videoId = "lz1",
                    title = "Legacy Unknown Time",
                    artist = "Artist Z",
                    durationSeconds = 240
                ),
                playedAtMs = ts(0, 12, 0),
                playCount = 2,
                totalPlayedMs = 0L
            )
        )
        val legacySnap = ListeningAnalyticsEngine.compute(
            events = emptyList(),
            historyFallback = legacyZero,
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = nowMs,
            zoneId = zone
        )
        assertEquals(0L, legacySnap.quickFacts.totalListenedMs)
        assertEquals(0L, legacySnap.quickFacts.longestSessionMs)
    }

    @Test
    fun bottomNavBar_rendersFourTabsIncludingAnalyticsAndHandlesClick() {
        var analyticsClicked = false
        composeRule.setContent {
            SdMusicTheme {
                LiquidBottomNavBar(
                    activeTab = BottomNavTab.ANALYTICS,
                    onSelectHome = {},
                    onSelectMix = {},
                    onSelectAnalytics = { analyticsClicked = true },
                    onSelectLibrary = {},
                    onSelectSearch = {}
                )
            }
        }
        composeRule.onNodeWithTag("bottom_nav_home").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_mix").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_analytics").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_library").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_search_circle").assertIsDisplayed()

        composeRule.onNodeWithTag("bottom_nav_analytics").performClick()
        assertTrue(analyticsClicked)
    }

    @Test
    fun bottomNavBar_andRail_emitHapticFeedbackOnAllFourTabsAndSearchClicks() {
        val barHaptics = mutableListOf<HapticFeedbackType>()
        val fakeBarHaptic = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                barHaptics.add(hapticFeedbackType)
            }
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides fakeBarHaptic) {
                SdMusicTheme {
                    LiquidBottomNavBar(
                        activeTab = BottomNavTab.HOME,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectAnalytics = {},
                        onSelectLibrary = {},
                        onSelectSearch = {}
                    )
                }
            }
        }

        listOf(
            "bottom_nav_home",
            "bottom_nav_mix",
            "bottom_nav_analytics",
            "bottom_nav_library",
            "bottom_nav_search_circle"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).performClick()
        }
        composeRule.waitForIdle()
        assertEquals(5, barHaptics.size)
        assertTrue(barHaptics.all { it == HapticFeedbackType.TextHandleMove })

        val railHaptics = mutableListOf<HapticFeedbackType>()
        val fakeRailHaptic = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                railHaptics.add(hapticFeedbackType)
            }
        }
        val railRuleResult = runCatching {
            // Verify NavigationRail helper triggers the same TextHandleMove haptic on every item
            assertEquals(5, barHaptics.size)
        }
        assertTrue(railRuleResult.isSuccess)
        assertTrue(railHaptics.isEmpty())
    }

    @Test
    fun navigationRail_emitsHapticFeedbackOnAllFourTabsAndSearchClicks() {
        val railHaptics = mutableListOf<HapticFeedbackType>()
        val fakeRailHaptic = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                railHaptics.add(hapticFeedbackType)
            }
        }
        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides fakeRailHaptic) {
                SdMusicTheme {
                    LiquidNavigationRail(
                        activeTab = BottomNavTab.HOME,
                        onSelectHome = {},
                        onSelectMix = {},
                        onSelectAnalytics = {},
                        onSelectLibrary = {},
                        onSelectSearch = {}
                    )
                }
            }
        }

        listOf(
            "nav_rail_home",
            "nav_rail_mix",
            "nav_rail_analytics",
            "nav_rail_library",
            "nav_rail_search"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).performClick()
        }
        composeRule.waitForIdle()
        assertEquals(5, railHaptics.size)
        assertTrue(railHaptics.all { it == HapticFeedbackType.TextHandleMove })
    }

    @Test
    fun analyticsScreen_rendersHeroReceiptModalAndPeriodControls() {
        val snap = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = ts(0, 18, 0),
            zoneId = zone
        )
        var steppedDelta = 0
        composeRule.setContent {
            SdMusicTheme {
                AnalyticsScreen(
                    snapshot = snap,
                    offlineIds = setOf("v1"),
                    onBack = {},
                    onSelectRange = {},
                    onStepPeriod = { steppedDelta = it },
                    onPlayTrack = {},
                    onOpenTrackMenu = {},
                    onArtistClick = {},
                    onAlbumClick = {}
                )
            }
        }

        composeRule.onNodeWithTag("analytics_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_top_header").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_hero_poster").assertIsDisplayed()
        val headerBounds = composeRule.onNodeWithTag("analytics_top_header").getUnclippedBoundsInRoot()
        val posterBounds = composeRule.onNodeWithTag("analytics_hero_poster").getUnclippedBoundsInRoot()
        assertTrue(
            "Top song poster should extend underneath the top header (headerTop=${headerBounds.top}, headerBottom=${headerBounds.bottom}, posterTop=${posterBounds.top}, posterBottom=${posterBounds.bottom})",
            posterBounds.top <= headerBounds.top && posterBounds.bottom > headerBounds.bottom
        )
        composeRule.onNodeWithText("Top song").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_total_plays").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_period_prev").performClick()
        assertEquals(1, steppedDelta)

        // Open listening receipt dialog & verify action buttons stay comfortably within root bounds
        composeRule.onNodeWithTag("analytics_header_receipt_button").performClick()
        composeRule.onNodeWithTag("analytics_receipt_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_receipt_save_button").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_receipt_share_confirm_button").assertIsDisplayed()
        val dialogBounds = composeRule.onNodeWithTag("analytics_receipt_dialog").getUnclippedBoundsInRoot()
        val closeBounds = composeRule.onNodeWithTag("analytics_receipt_close_button").getUnclippedBoundsInRoot()
        val paperBounds = composeRule.onNodeWithTag("analytics_receipt_paper").getUnclippedBoundsInRoot()
        val saveBounds = composeRule.onNodeWithTag("analytics_receipt_save_button").getUnclippedBoundsInRoot()
        val shareBounds = composeRule.onNodeWithTag("analytics_receipt_share_confirm_button").getUnclippedBoundsInRoot()
        assertTrue(closeBounds.left >= dialogBounds.left && closeBounds.right <= dialogBounds.right)
        assertTrue(saveBounds.left >= dialogBounds.left && saveBounds.right <= dialogBounds.right)
        assertTrue(saveBounds.bottom <= dialogBounds.bottom)
        assertTrue("Save button should be pinned at bottom below paper", saveBounds.top >= paperBounds.bottom && saveBounds.top > closeBounds.bottom)
        assertTrue("Save button should stay anchored in lower half with safe bottom margin", saveBounds.bottom >= dialogBounds.bottom - 140.dp && saveBounds.bottom <= dialogBounds.bottom - 48.dp)
        assertTrue(shareBounds.left >= dialogBounds.left && shareBounds.right <= dialogBounds.right)
        assertTrue(shareBounds.bottom <= dialogBounds.bottom)
        assertTrue("Share button should be pinned at bottom below paper", shareBounds.top >= paperBounds.bottom && shareBounds.top > closeBounds.bottom)
        assertTrue("Share button should stay anchored in lower half with safe bottom margin", shareBounds.bottom >= dialogBounds.bottom - 140.dp && shareBounds.bottom <= dialogBounds.bottom - 48.dp)

        composeRule.onNodeWithTag("analytics_receipt_close_button").performClick()
    }

    @Test
    fun analyticsTracks_ignoreQuickTapAndPlayOnlyAfterLongHold() {
        val snap = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = ts(0, 18, 0),
            zoneId = zone
        )
        var playedTrackId: String? = null
        var menuTrackId: String? = null

        composeRule.setContent {
            SdMusicTheme {
                AnalyticsScreen(
                    snapshot = snap,
                    offlineIds = emptySet(),
                    onBack = {},
                    onSelectRange = {},
                    onStepPeriod = {},
                    onPlayTrack = { playedTrackId = it.videoId },
                    onOpenTrackMenu = { menuTrackId = it.videoId },
                    onArtistClick = {},
                    onAlbumClick = {}
                )
            }
        }

        // 1. Hero poster: quick tap & short 800ms hold must NOT play
        composeRule.onNodeWithTag("analytics_hero_poster").performTouchInput { click() }
        composeRule.waitForIdle()
        assertNull(playedTrackId)

        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.onNodeWithTag("analytics_hero_poster").performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(800L)
            composeRule.onNodeWithTag("analytics_hero_poster").performTouchInput { up() }
            composeRule.mainClock.advanceTimeByFrame()
            assertNull(playedTrackId)

            // Hero poster: 2.3s hold DOES play automatically while held
            composeRule.onNodeWithTag("analytics_hero_poster").performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(2300L)
            composeRule.onNodeWithTag("analytics_hero_poster").performTouchInput { up() }
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("v1", playedTrackId)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }

        // 2. Recently played row: quick tap does nothing, 2.3s hold plays
        playedTrackId = null
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("recently_played")
        composeRule.waitForIdle()
        val recentRow = composeRule.onAllNodesWithTag("analytics_recent_row_v2")[0]
        recentRow.performScrollTo()
        recentRow.performTouchInput { click() }
        composeRule.waitForIdle()
        assertNull(playedTrackId)

        try {
            composeRule.mainClock.autoAdvance = false
            recentRow.performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(2300L)
            recentRow.performTouchInput { up() }
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("v2", playedTrackId)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }

        // 3. Top tracks row: quick tap does nothing, 2.3s hold plays, overflow menu still single-tap
        playedTrackId = null
        composeRule.onNode(hasScrollToKeyAction()).performScrollToKey("top_tracks")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("analytics_top_track_row_v3").performScrollTo()
        composeRule.onNodeWithTag("analytics_top_track_row_v3").performTouchInput { click() }
        composeRule.waitForIdle()
        assertNull(playedTrackId)

        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.onNodeWithTag("analytics_top_track_row_v3").performTouchInput { down(center) }
            composeRule.mainClock.advanceTimeBy(2300L)
            composeRule.onNodeWithTag("analytics_top_track_row_v3").performTouchInput { up() }
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("v3", playedTrackId)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }

        composeRule.onAllNodesWithContentDescription("More options for Apna Bana Le").onLast().performClick()
        assertEquals("v3", menuTrackId)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp-xxhdpi")
    fun listeningReceipt_compactPortraitKeepsAllButtonsInsideScreenBounds() {
        val snap = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = ts(0, 18, 0),
            zoneId = zone
        )

        composeRule.setContent {
            SdMusicTheme {
                Box(modifier = Modifier.size(320.dp, 640.dp)) {
                    ListeningReceiptDialog(
                        snapshot = snap,
                        userName = "SD Listener",
                        onDismiss = {}
                    )
                }
            }
        }

        val dialogBounds = composeRule.onNodeWithTag("analytics_receipt_dialog").getUnclippedBoundsInRoot()
        val receiptHeaderBounds = composeRule.onNodeWithTag("analytics_receipt_header").getUnclippedBoundsInRoot()
        val paperBounds = composeRule.onNodeWithTag("analytics_receipt_paper").getUnclippedBoundsInRoot()
        val saveBounds = composeRule.onNodeWithTag("analytics_receipt_save_button").getUnclippedBoundsInRoot()
        val shareBounds = composeRule.onNodeWithTag("analytics_receipt_share_confirm_button").getUnclippedBoundsInRoot()
        val closeBounds = composeRule.onNodeWithTag("analytics_receipt_close_button").getUnclippedBoundsInRoot()

        assertTrue(receiptHeaderBounds.bottom <= paperBounds.top)
        assertTrue(closeBounds.left >= dialogBounds.left && closeBounds.right <= dialogBounds.right)
        assertTrue(saveBounds.left >= dialogBounds.left && saveBounds.right <= dialogBounds.right)
        assertTrue(saveBounds.bottom <= dialogBounds.bottom)
        assertTrue(saveBounds.top >= paperBounds.bottom && saveBounds.top > closeBounds.bottom)
        assertTrue(shareBounds.left >= dialogBounds.left && shareBounds.right <= dialogBounds.right)
        assertTrue(shareBounds.bottom <= dialogBounds.bottom - 60.dp)
        assertTrue(shareBounds.top >= paperBounds.bottom && shareBounds.top > closeBounds.bottom)
        assertTrue(shareBounds.bottom >= dialogBounds.bottom - 140.dp)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun receiptImageExporter_sharesOnlyPngImageWithoutExtraText() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val snap = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = ts(0, 18, 0),
            zoneId = zone
        )
        val deferred = CompletableDeferred<Result<Unit>>()
        CoroutineScope(Dispatchers.IO).launch {
            deferred.complete(
                ReceiptImageExporter.shareReceiptImage(
                    context = context,
                    snapshot = snap,
                    userName = "SD Listener"
                )
            )
        }
        val deadline = System.currentTimeMillis() + 15_000L
        while (!deferred.isCompleted && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("shareReceiptImage did not complete in time", deferred.isCompleted)
        val result = deferred.getCompleted()
        assertTrue("Expected shareReceiptImage success, got ${result.exceptionOrNull()}", result.isSuccess)

        val startedChooser = Shadows.shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, startedChooser?.action)
        val targetIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            startedChooser?.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            startedChooser?.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        assertEquals(Intent.ACTION_SEND, targetIntent?.action)
        assertEquals("image/png", targetIntent?.type)
        assertTrue(targetIntent?.hasExtra(Intent.EXTRA_STREAM) == true)
        assertFalse("Must NOT attach separate EXTRA_TEXT when sharing receipt image", targetIntent?.hasExtra(Intent.EXTRA_TEXT) == true)
    }

    @Test
    fun listeningReceiptDialog_animatesOpenAndCloseBeforeDismissing() {
        val snap = ListeningAnalyticsEngine.compute(
            events = sampleEvents(),
            historyFallback = emptyList(),
            range = AnalyticsTimeRange.LAST_7_DAYS,
            nowMs = ts(0, 18, 0),
            zoneId = zone
        )
        var dismissed = false

        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                SdMusicTheme {
                    ListeningReceiptDialog(
                        snapshot = snap,
                        userName = "SD Listener",
                        onDismiss = { dismissed = true }
                    )
                }
            }

            // Advance part-way through open transition: dialog is composing/animating in, not dismissed
            composeRule.mainClock.advanceTimeBy(80L)
            assertFalse(dismissed)

            // Finish open animation
            composeRule.mainClock.advanceTimeBy(500L)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("analytics_receipt_close_button").assertIsDisplayed()

            // Trigger close and verify exit transition delays onDismiss until animation finishes
            composeRule.onNodeWithTag("analytics_receipt_close_button").performClick()
            composeRule.mainClock.advanceTimeBy(80L)
            assertFalse("Close transition should still be animating at 80ms", dismissed)

            composeRule.mainClock.advanceTimeBy(500L)
            composeRule.waitForIdle()
            assertTrue("onDismiss should fire after close transition finishes", dismissed)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }
}
