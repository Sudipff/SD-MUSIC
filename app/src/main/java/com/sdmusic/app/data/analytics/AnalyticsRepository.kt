package com.sdmusic.app.data.analytics

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.sdmusic.app.data.analytics.local.AnalyticsDao
import com.sdmusic.app.data.analytics.local.ListeningEventEntity
import com.sdmusic.app.data.library.UserLibraryRepository
import com.sdmusic.app.data.model.AnalyticsTimeRange
import com.sdmusic.app.data.model.HistoryEntry
import com.sdmusic.app.data.model.ListeningAnalyticsSnapshot
import com.sdmusic.app.data.model.ListeningEvent
import com.sdmusic.app.data.model.QueueTrack
import com.sdmusic.app.player.MusicPlayerController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Durable SQLite-backed repository for SD MUSIC Listening Analytics.
 *
 * Responsibilities:
 * 1. Saves every playback event immediately to Room SQLite (`sd_music_analytics.db`) as soon as
 *    playback starts, and continuously flushes played duration at the Application lifecycle level
 *    so background playback and abrupt closures never drop stats.
 * 2. Provides SQL time-range query logic for 7 days, 30 days, 90 days, This Year, and All Time
 *    (both reactive [Flow] streams and direct `suspend` queries).
 * 3. Preserves persisted data across app updates, closures, backgrounding, sign-out, and
 *    history clearing, and performs a one-time idempotent migration from legacy JSON storage.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsRepository(
    appContext: Context,
    private val dao: AnalyticsDao,
    writeDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val context = appContext.applicationContext
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.w(TAG, "Analytics persistence error", throwable)
    }
    private val ioWriteDispatcher: CoroutineDispatcher = writeDispatcher
    private val ioScope = CoroutineScope(SupervisorJob() + ioWriteDispatcher + exceptionHandler)
    private val processStartMs = System.currentTimeMillis()

    private val durationLock = Any()
    private var activeEventId: String? = null
    private var activeVideoId: String? = null
    private var lastPositionMs: Long = 0L
    private var pendingDurationMs: Long = 0L

    private val playerAttached = AtomicBoolean(false)
    private val legacyMigrationAttempted = AtomicBoolean(false)
    private var durationTrackerJob: Job? = null

    private val _selectedTimeRange = MutableStateFlow(loadPersistedTimeRange())
    val selectedTimeRange: StateFlow<AnalyticsTimeRange> = _selectedTimeRange.asStateFlow()

    fun setSelectedTimeRange(range: AnalyticsTimeRange) {
        if (_selectedTimeRange.value != range) {
            _selectedTimeRange.value = range
        }
        runCatching {
            prefs.edit().putString(KEY_TIME_RANGE, range.name).apply()
        }
    }

    private fun loadPersistedTimeRange(): AnalyticsTimeRange {
        val raw = runCatching { prefs.getString(KEY_TIME_RANGE, null) }.getOrNull()
        return AnalyticsTimeRange.entries.firstOrNull { it.name == raw }
            ?: AnalyticsTimeRange.LAST_7_DAYS
    }

    /**
     * Immediately persists a newly started track play event to SQLite.
     * Safe to invoke from any lifecycle state (foreground, background service, or during shutdown).
     */
    suspend fun recordPlaybackEvent(
        track: QueueTrack,
        timestampMs: Long = System.currentTimeMillis(),
        listenedMs: Long = 0L,
        eventId: String = UUID.randomUUID().toString()
    ): String {
        if (track.videoId.isBlank()) return eventId
        val entity = ListeningEventEntity.fromQueueTrack(
            track = track,
            id = eventId,
            timestampMs = timestampMs,
            listenedMs = listenedMs
        )
        withContext(ioWriteDispatcher + NonCancellable) {
            dao.insertEvent(entity)
        }
        return eventId
    }

    /**
     * Queues immediate SQLite insertion on the sequential single-writer IO scope so playback
     * events are saved to disk right when playback begins without blocking the caller thread.
     */
    fun recordPlaybackEventImmediately(
        track: QueueTrack,
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val eventId = UUID.randomUUID().toString()
        if (track.videoId.isBlank()) return eventId

        var flushPrevEventId: String? = null
        var flushPrevVideoId: String? = null
        var flushPrevMs = 0L

        synchronized(durationLock) {
            if (!activeVideoId.isNullOrBlank() && pendingDurationMs >= MIN_FLUSH_THRESHOLD_MS) {
                flushPrevEventId = activeEventId
                flushPrevVideoId = activeVideoId
                flushPrevMs = pendingDurationMs
            }
            activeEventId = eventId
            activeVideoId = track.videoId
            lastPositionMs = 0L
            pendingDurationMs = 0L
        }

        val entity = ListeningEventEntity.fromQueueTrack(
            track = track,
            id = eventId,
            timestampMs = timestampMs,
            listenedMs = 0L
        )
        ioScope.launch(NonCancellable) {
            val prevVideo = flushPrevVideoId
            if (!prevVideo.isNullOrBlank() && flushPrevMs > 0L) {
                persistListenedDurationInternal(flushPrevEventId, prevVideo, flushPrevMs)
            }
            dao.insertEvent(entity)
        }
        return eventId
    }

    suspend fun recordListenedDuration(
        eventId: String?,
        videoId: String,
        deltaMs: Long
    ) {
        if (videoId.isBlank() || deltaMs <= 0L) return
        withContext(ioWriteDispatcher + NonCancellable) {
            persistListenedDurationInternal(eventId, videoId, deltaMs)
        }
    }

    private suspend fun persistListenedDurationInternal(
        eventId: String?,
        videoId: String,
        deltaMs: Long
    ) {
        val clamped = deltaMs.coerceIn(1L, MAX_EVENT_DURATION_MS)
        if (!eventId.isNullOrBlank()) {
            val updatedRows = dao.addListenedDurationById(
                eventId = eventId,
                deltaMs = clamped,
                maxDurationMs = MAX_EVENT_DURATION_MS
            )
            if (updatedRows > 0) return
        }
        dao.addListenedDurationForLatestVideo(
            videoId = videoId,
            deltaMs = clamped,
            maxDurationMs = MAX_EVENT_DURATION_MS
        )
    }

    fun flushPendingPlaybackDuration(minThresholdMs: Long = MIN_IMMEDIATE_FLUSH_MS) {
        var flushEventId: String? = null
        var flushVideoId: String? = null
        var flushMs = 0L
        synchronized(durationLock) {
            if (!activeVideoId.isNullOrBlank() && pendingDurationMs >= minThresholdMs) {
                flushEventId = activeEventId
                flushVideoId = activeVideoId
                flushMs = pendingDurationMs
                pendingDurationMs = 0L
            }
        }
        val videoId = flushVideoId ?: return
        if (flushMs <= 0L) return
        ioScope.launch(NonCancellable) {
            persistListenedDurationInternal(flushEventId, videoId, flushMs)
        }
    }

    /**
     * Attaches to [MusicPlayerController] using Application-level hooks so background playback
     * continues saving new tracks and listening durations even after UI destruction.
     */
    fun attachPlayerController(playerController: MusicPlayerController) {
        if (!playerAttached.compareAndSet(false, true)) return

        playerController.onAnalyticsTrackStarted = { startedTrack ->
            recordPlaybackEventImmediately(startedTrack)
        }
        playerController.onAnalyticsTaskRemoved = {
            flushPendingPlaybackDuration(minThresholdMs = MIN_IMMEDIATE_FLUSH_MS)
        }

        durationTrackerJob?.cancel()
        durationTrackerJob = ioScope.launch {
            combine(
                playerController.state.map { it.activeTrack?.videoId to it.isPlaying }.distinctUntilChanged(),
                playerController.progressState.map { (it.currentTimeSec * 1000.0).toLong().coerceAtLeast(0L) }
                    .distinctUntilChanged()
            ) { (videoId, isPlaying), posMs ->
                Triple(videoId, isPlaying, posMs)
            }.collect { (videoId, isPlaying, posMs) ->
                var toFlushEventId: String? = null
                var toFlushVideoId: String? = null
                var toFlushMs = 0L

                synchronized(durationLock) {
                    val prevId = activeVideoId
                    if (videoId != prevId) {
                        val currentActiveId = playerController.state.value.activeTrack?.videoId
                        if (videoId != currentActiveId) {
                            return@collect
                        }
                        if (!prevId.isNullOrBlank() && pendingDurationMs >= MIN_FLUSH_THRESHOLD_MS) {
                            toFlushEventId = activeEventId
                            toFlushVideoId = prevId
                            toFlushMs = pendingDurationMs
                        }
                        if (prevId != videoId) {
                            // Clear stale event id if playback stopped without onAnalyticsTrackStarted
                            if (videoId.isNullOrBlank()) {
                                activeEventId = null
                            }
                            activeVideoId = videoId
                            pendingDurationMs = 0L
                            lastPositionMs = posMs
                        }
                    } else if (!videoId.isNullOrBlank()) {
                        val delta = posMs - lastPositionMs
                        lastPositionMs = posMs
                        if (isPlaying && delta in 1L..6_000L) {
                            pendingDurationMs += delta
                            if (pendingDurationMs >= PERIODIC_FLUSH_THRESHOLD_MS) {
                                toFlushEventId = activeEventId
                                toFlushVideoId = videoId
                                toFlushMs = pendingDurationMs
                                pendingDurationMs = 0L
                            }
                        } else if (!isPlaying && pendingDurationMs >= MIN_FLUSH_THRESHOLD_MS) {
                            toFlushEventId = activeEventId
                            toFlushVideoId = videoId
                            toFlushMs = pendingDurationMs
                            pendingDurationMs = 0L
                        }
                    }
                }

                val flushVideo = toFlushVideoId
                if (!flushVideo.isNullOrBlank() && toFlushMs > 0L) {
                    withContext(NonCancellable) {
                        persistListenedDurationInternal(toFlushEventId, flushVideo, toFlushMs)
                    }
                }
            }
        }
    }

    /**
     * Reactive SQL query stream retrieving events strictly for the requested [range] and [periodOffset]:
     * - [AnalyticsTimeRange.LAST_7_DAYS]: last 7 days (or offset 7-day window)
     * - [AnalyticsTimeRange.LAST_30_DAYS]: last 30 days
     * - [AnalyticsTimeRange.LAST_90_DAYS]: last 90 days
     * - [AnalyticsTimeRange.THIS_YEAR]: Jan 1 .. Dec 31 of target year
     * - [AnalyticsTimeRange.ALL_TIME]: entire SQLite table
     */
    fun observeEventsForTimeRange(
        range: AnalyticsTimeRange,
        periodOffset: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Flow<List<ListeningEvent>> {
        if (range == AnalyticsTimeRange.ALL_TIME) {
            return dao.observeAllEvents().map { rows -> rows.map { it.toDomain() } }
        }
        val bounds = ListeningAnalyticsEngine.resolveTimeRangeBounds(
            range = range,
            periodOffset = periodOffset,
            nowMs = nowMs,
            zoneId = zoneId
        )
        return dao.observeEventsInRange(bounds.currentStartMs, bounds.currentEndMs)
            .map { rows -> rows.map { it.toDomain() } }
    }

    /**
     * Direct `suspend` SQL query retrieving events for any supported time range
     * (`LAST_7_DAYS`, `LAST_30_DAYS`, `LAST_90_DAYS`, `THIS_YEAR`, `ALL_TIME`).
     */
    suspend fun queryEventsForTimeRange(
        range: AnalyticsTimeRange,
        periodOffset: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<ListeningEvent> = withContext(Dispatchers.IO) {
        if (range == AnalyticsTimeRange.ALL_TIME) {
            return@withContext dao.getAllEvents().map { it.toDomain() }
        }
        val bounds = ListeningAnalyticsEngine.resolveTimeRangeBounds(
            range = range,
            periodOffset = periodOffset,
            nowMs = nowMs,
            zoneId = zoneId
        )
        dao.getEventsInRange(bounds.currentStartMs, bounds.currentEndMs).map { it.toDomain() }
    }

    /**
     * Reactive [ListeningAnalyticsSnapshot] stream powered by Room SQL queries for the selected
     * time range, period offset, comparison window, calendar heatmap, and yearly milestones.
     */
    fun observeAnalyticsSnapshot(
        range: AnalyticsTimeRange,
        periodOffset: Int = 0,
        nowMsProvider: () -> Long = { System.currentTimeMillis() },
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Flow<ListeningAnalyticsSnapshot> {
        val anchorNowMs = nowMsProvider()
        if (range == AnalyticsTimeRange.ALL_TIME) {
            return dao.observeAllEvents().map { entities ->
                withContext(computeDispatcher) {
                    ListeningAnalyticsEngine.compute(
                        events = entities.map { it.toDomain() },
                        historyFallback = emptyList(),
                        range = AnalyticsTimeRange.ALL_TIME,
                        periodOffset = 0,
                        nowMs = nowMsProvider(),
                        zoneId = zoneId
                    )
                }
            }
        }

        val bounds = ListeningAnalyticsEngine.resolveTimeRangeBounds(
            range = range,
            periodOffset = periodOffset,
            nowMs = anchorNowMs,
            zoneId = zoneId
        )
        return combine(
            dao.observeEventsForWindows(
                windowStartMs = bounds.queryStartMs,
                windowEndMs = bounds.queryEndMs,
                supportStartMs = bounds.supportStartMs,
                supportEndMs = bounds.supportEndMs
            ),
            dao.observeEarliestTimestampMs()
        ) { entities, earliestTs ->
            withContext(computeDispatcher) {
                ListeningAnalyticsEngine.compute(
                    events = entities.map { it.toDomain() },
                    historyFallback = emptyList(),
                    range = range,
                    periodOffset = periodOffset,
                    nowMs = nowMsProvider(),
                    zoneId = zoneId,
                    earliestTimestampMsOverride = earliestTs
                )
            }
        }
    }

    /**
     * Direct `suspend` SQL query returning the complete [ListeningAnalyticsSnapshot] for a range.
     */
    suspend fun querySnapshotForTimeRange(
        range: AnalyticsTimeRange,
        periodOffset: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningAnalyticsSnapshot = withContext(Dispatchers.IO) {
        if (range == AnalyticsTimeRange.ALL_TIME) {
            val allEvents = dao.getAllEvents().map { it.toDomain() }
            return@withContext withContext(computeDispatcher) {
                ListeningAnalyticsEngine.compute(
                    events = allEvents,
                    historyFallback = emptyList(),
                    range = AnalyticsTimeRange.ALL_TIME,
                    periodOffset = 0,
                    nowMs = nowMs,
                    zoneId = zoneId
                )
            }
        }
        val earliestTs = dao.getEarliestTimestampMs()
        val bounds = ListeningAnalyticsEngine.resolveTimeRangeBounds(
            range = range,
            periodOffset = periodOffset,
            nowMs = nowMs,
            zoneId = zoneId,
            earliestTimestampMs = earliestTs
        )
        val rows = dao.getEventsForWindows(
            windowStartMs = bounds.queryStartMs,
            windowEndMs = bounds.queryEndMs,
            supportStartMs = bounds.supportStartMs,
            supportEndMs = bounds.supportEndMs
        ).map { it.toDomain() }
        withContext(computeDispatcher) {
            ListeningAnalyticsEngine.compute(
                events = rows,
                historyFallback = emptyList(),
                range = range,
                periodOffset = periodOffset,
                nowMs = nowMs,
                zoneId = zoneId,
                earliestTimestampMsOverride = earliestTs
            )
        }
    }

    /**
     * One-time idempotent migration from legacy encrypted JSON (`analytics_events_v1.json` /
     * `library_v1.json` history) into Room SQLite so upgrading the app never loses existing stats.
     */
    suspend fun migrateLegacyLibraryDataIfNeeded(
        userLibraryRepository: UserLibraryRepository
    ) {
        if (!legacyMigrationAttempted.compareAndSet(false, true)) return
        if (prefs.getBoolean(KEY_LEGACY_MIGRATED_V1, false)) return

        withContext(ioWriteDispatcher + NonCancellable) {
            userLibraryRepository.loadFromDisk()
            val libState = userLibraryRepository.state.value
            val legacyEvents = libState.listeningEvents
                .filter { it.timestampMs in 1L until processStartMs }
            val entitiesToInsert = if (legacyEvents.isNotEmpty()) {
                legacyEvents.map { ListeningEventEntity.fromDomain(it) }
            } else {
                synthesizeEntitiesFromHistory(
                    libState.history.filter { it.playedAtMs in 1L until processStartMs }
                )
            }

            if (entitiesToInsert.isNotEmpty()) {
                dao.insertEvents(entitiesToInsert)
            }
            prefs.edit().putBoolean(KEY_LEGACY_MIGRATED_V1, true).apply()
        }
    }

    /**
     * Imports legacy events/history explicitly (useful for tests or manual recovery).
     */
    suspend fun importEvents(events: List<ListeningEvent>) {
        if (events.isEmpty()) return
        val entities = events.filter { it.videoId.isNotBlank() }.map { ListeningEventEntity.fromDomain(it) }
        if (entities.isEmpty()) return
        withContext(ioWriteDispatcher + NonCancellable) {
            dao.insertEvents(entities)
        }
    }

    private fun synthesizeEntitiesFromHistory(history: List<HistoryEntry>): List<ListeningEventEntity> {
        if (history.isEmpty()) return emptyList()
        val out = ArrayList<ListeningEventEntity>(history.size)
        for (h in history) {
            val count = h.playCount.coerceIn(1, 25)
            val perPlayMs = if (h.totalPlayedMs > 0L) (h.totalPlayedMs / count) else 0L
            for (i in 0 until count) {
                val ts = (h.playedAtMs - (i * 6L * 60_000L)).coerceAtLeast(1_000L)
                out.add(
                    ListeningEventEntity.fromQueueTrack(
                        track = h.track,
                        id = "legacy_${h.track.videoId}_$i",
                        timestampMs = ts,
                        listenedMs = perPlayMs
                    )
                )
            }
        }
        return out
    }

    companion object {
        private const val TAG = "SdAnalyticsRepo"
        private const val PREFS_NAME = "sd_music_analytics_prefs"
        private const val KEY_TIME_RANGE = "analytics_time_range"
        private const val KEY_LEGACY_MIGRATED_V1 = "analytics_legacy_migrated_v1"
        private const val MIN_FLUSH_THRESHOLD_MS = 1L
        private const val MIN_IMMEDIATE_FLUSH_MS = 1L
        private const val PERIODIC_FLUSH_THRESHOLD_MS = 1_000L
        private const val MAX_EVENT_DURATION_MS = 30L * 60L * 1000L
    }
}
