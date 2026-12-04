package com.kinobox.movie.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "watch_progress")
data class WatchProgressEntity(
    @PrimaryKey val key: String,
    val subjectId: String,
    val title: String,
    val coverUrl: String,
    val subjectType: Int,
    val season: Int,
    val episode: Int,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        fun makeKey(subjectId: String, season: Int, episode: Int): String =
            if (season == 0 && episode == 0) "${subjectId}_movie"
            else "${subjectId}_S${season}E${episode}"
    }
}
