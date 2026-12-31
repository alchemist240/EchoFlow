package com.kshitijai.echoflow.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

object CaptureType {
    const val AUDIO = "AUDIO"
    const val SCREEN = "SCREEN"
}

object CaptureStatus {
    const val PENDING = "PENDING"
    const val UPLOADING = "UPLOADING"
    const val SYNCED = "SYNCED"
    const val AUTH_ERROR = "AUTH_ERROR"
    const val FAILED = "FAILED"
}

@Entity(tableName = "pending_captures")
data class PendingCaptureEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "capture_type")
    val captureType: String,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "entry_date")
    val entryDate: String,
    @ColumnInfo(name = "captured_at_iso")
    val capturedAtIso: String,
    @ColumnInfo(name = "local_file_path")
    val localFilePath: String?,
    @ColumnInfo(name = "thumbnail_file_path")
    val thumbnailFilePath: String?,
    @ColumnInfo(name = "local_capture_uuid")
    val localCaptureUuid: String?,
    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Int,
    @ColumnInfo(name = "source_app_label")
    val sourceAppLabel: String,
    @ColumnInfo(name = "source_url")
    val sourceUrl: String?,
    @ColumnInfo(name = "extracted_text_hint")
    val extractedTextHint: String?,
    @ColumnInfo(name = "delete_audio_immediately")
    val deleteAudioImmediately: Boolean,
    @ColumnInfo(name = "remote_capture_id")
    val remoteCaptureId: String? = null,
    @ColumnInfo(name = "remote_title")
    val remoteTitle: String? = null,
    @ColumnInfo(name = "remote_summary")
    val remoteSummary: String? = null,
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,
    @ColumnInfo(name = "attempt_count")
    val attemptCount: Int = 0,
    @ColumnInfo(name = "created_at_millis")
    val createdAtMillis: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at_millis")
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "local_media_map")
data class LocalMediaMapEntity(
    @PrimaryKey
    @ColumnInfo(name = "local_capture_uuid")
    val localCaptureUuid: String,
    @ColumnInfo(name = "media_store_id")
    val mediaStoreId: Long,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "created_at_millis")
    val createdAtMillis: Long = System.currentTimeMillis()
)
