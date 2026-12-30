package com.sdmusic.app.data.analytics

import com.sdmusic.app.data.model.AnalyticsAlbumStat
import com.sdmusic.app.data.model.AnalyticsArtistStat
import com.sdmusic.app.data.model.AnalyticsCalendarDay
import com.sdmusic.app.data.model.AnalyticsDailyBar
import com.sdmusic.app.data.model.AnalyticsLabeledCount
import com.sdmusic.app.data.model.AnalyticsMilestone
import com.sdmusic.app.data.model.AnalyticsMusicRatio
import com.sdmusic.app.data.model.AnalyticsQuickFacts
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.AnalyticsTrackStat
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.ListeningAnalyticsSnapshot
import com.sdmusic.app.data.model.ListeningEvent
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure Kotlin analytics engine that aggregates [ListeningEvent] streams (with graceful fallback
 * from aggregated [HistoryEntry] rows) into the full Listening Analytics dashboard snapshot.
 */
object ListeningAnalyticsEngine {

    private const val SESSION_GAP_MS = 30L * 60L * 1000L
    private const val DEFAULT_PLAY_DURATION_MS = 3L * 60L * 1000L
    private const val CALENDAR_WEEKS = 22
    private val MILESTONE_LADDER = longArrayOf(
        10, 25, 50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000, 25_000, 50_000, 100_000
    )
    private val YEAR_REGEX = Regex("\\b(19[5-9]\\d|20[0-2]\\d)\\b")
    private val DAY_MONTH_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val DAY_MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
    private val TIME_DAY_FMT = DateTimeFormatter.ofPattern("HH:mm · d MMM", Locale.ENGLISH)

    private val GENRE_RULES: List<Pair<String, List<String>>> = listOf(
        "Indian film music" to listOf(
            "bollywood", "from \"", "original motion picture", "soundtrack", "ost",
            "arijit", "shreya", "pritam", "mithoon", "jubin", "ankit tiwari", "badshah",
            "neha kakkar", "vishal", "shekhar", "rahman", "sonu nigam", "kumar sanu",
            "udit narayan", "alka yagnik", "atif", "sachin-jigar", "payal dev", "tanishk",
            "sadak", "aashiqui", "bhediya", "kabir", "movie", "film", "reprise", "duet"
        ),
        "Bengali music" to listOf(
            "bengali", "bangla", "rabindra", "nazrul", "anupam", "arjit", "fossils",
            "rupam", "artcell", "tahsan", "habib", "monali", "lagnajita", "tomay",
            "bhalobasha", "mon", "kolkata", "shironamhin", "warfeze"
        ),
        "Indian indie" to listOf(
            "indie", "unplugged", "acoustic", "prateek", "anuv", "jasleen", "ritviz",
            "when chai met toast", "local train", "coke studio", "khushbu", "indie pop"
        ),
        "Desi hip-hop" to listOf(
            "hip-hop", "hip hop", "rap", "raftaar", "divine", "emiway", "mc stan",
            "krsna", "seedhe maut", "king", "yo yo", "honey singh", "badshah", "drill"
        ),
        "Raga rock" to listOf(
            "rock", "metal", "guitar", "band", "anthem", "grunge", "punk", "alt-rock"
        ),
        "Lo-fi & chill" to listOf(
            "lofi", "lo-fi", "slowed", "reverb", "chill", "study", "sleep", "ambient"
        ),
        "Electronic & dance" to listOf(
            "edm", "remix", "dj", "house", "techno", "dance", "club", "trance", "electro"
        ),
        "Pop" to listOf(
            "pop", "taylor swift", "the weeknd", "dua lipa", "ed sheeran", "ariana",
            "justin bieber", "billie eilish", "bruno mars", "coldplay", "maroon 5"
        ),
        "K-pop" to listOf(
            "bts", "blackpink", "k-pop", "kpop", "newjeans", "jung kook", "stray kids", "twice"
        ),
        "Devotional" to listOf(
            "bhajan", "aarti", "mantra", "chalisa", "devotional", "nasheed", "qawwali", "sufi"
        ),
        "Punjabi pop" to listOf(
            "punjabi", "diljit", "ap dhillon", "sidhu", "moose wala", "karan aujla",
            "guru randhawa", "hardy sandhu", "b praak"
        )
    )

    fun compute(
        events: List<ListeningEvent>,
        historyFallback: List<HistoryEntry>,
        range: AnalyticsTimeRange,
        periodOffset: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        earliestTimestampMsOverride: Long? = null
    ): ListeningAnalyticsSnapshot {
        val normalizedOffset = periodOffset.coerceAtLeast(0)
        val sourceEvents = rememberEffectiveEvents(events, historyFallback)
            .sortedByDescending { it.timestampMs }

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val resolvedEarliestMs = listOfNotNull(
            sourceEvents.lastOrNull()?.timestampMs,
            earliestTimestampMsOverride
        ).minOrNull()
        val earliestDate = resolvedEarliestMs?.let {
            Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate()
        } ?: today

        val (startDate, endDate, prevStartDate, prevEndDate) = resolveWindow(
            today = today,
            earliestDate = earliestDate,
            range = range,
            offset = normalizedOffset
        )

        val windowStartMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val windowEndMs = endDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
        val prevStartMs = prevStartDate?.atStartOfDay(zoneId)?.toInstant()?.toEpochMilli()
        val prevEndMs = prevEndDate?.plusDays(1)?.atStartOfDay(zoneId)?.toInstant()?.toEpochMilli()?.minus(1L)

        val currentEvents = sourceEvents.filter { it.timestampMs in windowStartMs..windowEndMs }
        val prevEvents = if (prevStartMs != null && prevEndMs != null) {
            sourceEvents.filter { it.timestampMs in prevStartMs..prevEndMs }
        } else {
            emptyList()
        }

        val periodLabel = when (range) {
            AnalyticsTimeRange.THIS_YEAR -> startDate.year.toString()
            AnalyticsTimeRange.ALL_TIME -> {
                if (sourceEvents.isEmpty()) "All time"
                else "${earliestDate.format(MONTH_YEAR_FMT)} – ${today.format(MONTH_YEAR_FMT)}"
            }
            else -> {
                if (startDate.year == endDate.year) {
                    if (startDate.month == endDate.month) {
                        "${startDate.dayOfMonth} – ${endDate.format(DAY_MONTH_YEAR_FMT)}"
                    } else {
                        "${startDate.format(DAY_MONTH_FMT)} – ${endDate.format(DAY_MONTH_YEAR_FMT)}"
                    }
                } else {
                    "${startDate.format(DAY_MONTH_YEAR_FMT)} – ${endDate.format(DAY_MONTH_YEAR_FMT)}"
                }
            }
        }

        val canGoBackward = range != AnalyticsTimeRange.ALL_TIME && earliestDate.isBefore(startDate)
        val canGoForward = range != AnalyticsTimeRange.ALL_TIME && normalizedOffset > 0

        val totalPlays = currentEvents.size
        val prevPlays = prevEvents.size
        val totalPlaysDeltaPct = if (range == AnalyticsTimeRange.ALL_TIME) null else percentDelta(totalPlays.toLong(), prevPlays.toLong())

        val totalListenedMs = currentEvents.sumOf(::effectiveListenedMs)
        val prevListenedMs = prevEvents.sumOf(::effectiveListenedMs)
        val totalListenedDeltaPct = if (range == AnalyticsTimeRange.ALL_TIME) null else percentDelta(totalListenedMs, prevListenedMs)

        val spanDays = (endDate.toEpochDay() - startDate.toEpochDay() + 1L).coerceAtLeast(1L).toInt()
        val prevSpanDays = if (prevStartDate != null && prevEndDate != null) {
            (prevEndDate.toEpochDay() - prevStartDate.toEpochDay() + 1L).coerceAtLeast(1L).toInt()
        } else 1
        val avgPerDay = if (totalPlays == 0) 0 else (totalPlays.toFloat() / spanDays.toFloat()).roundToInt()
        val prevAvgPerDay = if (prevPlays == 0) 0 else (prevPlays.toFloat() / prevSpanDays.toFloat()).roundToInt()
        val avgDeltaPct = if (range == AnalyticsTimeRange.ALL_TIME) null else percentDelta(avgPerDay.toLong(), prevAvgPerDay.toLong())

        val playsByDay = currentEvents.groupBy {
            Instant.ofEpochMilli(it.timestampMs).atZone(zoneId).toLocalDate()
        }
        val prevPlaysByDay = prevEvents.groupBy {
            Instant.ofEpochMilli(it.timestampMs).atZone(zoneId).toLocalDate()
        }
        val mostActiveEntry = playsByDay.maxByOrNull { it.value.size }
        val prevMostActivePlays = prevPlaysByDay.maxOfOrNull { it.value.size } ?: 0
        val mostActiveDelta = if (range == AnalyticsTimeRange.ALL_TIME || mostActiveEntry == null || prevEvents.isEmpty()) {
            null
        } else {
            mostActiveEntry.value.size - prevMostActivePlays
        }

        val currentArtistMap = aggregateArtists(currentEvents)
        val prevArtistMap = aggregateArtists(prevEvents)
        val uniqueArtistsDeltaPct = if (range == AnalyticsTimeRange.ALL_TIME) null
        else percentDelta(currentArtistMap.size.toLong(), prevArtistMap.size.toLong())

        val sessions = computeSessions(currentEvents)
        val prevSessions = computeSessions(prevEvents)
        val sessionsDeltaPct = if (range == AnalyticsTimeRange.ALL_TIME) null
        else percentDelta(sessions.size.toLong(), prevSessions.size.toLong())
        val longestSession = sessions.maxByOrNull { it.durationMs }
        val longestSessionDateLabel = longestSession?.let {
            Instant.ofEpochMilli(it.startMs).atZone(zoneId).toLocalDate().format(DAY_MONTH_FMT)
        } ?: "—"

        val topTracks = aggregateTracks(currentEvents)
        val topArtists = currentArtistMap.values
            .sortedWith(compareByDescending<AnalyticsArtistStat> { it.plays }.thenBy { it.name })
        val topAlbums = aggregateAlbums(currentEvents)

        val currentUniqueSongs = topTracks.size
        val prevUniqueSongs = aggregateTracks(prevEvents).size
        val currentUniqueAlbums = topAlbums.size
        val prevUniqueAlbums = aggregateAlbums(prevEvents).size

        val calendarResult = buildCalendar(
            events = sourceEvents,
            today = today,
            zoneId = zoneId
        )

        val activeYear = endDate.year
        val yearEvents = sourceEvents.filter {
            Instant.ofEpochMilli(it.timestampMs).atZone(zoneId).year == activeYear
        }
        val milestones = buildMilestones(yearEvents, zoneId)

        val hourly = IntArray(24)
        for (ev in currentEvents) {
            val h = Instant.ofEpochMilli(ev.timestampMs).atZone(zoneId).hour
            if (h in 0..23) hourly[h]++
        }
        val busiestHour = hourly.indices.maxByOrNull { hourly[it] } ?: 0
        val busiestHourPlays = hourly.getOrElse(busiestHour) { 0 }

        val (decades, decadeCoveragePct) = buildDecades(currentEvents)
        val (genres, genreCoveragePct) = buildGenres(currentEvents)
        val dailyBars = buildDailyBars(
            playsByDay = playsByDay,
            startDate = startDate,
            endDate = endDate,
            range = range
        )

        return ListeningAnalyticsSnapshot(
            range = range,
            periodOffset = normalizedOffset,
            periodLabel = periodLabel,
            canGoBackward = canGoBackward,
            canGoForward = canGoForward,
            yearLabel = activeYear,
            totalPlays = totalPlays,
            totalPlaysDeltaPct = totalPlaysDeltaPct,
            topTrack = topTracks.firstOrNull(),
            quickFacts = AnalyticsQuickFacts(
                totalListenedMs = totalListenedMs,
                totalListenedDeltaPct = totalListenedDeltaPct,
                averagePerDay = avgPerDay,
                averagePerDayDeltaPct = avgDeltaPct,
                mostActiveDayPlays = mostActiveEntry?.value?.size ?: 0,
                mostActiveDayLabel = mostActiveEntry?.key?.format(DAY_MONTH_FMT) ?: "—",
                mostActiveDayDelta = mostActiveDelta,
                uniqueArtists = currentArtistMap.size,
                uniqueArtistsDeltaPct = uniqueArtistsDeltaPct,
                listeningSessions = sessions.size,
                listeningSessionsDeltaPct = sessionsDeltaPct,
                longestSessionMs = longestSession?.durationMs ?: 0L,
                longestSessionDateLabel = longestSessionDateLabel
            ),
            calendarDays = calendarResult.days,
            calendarMonthHeaders = calendarResult.monthHeaders,
            calendarTotalPlays = calendarResult.totalPlays,
            calendarActiveDays = calendarResult.activeDays,
            milestones = milestones,
            recentlyPlayed = currentEvents.ifEmpty { sourceEvents }.take(5),
            topArtists = topArtists,
            topAlbums = topAlbums,
            topTracks = topTracks,
            musicRatio = AnalyticsMusicRatio(
                songs = currentUniqueSongs,
                previousSongs = prevUniqueSongs,
                albums = currentUniqueAlbums,
                previousAlbums = prevUniqueAlbums,
                artists = currentArtistMap.size,
                previousArtists = prevArtistMap.size
            ),
            hourlyDistribution = hourly.toList(),
            busiestHour = busiestHour,
            busiestHourPlays = busiestHourPlays,
            decades = decades,
            decadeCoveragePct = decadeCoveragePct,
            genres = genres,
            genreCoveragePct = genreCoveragePct,
            dailyBars = dailyBars,
            hasAnyData = sourceEvents.isNotEmpty() || earliestTimestampMsOverride != null
        )
    }

    data class TimeRangeBounds(
        val currentStartMs: Long,
        val currentEndMs: Long,
        val queryStartMs: Long,
        val queryEndMs: Long,
        val supportStartMs: Long,
        val supportEndMs: Long
    )

    fun resolveTimeRangeBounds(
        range: AnalyticsTimeRange,
        periodOffset: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        earliestTimestampMs: Long? = null
    ): TimeRangeBounds {
        val normalizedOffset = periodOffset.coerceAtLeast(0)
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val earliestDate = earliestTimestampMs?.let {
            Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate()
        } ?: today
        val (startDate, endDate, prevStartDate, _) = resolveWindow(
            today = today,
            earliestDate = earliestDate,
            range = range,
            offset = normalizedOffset
        )
        val currentStartMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val currentEndMs = endDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
        val queryStartMs = (prevStartDate ?: startDate).atStartOfDay(zoneId).toInstant().toEpochMilli()
        val queryEndMs = currentEndMs

        val mondayOfCurrentWeek = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val calendarStart = mondayOfCurrentWeek.minusWeeks((CALENDAR_WEEKS - 1).toLong())
        val activeYear = endDate.year
        val yearStart = LocalDate.of(activeYear, 1, 1)
        val yearEnd = LocalDate.of(activeYear, 12, 31)
        val supportStart = minOf(calendarStart, yearStart)
        val supportEnd = maxOf(today, yearEnd)

        val supportStartMs = supportStart.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val supportEndMs = supportEnd.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
        return TimeRangeBounds(
            currentStartMs = currentStartMs,
            currentEndMs = currentEndMs,
            queryStartMs = queryStartMs,
            queryEndMs = queryEndMs,
            supportStartMs = supportStartMs,
            supportEndMs = supportEndMs
        )
    }

    fun formatDurationCompact(ms: Long): String {
        val totalMinutes = (ms / 60_000L).coerceAtLeast(0L)
        if (totalMinutes <= 0L) {
            val secs = (ms / 1_000L).coerceAtLeast(0L)
            return if (secs > 0L) "${secs} s" else "0 min"
        }
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return when {
            hours > 0L && mins > 0L -> "$hours h $mins min"
            hours > 0L -> "$hours h"
            else -> "$mins min"
        }
    }

    fun formatMinutesLabel(ms: Long): String {
        val mins = (ms / 60_000L).coerceAtLeast(0L)
        return if (mins <= 0L && ms > 0L) "<1 min" else "$mins min"
    }

    fun formatEventTimestamp(timestampMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        return Instant.ofEpochMilli(timestampMs).atZone(zoneId).format(TIME_DAY_FMT)
    }

    fun formatHourRange(hour: Int): String {
        val h = hour.coerceIn(0, 23)
        val next = (h + 1) % 24
        return "%02d:00 – %02d:00".format(h, next)
    }

    fun formatListeningReceiptText(snapshot: ListeningAnalyticsSnapshot): String {
        val sb = StringBuilder()
        sb.appendLine("SD MUSIC — LISTENING RECEIPT")
        sb.appendLine("Period: ${snapshot.periodLabel} (${snapshot.range.label})")
        sb.appendLine("--------------------------------")
        sb.appendLine("Songs played: ${snapshot.totalPlays}")
        sb.appendLine("Time listened: ${formatDurationCompact(snapshot.quickFacts.totalListenedMs)}")
        sb.appendLine("Artists: ${snapshot.quickFacts.uniqueArtists}")
        sb.appendLine("Sessions: ${snapshot.quickFacts.listeningSessions}")
        if (snapshot.topTracks.isNotEmpty()) {
            sb.appendLine("--------------------------------")
            sb.appendLine("TOP TRACKS")
            snapshot.topTracks.take(5).forEachIndexed { i, t ->
                sb.appendLine("${i + 1}. ${t.track.title} — ${t.plays}x (${formatMinutesLabel(t.listenedMs)})")
            }
        }
        if (snapshot.topArtists.isNotEmpty()) {
            sb.appendLine("--------------------------------")
            sb.appendLine("TOP ARTISTS")
            snapshot.topArtists.take(5).forEachIndexed { i, a ->
                sb.appendLine("${i + 1}. ${a.name} — ${a.plays} plays")
            }
        }
        sb.appendLine("--------------------------------")
        sb.appendLine("Busiest hour: ${formatHourRange(snapshot.busiestHour)}")
        return sb.toString().trim()
    }

    private fun rememberEffectiveEvents(
        events: List<ListeningEvent>,
        historyFallback: List<HistoryEntry>
    ): List<ListeningEvent> {
        if (events.isNotEmpty()) return events
        if (historyFallback.isEmpty()) return emptyList()
        // Synthesize lightweight events from legacy HistoryEntry records so analytics
        // works immediately before enough new individual play events accumulate.
        val out = ArrayList<ListeningEvent>(historyFallback.size)
        for (h in historyFallback) {
            val count = h.playCount.coerceIn(1, 25)
            val perPlayMs = if (h.totalPlayedMs > 0L) (h.totalPlayedMs / count) else {
                (h.track.durationSeconds?.toLong()?.times(1000L) ?: DEFAULT_PLAY_DURATION_MS)
            }
            for (i in 0 until count) {
                val ts = (h.playedAtMs - (i * 6L * 60_000L)).coerceAtLeast(1_000L)
                out.add(
                    ListeningEvent(
                        id = "legacy_${h.track.videoId}_$i",
                        videoId = h.track.videoId,
                        title = h.track.title,
                        artist = h.track.artist,
                        artists = h.track.artists,
                        albumName = h.track.album?.name,
                        albumBrowseId = h.track.album?.browseId,
                        thumbnail = h.track.thumbnail,
                        durationSeconds = h.track.durationSeconds,
                        listenedMs = perPlayMs,
                        timestampMs = ts
                    )
                )
            }
        }
        return out
    }

    private data class DateWindow(
        val start: LocalDate,
        val end: LocalDate,
        val prevStart: LocalDate?,
        val prevEnd: LocalDate?
    )

    private fun resolveWindow(
        today: LocalDate,
        earliestDate: LocalDate,
        range: AnalyticsTimeRange,
        offset: Int
    ): DateWindow {
        return when (range) {
            AnalyticsTimeRange.LAST_7_DAYS,
            AnalyticsTimeRange.LAST_30_DAYS,
            AnalyticsTimeRange.LAST_90_DAYS -> {
                val days = range.days.toLong()
                val end = today.minusDays(days * offset)
                val start = end.minusDays(days - 1L)
                val prevEnd = start.minusDays(1L)
                val prevStart = prevEnd.minusDays(days - 1L)
                DateWindow(start, end, prevStart, prevEnd)
            }
            AnalyticsTimeRange.THIS_YEAR -> {
                val targetYear = today.year - offset
                val start = LocalDate.of(targetYear, 1, 1)
                val end = if (targetYear == today.year) today else LocalDate.of(targetYear, 12, 31)
                val prevStart = LocalDate.of(targetYear - 1, 1, 1)
                val prevEnd = if (targetYear == today.year) today.minusYears(1) else LocalDate.of(targetYear - 1, 12, 31)
                DateWindow(start, end, prevStart, prevEnd)
            }
            AnalyticsTimeRange.ALL_TIME -> {
                DateWindow(earliestDate, today, null, null)
            }
        }
    }

    private fun effectiveListenedMs(ev: ListeningEvent): Long {
        if (ev.listenedMs >= 5_000L) return ev.listenedMs
        val durSecs = ev.durationSeconds
        return if (durSecs != null && durSecs > 0) (durSecs * 1000L).coerceAtMost(15L * 60_000L)
        else DEFAULT_PLAY_DURATION_MS
    }

    private fun percentDelta(current: Long, previous: Long): Int? {
        if (current == 0L && previous == 0L) return null
        if (previous <= 0L) return 100
        return (((current - previous).toDouble() / previous.toDouble()) * 100.0).roundToInt()
    }

    private data class ListeningSession(val startMs: Long, val endMs: Long, val durationMs: Long)

    private fun computeSessions(events: List<ListeningEvent>): List<ListeningSession> {
        if (events.isEmpty()) return emptyList()
        val sorted = events.sortedBy { it.timestampMs }
        val sessions = ArrayList<ListeningSession>()
        var sessionStart = sorted.first().timestampMs
        var sessionEnd = sessionStart + effectiveListenedMs(sorted.first())
        for (i in 1 until sorted.size) {
            val ev = sorted[i]
            val evEnd = ev.timestampMs + effectiveListenedMs(ev)
            if (ev.timestampMs - sessionEnd <= SESSION_GAP_MS) {
                sessionEnd = maxOf(sessionEnd, evEnd)
            } else {
                sessions.add(ListeningSession(sessionStart, sessionEnd, (sessionEnd - sessionStart).coerceAtLeast(60_000L)))
                sessionStart = ev.timestampMs
                sessionEnd = evEnd
            }
        }
        sessions.add(ListeningSession(sessionStart, sessionEnd, (sessionEnd - sessionStart).coerceAtLeast(60_000L)))
        return sessions
    }

    private fun aggregateArtists(events: List<ListeningEvent>): Map<String, AnalyticsArtistStat> {
        val map = LinkedHashMap<String, AnalyticsArtistStat>()
        for (ev in events) {
            val artistEntries = extractArtists(ev)
            for ((name, browseId) in artistEntries) {
                val key = name.lowercase(Locale.ROOT)
                val cur = map[key]
                if (cur == null) {
                    map[key] = AnalyticsArtistStat(
                        name = name,
                        browseId = browseId,
                        thumbnail = ev.thumbnail,
                        plays = 1
                    )
                } else {
                    map[key] = cur.copy(
                        browseId = cur.browseId ?: browseId,
                        thumbnail = cur.thumbnail.ifBlank { ev.thumbnail },
                        plays = cur.plays + 1
                    )
                }
            }
        }
        return map
    }

    private fun extractArtists(ev: ListeningEvent): List<Pair<String, String?>> {
        if (ev.artists.isNotEmpty()) {
            return ev.artists
                .mapNotNull { ref -> ref.name.trim().takeIf { it.isNotEmpty() }?.let { it to ref.browseId } }
                .distinctBy { it.first.lowercase(Locale.ROOT) }
        }
        return ev.artist
            .split(",", "&", " feat. ", " ft. ", "•")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("Unknown Artist", ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .ifEmpty { listOf(ev.artist.ifBlank { "Unknown Artist" }) }
            .map { it to null }
    }

    private fun aggregateAlbums(events: List<ListeningEvent>): List<AnalyticsAlbumStat> {
        data class MutableAlbum(
            val name: String,
            var browseId: String?,
            val artists: LinkedHashSet<String>,
            var thumbnail: String,
            var plays: Int
        )
        val map = LinkedHashMap<String, MutableAlbum>()
        for (ev in events) {
            val albumName = ev.albumName?.trim().takeIf { !it.isNullOrBlank() } ?: continue
            val key = albumName.lowercase(Locale.ROOT)
            val entry = map.getOrPut(key) {
                MutableAlbum(
                    name = albumName,
                    browseId = ev.albumBrowseId,
                    artists = LinkedHashSet(),
                    thumbnail = ev.thumbnail,
                    plays = 0
                )
            }
            entry.browseId = entry.browseId ?: ev.albumBrowseId
            if (entry.thumbnail.isBlank()) entry.thumbnail = ev.thumbnail
            extractArtists(ev).forEach { entry.artists.add(it.first) }
            entry.plays++
        }
        return map.values
            .map {
                AnalyticsAlbumStat(
                    name = it.name,
                    browseId = it.browseId,
                    artistsLabel = it.artists.take(4).joinToString(", "),
                    thumbnail = it.thumbnail,
                    plays = it.plays
                )
            }
            .sortedWith(compareByDescending<AnalyticsAlbumStat> { it.plays }.thenBy { it.name })
    }

    private fun aggregateTracks(events: List<ListeningEvent>): List<AnalyticsTrackStat> {
        val grouped = events.groupBy { it.videoId }
        return grouped.values.map { list ->
            val latest = list.maxBy { it.timestampMs }
            AnalyticsTrackStat(
                track = latest.toQueueTrack(),
                plays = list.size,
                listenedMs = list.sumOf(::effectiveListenedMs)
            )
        }.sortedWith(
            compareByDescending<AnalyticsTrackStat> { it.plays }
                .thenByDescending { it.listenedMs }
        )
    }

    private data class CalendarResult(
        val days: List<AnalyticsCalendarDay>,
        val monthHeaders: List<Pair<Int, String>>,
        val totalPlays: Int,
        val activeDays: Int
    )

    private fun buildCalendar(
        events: List<ListeningEvent>,
        today: LocalDate,
        zoneId: ZoneId
    ): CalendarResult {
        val dayCounts = HashMap<LocalDate, Int>()
        for (ev in events) {
            val d = Instant.ofEpochMilli(ev.timestampMs).atZone(zoneId).toLocalDate()
            dayCounts[d] = (dayCounts[d] ?: 0) + 1
        }
        val mondayOfCurrentWeek = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val firstDay = mondayOfCurrentWeek.minusWeeks((CALENDAR_WEEKS - 1).toLong())

        val totalSlots = CALENDAR_WEEKS * 7
        val rawDays = (0 until totalSlots).map { offset ->
            val date = firstDay.plusDays(offset.toLong())
            date to (dayCounts[date] ?: 0)
        }
        val maxPlays = rawDays.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1

        val monthHeaders = ArrayList<Pair<Int, String>>()
        var lastMonth = -1
        val days = ArrayList<AnalyticsCalendarDay>(totalSlots)
        var totalPlays = 0
        var activeDays = 0

        for ((index, pair) in rawDays.withIndex()) {
            val (date, plays) = pair
            val weekIndex = index / 7
            val dow = index % 7
            if (dow == 0 && date.monthValue != lastMonth) {
                lastMonth = date.monthValue
                monthHeaders.add(weekIndex to date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH))
            }
            if (plays > 0) {
                totalPlays += plays
                activeDays++
            }
            val level = when {
                plays <= 0 -> 0
                plays >= maxPlays * 0.78f -> 4
                plays >= maxPlays * 0.48f -> 3
                plays >= maxPlays * 0.24f -> 2
                else -> 1
            }
            days.add(
                AnalyticsCalendarDay(
                    epochDay = date.toEpochDay(),
                    dateLabel = date.format(DAY_MONTH_YEAR_FMT),
                    monthLabel = date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                    dayOfWeek = dow,
                    weekIndex = weekIndex,
                    plays = plays,
                    intensityLevel = level
                )
            )
        }
        return CalendarResult(days, monthHeaders, totalPlays, activeDays)
    }

    private fun buildMilestones(yearEvents: List<ListeningEvent>, zoneId: ZoneId): List<AnalyticsMilestone> {
        val sortedAsc = yearEvents.sortedBy { it.timestampMs }
        var runningMs = 0L
        var runningSongs = 0L
        val seenArtists = HashSet<String>()

        val totalMinutes = sortedAsc.sumOf(::effectiveListenedMs) / 60_000L
        val totalSongs = sortedAsc.size.toLong()
        val totalArtists = aggregateArtists(sortedAsc).size.toLong()

        fun findMilestoneDate(target: Long, metric: (ListeningEvent) -> Long): String? {
            if (target <= 0L) return null
            runningMs = 0L
            runningSongs = 0L
            seenArtists.clear()
            for (ev in sortedAsc) {
                if (metric(ev) >= target) {
                    return Instant.ofEpochMilli(ev.timestampMs).atZone(zoneId).toLocalDate().format(DAY_MONTH_FMT)
                }
            }
            return null
        }

        val minutesTarget = nextMilestone(totalMinutes)
        val minutesAchieved = prevMilestone(totalMinutes)
        val minutesDate = findMilestoneDate(minutesAchieved) { ev ->
            runningMs += effectiveListenedMs(ev)
            runningMs / 60_000L
        }

        val songsTarget = nextMilestone(totalSongs)
        val songsAchieved = prevMilestone(totalSongs)
        val songsDate = findMilestoneDate(songsAchieved) {
            runningSongs++
            runningSongs
        }

        val artistsTarget = nextMilestone(totalArtists)
        val artistsAchieved = prevMilestone(totalArtists)
        val artistsDate = findMilestoneDate(artistsAchieved) { ev ->
            extractArtists(ev).forEach { seenArtists.add(it.first.lowercase(Locale.ROOT)) }
            seenArtists.size.toLong()
        }

        return listOf(
            AnalyticsMilestone(
                key = "minutes",
                currentValue = totalMinutes,
                displayedMilestone = if (minutesAchieved > 0L && totalMinutes < 1000L) totalMinutes else if (minutesAchieved > 0L) minutesAchieved else totalMinutes,
                unitLabel = "minutes\nlistened",
                achievedDateLabel = minutesDate,
                nextTarget = minutesTarget,
                progressFraction = (totalMinutes.toFloat() / minutesTarget.toFloat()).coerceIn(0f, 1f)
            ),
            AnalyticsMilestone(
                key = "songs",
                currentValue = totalSongs,
                displayedMilestone = if (songsAchieved > 0L) songsAchieved else totalSongs,
                unitLabel = "songs played",
                achievedDateLabel = songsDate,
                nextTarget = songsTarget,
                progressFraction = (totalSongs.toFloat() / songsTarget.toFloat()).coerceIn(0f, 1f)
            ),
            AnalyticsMilestone(
                key = "artists",
                currentValue = totalArtists,
                displayedMilestone = if (artistsAchieved > 0L) artistsAchieved else totalArtists,
                unitLabel = "artists played",
                achievedDateLabel = artistsDate,
                nextTarget = artistsTarget,
                progressFraction = (totalArtists.toFloat() / artistsTarget.toFloat()).coerceIn(0f, 1f)
            )
        )
    }

    private fun prevMilestone(value: Long): Long =
        MILESTONE_LADDER.lastOrNull { it <= value } ?: 0L

    private fun nextMilestone(value: Long): Long =
        MILESTONE_LADDER.firstOrNull { it > value } ?: ((value / 50_000L) + 1L) * 50_000L

    private fun buildDecades(events: List<ListeningEvent>): Pair<List<AnalyticsLabeledCount>, Int> {
        if (events.isEmpty()) return emptyList<AnalyticsLabeledCount>() to 0
        val counts = LinkedHashMap<String, Int>()
        var matched = 0
        for (ev in events) {
            val year = ev.releaseYear
                ?: ev.albumName?.let { YEAR_REGEX.find(it)?.value?.toIntOrNull() }
                ?: YEAR_REGEX.find(ev.title)?.value?.toIntOrNull()
            if (year != null && year in 1950..2030) {
                matched++
                val decade = "${(year / 10) * 10}s"
                counts[decade] = (counts[decade] ?: 0) + 1
            }
        }
        val maxCount = counts.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val list = counts.entries
            .sortedByDescending { it.key }
            .map { (decade, c) -> AnalyticsLabeledCount(decade, c, c.toFloat() / maxCount.toFloat()) }
        val pct = ((matched.toFloat() / events.size.toFloat()) * 100f).roundToInt()
        return list to pct
    }

    private fun buildGenres(events: List<ListeningEvent>): Pair<List<AnalyticsLabeledCount>, Int> {
        if (events.isEmpty()) return emptyList<AnalyticsLabeledCount>() to 0
        val counts = LinkedHashMap<String, Int>()
        var matchedEvents = 0
        for (ev in events) {
            val explicit = ev.genre?.trim().takeIf { !it.isNullOrBlank() }
            val tags = if (explicit != null) {
                listOf(explicit)
            } else {
                val haystack = "${ev.title} ${ev.artist} ${ev.albumName.orEmpty()}".lowercase(Locale.ROOT)
                GENRE_RULES.filter { (_, keywords) ->
                    keywords.any { kw -> haystack.contains(kw) }
                }.map { it.first }.take(2)
            }
            if (tags.isNotEmpty()) {
                matchedEvents++
                tags.forEach { g -> counts[g] = (counts[g] ?: 0) + 1 }
            }
        }
        val maxCount = counts.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val list = counts.entries
            .sortedByDescending { it.value }
            .take(6)
            .map { (g, c) -> AnalyticsLabeledCount(g, c, c.toFloat() / maxCount.toFloat()) }
        val pct = ((matchedEvents.toFloat() / events.size.toFloat()) * 100f).roundToInt()
        return list to pct
    }

    private fun buildDailyBars(
        playsByDay: Map<LocalDate, List<ListeningEvent>>,
        startDate: LocalDate,
        endDate: LocalDate,
        range: AnalyticsTimeRange
    ): List<AnalyticsDailyBar> {
        return when (range) {
            AnalyticsTimeRange.LAST_7_DAYS -> {
                val days = (0L..6L).map { endDate.minusDays(it) }
                val maxPlays = days.maxOfOrNull { playsByDay[it]?.size ?: 0 }?.coerceAtLeast(1) ?: 1
                days.map { d ->
                    val c = playsByDay[d]?.size ?: 0
                    AnalyticsDailyBar(
                        label = d.format(DAY_MONTH_YEAR_FMT),
                        plays = c,
                        fraction = c.toFloat() / maxPlays.toFloat()
                    )
                }
            }
            AnalyticsTimeRange.LAST_30_DAYS, AnalyticsTimeRange.LAST_90_DAYS -> {
                val days = generateSequence(endDate) { it.minusDays(1) }
                    .takeWhile { !it.isBefore(startDate) }
                    .filter { (playsByDay[it]?.size ?: 0) > 0 }
                    .take(14)
                    .toList()
                val maxPlays = days.maxOfOrNull { playsByDay[it]?.size ?: 0 }?.coerceAtLeast(1) ?: 1
                days.map { d ->
                    val c = playsByDay[d]?.size ?: 0
                    AnalyticsDailyBar(
                        label = d.format(DAY_MONTH_YEAR_FMT),
                        plays = c,
                        fraction = c.toFloat() / maxPlays.toFloat()
                    )
                }
            }
            AnalyticsTimeRange.THIS_YEAR, AnalyticsTimeRange.ALL_TIME -> {
                val byMonth = playsByDay.entries
                    .groupBy { YearMonth.from(it.key) }
                    .mapValues { (_, entries) -> entries.sumOf { it.value.size } }
                val sortedMonths = byMonth.keys.sortedDescending().take(12)
                val maxPlays = sortedMonths.maxOfOrNull { byMonth[it] ?: 0 }?.coerceAtLeast(1) ?: 1
                sortedMonths.map { ym ->
                    val c = byMonth[ym] ?: 0
                    AnalyticsDailyBar(
                        label = ym.format(MONTH_YEAR_FMT),
                        plays = c,
                        fraction = c.toFloat() / maxPlays.toFloat()
                    )
                }
            }
        }
    }
}
