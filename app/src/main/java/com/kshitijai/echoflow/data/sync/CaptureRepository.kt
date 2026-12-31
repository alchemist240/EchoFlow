package com.kshitijai.echoflow.data.sync

import android.content.Context
import com.kshitijai.echoflow.data.api.CaptureValidators
import com.kshitijai.echoflow.data.api.LocalDateProvider
import com.kshitijai.echoflow.data.db.CaptureStatus
import com.kshitijai.echoflow.data.db.CaptureType
import com.kshitijai.echoflow.data.db.EchoFlowDatabase
import com.kshitijai.echoflow.data.db.LocalMediaMapEntity
import com.kshitijai.echoflow.data.db.PendingCaptureEntity
import com.kshitijai.echoflow.security.VaultRepository
import kotlinx.coroutines.flow.Flow
import java.io.File

class CaptureRepository(
    private val context: Context,
    private val database: EchoFlowDatabase,
    private val vaultRepository: VaultRepository,
    private val localDateProvider: LocalDateProvider = LocalDateProvider()
) {
    private val captureDao = database.pendingCaptureDao()
    private val mediaMapDao = database.localMediaMapDao()

    fun observeRecentCaptures(limit: Int = 30): Flow<List<PendingCaptureEntity>> =
        captureDao.observeRecentCaptures(limit)

    fun observePendingCount(): Flow<Int> = captureDao.observePendingCount()

    suspend fun enqueueAudioCapture(
        audioFile: File,
        durationSeconds: Int,
        sourceAppLabel: String = "EchoFlow"
    ): String {
        val vault = vaultRepository.getSnapshot()
        val id = CaptureValidators.generateLocalCaptureUuid()
        val entity = PendingCaptureEntity(
            id = id,
            captureType = CaptureType.AUDIO,
            status = CaptureStatus.PENDING,
            entryDate = localDateProvider.todayLocalDate(),
            capturedAtIso = localDateProvider.nowLocalIsoTimestamp(),
            localFilePath = audioFile.absolutePath,
            thumbnailFilePath = null,
            localCaptureUuid = null,
            durationSeconds = durationSeconds.coerceAtLeast(1),
            sourceAppLabel = sourceAppLabel,
            sourceUrl = null,
            extractedTextHint = null,
            deleteAudioImmediately = vault.deleteAudioImmediately
        )
        captureDao.upsert(entity)
        SyncCapturesWorker.enqueue(context)
        return id
    }

    suspend fun enqueueScreenCapture(
        localCaptureUuid: String,
        mediaStoreId: Long,
        displayName: String,
        resizedWebpFile: File,
        thumbnailWebpFile: File,
        sourceAppLabel: String,
        sourceUrl: String?,
        extractedTextHint: String?
    ): String {
        mediaMapDao.insert(
            LocalMediaMapEntity(
                localCaptureUuid = localCaptureUuid,
                mediaStoreId = mediaStoreId,
                displayName = displayName
            )
        )
        val entity = PendingCaptureEntity(
            id = localCaptureUuid,
            captureType = CaptureType.SCREEN,
            status = CaptureStatus.PENDING,
            entryDate = localDateProvider.todayLocalDate(),
            capturedAtIso = localDateProvider.nowLocalIsoTimestamp(),
            localFilePath = resizedWebpFile.absolutePath,
            thumbnailFilePath = thumbnailWebpFile.absolutePath,
            localCaptureUuid = localCaptureUuid,
            durationSeconds = 0,
            sourceAppLabel = sourceAppLabel.ifBlank { "Android" },
            sourceUrl = sourceUrl,
            extractedTextHint = CaptureValidators.sanitizeOcrHint(extractedTextHint),
            deleteAudioImmediately = false
        )
        captureDao.upsert(entity)
        SyncCapturesWorker.enqueue(context)
        return localCaptureUuid
    }

    suspend fun resolveLocalMediaId(cid: String?): Long? {
        if (!CaptureValidators.isValidLocalCaptureUuid(cid)) return null
        return mediaMapDao.findByUuid(cid!!)?.mediaStoreId
    }

    suspend fun retryFailedAndTriggerSync() {
        captureDao.resetFailedToPending()
        SyncCapturesWorker.enqueue(context)
    }

    fun triggerSyncNow() {
        SyncCapturesWorker.enqueue(context)
    }
}
