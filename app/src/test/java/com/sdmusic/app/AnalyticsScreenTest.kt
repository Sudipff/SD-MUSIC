package com.sdmusic.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.sdmusic.app.data.analytics.ListeningAnalyticsEngine
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.MusicAlbumRef
import com.sdmusic.app.data.model.MusicArtistRef
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.ui.components.BottomNavTab
import com.sdmusic.app.ui.components.LiquidBottomNavBar
import com.sdmusic.app.ui.screens.AnalyticsScreen
import com.sdmusic.app.ui.theme.SdMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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

        // Open listening receipt dialog
        composeRule.onNodeWithTag("analytics_header_receipt_button").performClick()
        composeRule.onNodeWithTag("analytics_receipt_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_receipt_save_button").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_receipt_share_confirm_button").assertIsDisplayed()
        composeRule.onNodeWithTag("analytics_receipt_close_button").performClick()
    }
}
