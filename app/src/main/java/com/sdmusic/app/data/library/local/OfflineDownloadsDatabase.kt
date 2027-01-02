package com.sdmusic.app.data.library.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Persistent SQLite database indexing offline tracks stored inside app-private `filesDir`.
 * Kept strictly in internal `databases/` storage with no destructive migration fallback so
 * Speed Boost / cleaner apps clearing `cacheDir` can never remove downloaded track records.
 */
@Database(
    entities = [OfflineTrackEntity::class],
    version = 1,
    exportSchema = false
)
abstract class OfflineDownloadsDatabase : RoomDatabase() {

    abstract fun offlineTrackDao(): OfflineTrackDao

    companion object {
        const val DATABASE_NAME = "sd_music_offline_downloads.db"

        @Volatile
        private var instance: OfflineDownloadsDatabase? = null

        fun getInstance(context: Context): OfflineDownloadsDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext).also { instance = it }
            }
        }

        private fun buildDatabase(appContext: Context): OfflineDownloadsDatabase {
            return Room.databaseBuilder(
                appContext,
                OfflineDownloadsDatabase::class.java,
                DATABASE_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
        }
    }
}
