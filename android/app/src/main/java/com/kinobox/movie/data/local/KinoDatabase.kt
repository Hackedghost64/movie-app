package com.kinobox.movie.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WatchProgressEntity::class,
        DownloadEntity::class,
        CachedFeedEntity::class,
        CachedSubjectEntity::class,
        WatchlistEntity::class,
        FeedbackEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class KinoDatabase : RoomDatabase() {
    abstract fun watchProgressDao(): WatchProgressDao
    abstract fun downloadDao(): DownloadDao
    abstract fun cacheDao(): CacheDao
    abstract fun watchlistDao(): WatchlistDao
    abstract fun feedbackDao(): FeedbackDao

    companion object {
        @Volatile
        private var instance: KinoDatabase? = null

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_feedback` (
                        `subjectId` TEXT NOT NULL,
                        `sentiment` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`subjectId`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): KinoDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    KinoDatabase::class.java,
                    "kinobox.db"
                ).addMigrations(MIGRATION_3_4).build().also { instance = it }
            }
        }
    }
}
