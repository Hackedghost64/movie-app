package com.kinobox.movie.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val subjectId: String,
    val title: String,
    val coverUrl: String,
    val season: Int,
    val episode: Int,
    val resolution: String,
    val url: String,
    val cookie: String? = null,
    val status: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val partPath: String,
    val localPath: String,
    val speedBps: Long = 0L,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_QUEUED = "STATUS_QUEUED"
        const val STATUS_DOWNLOADING = "STATUS_DOWNLOADING"
        const val STATUS_PAUSED_NETWORK = "STATUS_PAUSED_NETWORK"
        const val STATUS_PAUSED_USER = "STATUS_PAUSED_USER"
        const val STATUS_COMPLETED = "STATUS_COMPLETED"
        const val STATUS_FAILED = "STATUS_FAILED"

        fun makeId(subjectId: String, season: Int, episode: Int): String =
            if (season == 0 && episode == 0) "${subjectId}_movie"
            else "${subjectId}_S${season}E${episode}"
    }
}
