package com.kshitijai.echoflow.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingCaptureDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingCaptureEntity)

    @Query("SELECT * FROM pending_captures WHERE status IN ('PENDING', 'FAILED') ORDER BY created_at_millis ASC")
    suspend fun getRetryableCaptures(): List<PendingCaptureEntity>

    @Query("SELECT * FROM pending_captures ORDER BY created_at_millis DESC LIMIT :limit")
    fun observeRecentCaptures(limit: Int = 30): Flow<List<PendingCaptureEntity>>

    @Query("SELECT COUNT(*) FROM pending_captures WHERE status IN ('PENDING', 'UPLOADING', 'FAILED', 'AUTH_ERROR')")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM pending_captures WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PendingCaptureEntity?

    @Query(
        """
        UPDATE pending_captures
        SET status = :status,
            attempt_count = :attemptCount,
            error_message = :errorMessage,
            updated_at_millis = :updatedAtMillis
        WHERE id = :id
        """
    )
    suspend fun updateStatus(
        id: String,
        status: String,
        attemptCount: Int,
        errorMessage: String?,
        updatedAtMillis: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE pending_captures
        SET status = 'SYNCED',
            remote_capture_id = :remoteCaptureId,
            remote_title = :remoteTitle,
            remote_summary = :remoteSummary,
            local_file_path = NULL,
            thumbnail_file_path = NULL,
            error_message = NULL,
            updated_at_millis = :updatedAtMillis
        WHERE id = :id
        """
    )
    suspend fun markSynced(
        id: String,
        remoteCaptureId: String?,
        remoteTitle: String?,
        remoteSummary: String?,
        updatedAtMillis: Long = System.currentTimeMillis()
    )

    @Query("UPDATE pending_captures SET status = 'PENDING', error_message = NULL WHERE status IN ('FAILED', 'AUTH_ERROR')")
    suspend fun resetFailedToPending()

    @Query("SELECT * FROM pending_captures")
    suspend fun getAllCaptures(): List<PendingCaptureEntity>

    @Query("DELETE FROM pending_captures WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM pending_captures")
    suspend fun deleteAll()
}

@Dao
interface LocalMediaMapDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LocalMediaMapEntity)

    @Query("SELECT * FROM local_media_map WHERE local_capture_uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): LocalMediaMapEntity?

    @Query("DELETE FROM local_media_map WHERE local_capture_uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)

    @Query("DELETE FROM local_media_map")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM local_media_map")
    fun observeCount(): Flow<Int>
}
