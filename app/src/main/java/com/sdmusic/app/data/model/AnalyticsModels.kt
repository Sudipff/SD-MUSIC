package com.sdmusic.app.data.model

import androidx.compose.runtime.Immutable

/**
 * Compact persisted record for a single song play event.
 * Powers time-range filtering, heatmap calendars, listening sessions,
 * hourly fingerprints, and period-over-period comparisons.
 */
@Immutable
data class ListeningEvent(
    val id: String,
    val videoId: String,
    val title: String,
    val artist: String,
    val artists: List<MusicArtistRef> = emptyList(),
    val albumName: String? = null,
    val albumBrowseId: String? = null,
    val thumbnail: String = "",
    val durationSeconds: Int? = null,
    val listenedMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    val genre: String? = null,
    val releaseYear: Int? = null
) {
    fun toQueueTrack(): QueueTrack = QueueTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        artists = artists,
        album = albumName?.takeIf { it.isNotBlank() }?.let {
            MusicAlbumRef(name = it, browseId = albumBrowseId)
        },
        thumbnail = thumbnail,
        duration = durationSeconds?.takeIf { it > 0 }?.let { secs ->
            val m = secs / 60
            val s = secs % 60
            "%d:%02d".format(m, s)
        },
        durationSeconds = durationSeconds
    )
}

enum class AnalyticsTimeRange(val label: String, val days: Int) {
    LAST_7_DAYS("Last 7 days", 7),
    LAST_30_DAYS("Last 30 days", 30),
    LAST_90_DAYS("Last 90 days", 90),
    THIS_YEAR("This year", 365),
    ALL_TIME("All time", 0)
}

@Immutable
data class AnalyticsQuickFacts(
    val totalListenedMs: Long = 0L,
    val totalListenedDeltaPct: Int? = null,
    val averagePerDay: Int = 0,
    val averagePerDayDeltaPct: Int? = null,
    val mostActiveDayPlays: Int = 0,
    val mostActiveDayLabel: String = "—",
    val mostActiveDayDelta: Int? = null,
    val uniqueArtists: Int = 0,
    val uniqueArtistsDeltaPct: Int? = null,
    val listeningSessions: Int = 0,
    val listeningSessionsDeltaPct: Int? = null,
    val longestSessionMs: Long = 0L,
    val longestSessionDateLabel: String = "—"
)

@Immutable
data class AnalyticsCalendarDay(
    val epochDay: Long,
    val dateLabel: String,
    val monthLabel: String,
    val dayOfWeek: Int, // 0 = Mon .. 6 = Sun
    val weekIndex: Int,
    val plays: Int,
    val intensityLevel: Int // 0..4
)

@Immutable
data class AnalyticsMilestone(
    val key: String,
    val currentValue: Long,
    val displayedMilestone: Long,
    val unitLabel: String,
    val achievedDateLabel: String? = null,
    val nextTarget: Long,
    val progressFraction: Float
)

@Immutable
data class AnalyticsArtistStat(
    val name: String,
    val browseId: String? = null,
    val thumbnail: String = "",
    val plays: Int
)

@Immutable
data class AnalyticsAlbumStat(
    val name: String,
    val browseId: String? = null,
    val artistsLabel: String,
    val thumbnail: String = "",
    val plays: Int
)

@Immutable
data class AnalyticsTrackStat(
    val track: QueueTrack,
    val plays: Int,
    val listenedMs: Long
)

@Immutable
data class AnalyticsMusicRatio(
    val songs: Int = 0,
    val previousSongs: Int = 0,
    val albums: Int = 0,
    val previousAlbums: Int = 0,
    val artists: Int = 0,
    val previousArtists: Int = 0
)

@Immutable
data class AnalyticsLabeledCount(
    val label: String,
    val count: Int,
    val fraction: Float
)

@Immutable
data class AnalyticsDailyBar(
    val label: String,
    val plays: Int,
    val fraction: Float
)

@Immutable
data class ListeningAnalyticsSnapshot(
    val range: AnalyticsTimeRange = AnalyticsTimeRange.LAST_7_DAYS,
    val periodOffset: Int = 0,
    val periodLabel: String = "",
    val canGoBackward: Boolean = true,
    val canGoForward: Boolean = false,
    val yearLabel: Int = 2026,
    val totalPlays: Int = 0,
    val totalPlaysDeltaPct: Int? = null,
    val topTrack: AnalyticsTrackStat? = null,
    val quickFacts: AnalyticsQuickFacts = AnalyticsQuickFacts(),
    val calendarDays: List<AnalyticsCalendarDay> = emptyList(),
    val calendarMonthHeaders: List<Pair<Int, String>> = emptyList(),
    val calendarTotalPlays: Int = 0,
    val calendarActiveDays: Int = 0,
    val milestones: List<AnalyticsMilestone> = emptyList(),
    val recentlyPlayed: List<ListeningEvent> = emptyList(),
    val topArtists: List<AnalyticsArtistStat> = emptyList(),
    val topAlbums: List<AnalyticsAlbumStat> = emptyList(),
    val topTracks: List<AnalyticsTrackStat> = emptyList(),
    val musicRatio: AnalyticsMusicRatio = AnalyticsMusicRatio(),
    val hourlyDistribution: List<Int> = List(24) { 0 },
    val busiestHour: Int = 0,
    val busiestHourPlays: Int = 0,
    val decades: List<AnalyticsLabeledCount> = emptyList(),
    val decadeCoveragePct: Int = 0,
    val genres: List<AnalyticsLabeledCount> = emptyList(),
    val genreCoveragePct: Int = 0,
    val dailyBars: List<AnalyticsDailyBar> = emptyList(),
    val hasAnyData: Boolean = false
)
