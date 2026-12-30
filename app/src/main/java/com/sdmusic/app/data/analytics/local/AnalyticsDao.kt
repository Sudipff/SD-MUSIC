package com.sdmusic.app.data.analytics.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalyticsDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvent(event: ListeningEventEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvents(events: List<ListeningEventEntity>)

    @Query(
        """
        UPDATE listening_events
        SET listened_ms = CASE
            WHEN listened_ms + :deltaMs > :maxDurationMs THEN :maxDurationMs
            ELSE listened_ms + :deltaMs
        END
        WHERE id = :eventId
        """
    )
    suspend fun addListenedDurationById(
        eventId: String,
        deltaMs: Long,
        maxDurationMs: Long
    ): Int

    @Query(
        """
        UPDATE listening_events
        SET listened_ms = CASE
            WHEN listened_ms + :deltaMs > :maxDurationMs THEN :maxDurationMs
            ELSE listened_ms + :deltaMs
        END
        WHERE id = (
            SELECT id FROM listening_events
            WHERE video_id = :videoId
            ORDER BY timestamp_ms DESC
            LIMIT 1
        )
        """
    )
    suspend fun addListenedDurationForLatestVideo(
        videoId: String,
        deltaMs: Long,
        maxDurationMs: Long
    ): Int

    /**
     * Reactive SQL query retrieving all playback events inside an explicit [startMs]..[endMs] range
     * (used for 7 days, 30 days, 90 days, and This Year ranges).
     */
    @Query(
        """
        SELECT * FROM listening_events
        WHERE timestamp_ms >= :startMs AND timestamp_ms <= :endMs
        ORDER BY timestamp_ms DESC
        """
    )
    fun observeEventsInRange(startMs: Long, endMs: Long): Flow<List<ListeningEventEntity>>

    @Query(
        """
        SELECT * FROM listening_events
        WHERE timestamp_ms >= :startMs AND timestamp_ms <= :endMs
        ORDER BY timestamp_ms DESC
        """
    )
    suspend fun getEventsInRange(startMs: Long, endMs: Long): List<ListeningEventEntity>

    /**
     * Reactive SQL query retrieving events covering the active/comparison period
     * plus the calendar/year-milestone support window in a single atomic emission.
     */
    @Query(
        """
        SELECT * FROM listening_events
        WHERE (timestamp_ms >= :windowStartMs AND timestamp_ms <= :windowEndMs)
           OR (timestamp_ms >= :supportStartMs AND timestamp_ms <= :supportEndMs)
        ORDER BY timestamp_ms DESC
        """
    )
    fun observeEventsForWindows(
        windowStartMs: Long,
        windowEndMs: Long,
        supportStartMs: Long,
        supportEndMs: Long
    ): Flow<List<ListeningEventEntity>>

    @Query(
        """
        SELECT * FROM listening_events
        WHERE (timestamp_ms >= :windowStartMs AND timestamp_ms <= :windowEndMs)
           OR (timestamp_ms >= :supportStartMs AND timestamp_ms <= :supportEndMs)
        ORDER BY timestamp_ms DESC
        """
    )
    suspend fun getEventsForWindows(
        windowStartMs: Long,
        windowEndMs: Long,
        supportStartMs: Long,
        supportEndMs: Long
    ): List<ListeningEventEntity>

    /**
     * Reactive SQL query retrieving All Time listening history.
     */
    @Query(
        """
        SELECT * FROM listening_events
        ORDER BY timestamp_ms DESC
        """
    )
    fun observeAllEvents(): Flow<List<ListeningEventEntity>>

    @Query(
        """
        SELECT * FROM listening_events
        ORDER BY timestamp_ms DESC
        """
    )
    suspend fun getAllEvents(): List<ListeningEventEntity>

    @Query("SELECT MIN(timestamp_ms) FROM listening_events")
    fun observeEarliestTimestampMs(): Flow<Long?>

    @Query("SELECT MIN(timestamp_ms) FROM listening_events")
    suspend fun getEarliestTimestampMs(): Long?

    @Query("SELECT COUNT(*) FROM listening_events")
    fun observeTotalEventCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM listening_events")
    suspend fun getTotalEventCount(): Int

    @Query(
        """
        SELECT COUNT(*) FROM listening_events
        WHERE timestamp_ms >= :startMs AND timestamp_ms <= :endMs
        """
    )
    suspend fun getPlayCountInRange(startMs: Long, endMs: Long): Int

    @Query(
        """
        SELECT COALESCE(SUM(listened_ms), 0) FROM listening_events
        WHERE timestamp_ms >= :startMs AND timestamp_ms <= :endMs
        """
    )
    suspend fun getTotalListenedMsInRange(startMs: Long, endMs: Long): Long
}
