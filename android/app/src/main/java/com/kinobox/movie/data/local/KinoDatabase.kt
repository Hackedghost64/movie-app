package com.kinobox.movie.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [WatchProgressEntity::class, DownloadEntity::class],
    version = 2,
    exportSchema = false
)
abstract class KinoDatabase : RoomDatabase() {
    abstract fun watchProgressDao(): WatchProgressDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        @Volatile
        private var instance: KinoDatabase? = null

        fun getInstance(context: Context): KinoDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    KinoDatabase::class.java,
                    "kinobox.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
        }
    }
}
