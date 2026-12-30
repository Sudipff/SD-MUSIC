package com.sdmusic.app.data.analytics.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Persistent SQLite database backing SD MUSIC Listening Analytics.
 * Stored inside internal `databases/` storage and never configured with destructive fallback
 * so user listening history stays intact across APK updates, closures, and backgrounding.
 */
@Database(
    entities = [ListeningEventEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AnalyticsDatabase : RoomDatabase() {

    abstract fun analyticsDao(): AnalyticsDao

    companion object {
        const val DATABASE_NAME = "sd_music_analytics.db"

        @Volatile
        private var instance: AnalyticsDatabase? = null

        fun getInstance(context: Context): AnalyticsDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext).also { instance = it }
            }
        }

        private fun buildDatabase(appContext: Context): AnalyticsDatabase {
            return Room.databaseBuilder(
                appContext,
                AnalyticsDatabase::class.java,
                DATABASE_NAME
            )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
        }
    }
}
