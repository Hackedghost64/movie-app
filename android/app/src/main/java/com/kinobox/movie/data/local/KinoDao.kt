package com.kinobox.movie.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchProgressDao {
    @Query("SELECT * FROM watch_progress ORDER BY updatedAt DESC LIMIT 20")
    fun observeRecent(): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress WHERE `key` = :key LIMIT 1")
    suspend fun getByKey(key: String): WatchProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WatchProgressEntity)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = :status ORDER BY createdAt ASC")
    suspend fun getByStatus(status: String): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status = 'STATUS_QUEUED' ORDER BY createdAt ASC LIMIT 1")
    suspend fun getNextQueued(): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<DownloadEntity>)

    @Query(
        "UPDATE downloads SET status = :status, downloadedBytes = :downloadedBytes, " +
            "totalBytes = :totalBytes, speedBps = :speedBps, errorMessage = :errorMessage, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateState(
        id: String,
        status: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBps: Long,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET status = 'STATUS_QUEUED', updatedAt = :updatedAt WHERE status = 'STATUS_PAUSED_NETWORK'")
    suspend fun requeueNetworkPaused(updatedAt: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)
}
