package com.sdmusic.app.data.library.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineTrackDao {

    @Query("SELECT * FROM offline_tracks ORDER BY downloaded_at_ms DESC")
    fun observeAll(): Flow<List<OfflineTrackEntity>>

    @Query("SELECT * FROM offline_tracks ORDER BY downloaded_at_ms DESC")
    suspend fun getAll(): List<OfflineTrackEntity>

    @Query("SELECT * FROM offline_tracks WHERE video_id = :videoId LIMIT 1")
    suspend fun getById(videoId: String): OfflineTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OfflineTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<OfflineTrackEntity>)

    @Query("DELETE FROM offline_tracks WHERE video_id = :videoId")
    suspend fun deleteById(videoId: String)
}
