package com.offlineplayer.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(server: ServerEntity)

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_tasks ORDER BY createdAtEpochMs ASC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks")
    suspend fun getAll(): List<DownloadTaskEntity>

    @Query("UPDATE download_tasks SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("SELECT * FROM download_tasks WHERE status IN ('QUEUED', 'DOWNLOADING') ORDER BY createdAtEpochMs ASC")
    suspend fun getRunnable(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE mediaKey = :mediaKey AND status IN ('QUEUED', 'DOWNLOADING', 'PAUSED') LIMIT 1")
    suspend fun getActiveByMediaKey(mediaKey: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: DownloadTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tasks: List<DownloadTaskEntity>)

    @Query("UPDATE download_tasks SET status = :status, lastError = :error, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, error: String? = null, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE download_tasks SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun updateProgress(id: String, downloadedBytes: Long, totalBytes: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE download_tasks SET status = :status, retryCount = retryCount + 1, lastError = :error, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun recordFailure(id: String, status: String, error: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM download_tasks WHERE status = 'COMPLETED'")
    suspend fun deleteCompleted()
}

@Dao
interface SyncPolicyDao {
    @Query("SELECT * FROM sync_policy WHERE id = 1 LIMIT 1")
    fun observe(): Flow<SyncPolicyEntity?>

    @Query("SELECT * FROM sync_policy WHERE id = 1 LIMIT 1")
    suspend fun get(): SyncPolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(policy: SyncPolicyEntity)
}

@Dao
interface LocalMediaDao {
    @Query("SELECT * FROM local_media ORDER BY downloadedAtEpochMs DESC")
    fun observeAll(): Flow<List<LocalMediaEntity>>

    @Query("SELECT * FROM local_media ORDER BY downloadedAtEpochMs DESC")
    suspend fun getAll(): List<LocalMediaEntity>

    @Query("SELECT * FROM local_media WHERE mediaKey = :mediaKey LIMIT 1")
    suspend fun getByMediaKey(mediaKey: String): LocalMediaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocalMediaEntity)

    @Query("UPDATE local_media SET title = :title WHERE mediaKey = :mediaKey")
    suspend fun updateTitle(mediaKey: String, title: String)

    @Query("DELETE FROM local_media WHERE mediaKey = :mediaKey")
    suspend fun deleteByMediaKey(mediaKey: String)
}

@Dao
interface PlaybackDao {
    @Query("SELECT * FROM playback_progress")
    fun observeAll(): Flow<List<PlaybackProgressEntity>>

    @Query("SELECT * FROM playback_progress WHERE mediaKey = :mediaKey LIMIT 1")
    suspend fun getByMediaKey(mediaKey: String): PlaybackProgressEntity?

    @Query("SELECT * FROM playback_progress WHERE watched = 1")
    suspend fun getWatched(): List<PlaybackProgressEntity>

    @Query("SELECT * FROM playback_progress WHERE watched = 1 AND syncedToServer = 0")
    suspend fun getUnsyncedWatched(): List<PlaybackProgressEntity>

    @Query("UPDATE playback_progress SET syncedToServer = 1 WHERE mediaKey = :mediaKey")
    suspend fun markSyncedToServer(mediaKey: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: PlaybackProgressEntity)

    @Query("DELETE FROM playback_progress WHERE mediaKey = :mediaKey")
    suspend fun deleteByMediaKey(mediaKey: String)
}
