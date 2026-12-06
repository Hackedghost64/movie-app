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

    @Query("SELECT * FROM watch_progress WHERE subjectId = :subjectId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestForSubject(subjectId: String): WatchProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WatchProgressEntity)

    @Query("DELETE FROM watch_progress WHERE `key` = :key")
    suspend fun deleteByKey(key: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads")
    suspend fun getAll(): List<DownloadEntity>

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

    @Query(
        "UPDATE downloads SET downloadedBytes = :downloadedBytes, " +
            "totalBytes = :totalBytes, speedBps = :speedBps, updatedAt = :updatedAt " +
            "WHERE id = :id AND status = 'STATUS_DOWNLOADING'"
    )
    suspend fun updateProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBps: Long,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET status = 'STATUS_QUEUED', updatedAt = :updatedAt WHERE status = 'STATUS_DOWNLOADING'")
    suspend fun resetDownloadingToQueued(updatedAt: Long = System.currentTimeMillis()): Int

    @Query("UPDATE downloads SET status = 'STATUS_QUEUED', updatedAt = :updatedAt WHERE status = 'STATUS_PAUSED_NETWORK'")
    suspend fun requeueNetworkPaused(updatedAt: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_feeds WHERE cacheKey = :key LIMIT 1")
    suspend fun getFeed(key: String): CachedFeedEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFeed(entity: CachedFeedEntity)

    @Query("SELECT * FROM cached_subjects WHERE subjectId = :subjectId LIMIT 1")
    suspend fun getSubject(subjectId: String): CachedSubjectEntity?

    @Query("SELECT * FROM cached_subjects ORDER BY updatedAt DESC LIMIT 120")
    suspend fun getRecentSubjects(): List<CachedSubjectEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubject(entity: CachedSubjectEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubjects(entities: List<CachedSubjectEntity>)
}

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<WatchlistEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM watchlist WHERE subjectId = :subjectId)")
    fun observeExists(subjectId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(entity: WatchlistEntity)

    @Query("DELETE FROM watchlist WHERE subjectId = :subjectId")
    suspend fun remove(subjectId: String)
}

@Dao
interface FeedbackDao {
    @Query("SELECT * FROM user_feedback ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<FeedbackEntity>>

    @Query("SELECT sentiment FROM user_feedback WHERE subjectId = :subjectId LIMIT 1")
    fun observeSentiment(subjectId: String): Flow<Int?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FeedbackEntity)

    @Query("DELETE FROM user_feedback WHERE subjectId = :subjectId")
    suspend fun remove(subjectId: String)
}
