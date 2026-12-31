package com.kshitijai.echoflow.data.sync

import android.content.Context
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.kshitijai.echoflow.EchoFlowApp
import com.kshitijai.echoflow.data.api.ApiResult
import com.kshitijai.echoflow.data.api.AudioCaptureCompleteRequest
import com.kshitijai.echoflow.data.api.AudioUploadUrlRequest
import com.kshitijai.echoflow.data.api.CaptureAckResponse
import com.kshitijai.echoflow.data.api.ScreenCaptureRequest
import com.kshitijai.echoflow.data.db.CaptureStatus
import com.kshitijai.echoflow.data.db.CaptureType
import com.kshitijai.echoflow.data.db.PendingCaptureEntity
import com.kshitijai.echoflow.security.SecureFileWiper
import java.io.File
import java.util.concurrent.TimeUnit

class SyncCapturesWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? EchoFlowApp ?: return Result.failure()
        val vault = app.vaultRepository.getSnapshot()
        if (!vault.isPaired) {
            return Result.success()
        }

        val dao = app.database.pendingCaptureDao()
        val api = app.apiClient
        val queue = dao.getRetryableCaptures()
        if (queue.isEmpty()) {
            return Result.success()
        }

        var shouldRetryWorker = false

        for (item in queue) {
            val nextAttempt = item.attemptCount + 1
            dao.updateStatus(
                id = item.id,
                status = CaptureStatus.UPLOADING,
                attemptCount = nextAttempt,
                errorMessage = null
            )

            val outcome: ApiResult<CaptureAckResponse> = when (item.captureType) {
                CaptureType.AUDIO -> syncAudioCapture(item, vault.baseUrl, vault.bearerToken, api)
                CaptureType.SCREEN -> syncScreenCapture(item, vault.baseUrl, vault.bearerToken, api)
                else -> ApiResult.ClientError(400, "Unknown capture type: ${item.captureType}")
            }

            when (outcome) {
                is ApiResult.Success -> {
                    // Delete local private capture file(s) ONLY after confirmed 200 OK ACK.
                    item.localFilePath?.let { path -> SecureFileWiper.secureDelete(File(path)) }
                    item.thumbnailFilePath?.let { path -> SecureFileWiper.secureDelete(File(path)) }
                    dao.markSynced(
                        id = item.id,
                        remoteCaptureId = outcome.data.captureId,
                        remoteTitle = outcome.data.title,
                        remoteSummary = outcome.data.summary
                    )
                }
                is ApiResult.AuthError -> {
                    dao.updateStatus(
                        id = item.id,
                        status = CaptureStatus.AUTH_ERROR,
                        attemptCount = nextAttempt,
                        errorMessage = "HTTP ${outcome.code}: ${outcome.message}"
                    )
                }
                is ApiResult.ClientError -> {
                    dao.updateStatus(
                        id = item.id,
                        status = CaptureStatus.FAILED,
                        attemptCount = nextAttempt,
                        errorMessage = "HTTP ${outcome.code}: ${outcome.message}"
                    )
                }
                is ApiResult.RetryableError -> {
                    dao.updateStatus(
                        id = item.id,
                        status = CaptureStatus.PENDING,
                        attemptCount = nextAttempt,
                        errorMessage = outcome.message
                    )
                    shouldRetryWorker = true
                }
            }
        }

        return if (shouldRetryWorker) Result.retry() else Result.success()
    }

    private suspend fun syncAudioCapture(
        item: PendingCaptureEntity,
        baseUrl: String,
        token: String,
        api: com.kshitijai.echoflow.data.api.EchoLogApiClient
    ): ApiResult<CaptureAckResponse> {
        val path = item.localFilePath ?: return ApiResult.ClientError(400, "Missing local audio file path")
        val audioFile = File(path)
        if (!audioFile.exists() || audioFile.length() <= 0L) {
            return ApiResult.ClientError(404, "Local audio file missing on disk")
        }

        // Step 1: Request signed upload URL
        val urlResult = api.requestAudioUploadUrl(
            baseUrl = baseUrl,
            bearerToken = token,
            requestPayload = AudioUploadUrlRequest(
                entryDate = item.entryDate,
                mimeType = "audio/mp4",
                fileSize = audioFile.length()
            )
        )
        val signedInfo = when (urlResult) {
            is ApiResult.Success -> urlResult.data
            is ApiResult.AuthError -> return urlResult
            is ApiResult.ClientError -> return urlResult
            is ApiResult.RetryableError -> return urlResult
        }

        // Step 2: Direct raw binary PUT to Supabase storage
        val putResult = api.uploadAudioBytes(
            signedUrl = signedInfo.signedUrl,
            audioFile = audioFile,
            contentType = signedInfo.contentType.ifBlank { "audio/mp4" }
        )
        when (putResult) {
            is ApiResult.Success -> Unit
            is ApiResult.AuthError -> return putResult
            is ApiResult.ClientError -> return putResult
            is ApiResult.RetryableError -> return putResult
        }

        // Step 3: Trigger EchoLog transcription & summary
        return api.completeAudioCapture(
            baseUrl = baseUrl,
            bearerToken = token,
            requestPayload = AudioCaptureCompleteRequest(
                entryDate = item.entryDate,
                storagePath = signedInfo.storagePath,
                mimeType = "audio/mp4",
                durationSeconds = item.durationSeconds.coerceAtLeast(1),
                origin = "echoflow_apk",
                capturedAt = item.capturedAtIso,
                sourceAppLabel = item.sourceAppLabel.ifBlank { "EchoFlow" },
                deleteAudioImmediately = item.deleteAudioImmediately
            )
        )
    }

    private suspend fun syncScreenCapture(
        item: PendingCaptureEntity,
        baseUrl: String,
        token: String,
        api: com.kshitijai.echoflow.data.api.EchoLogApiClient
    ): ApiResult<CaptureAckResponse> {
        val imagePath = item.localFilePath ?: return ApiResult.ClientError(400, "Missing cached screen WebP")
        val thumbPath = item.thumbnailFilePath ?: return ApiResult.ClientError(400, "Missing cached thumbnail WebP")
        val imageFile = File(imagePath)
        val thumbFile = File(thumbPath)
        if (!imageFile.exists() || !thumbFile.exists()) {
            return ApiResult.ClientError(404, "Cached screen capture files missing")
        }

        val imageBase64 = Base64.encodeToString(imageFile.readBytes(), Base64.NO_WRAP)
        val thumbBase64 = Base64.encodeToString(thumbFile.readBytes(), Base64.NO_WRAP)
        val localUuid = item.localCaptureUuid ?: return ApiResult.ClientError(400, "Missing localCaptureUuid")

        return api.uploadScreenCapture(
            baseUrl = baseUrl,
            bearerToken = token,
            requestPayload = ScreenCaptureRequest(
                entryDate = item.entryDate,
                origin = "echoflow_apk",
                capturedAt = item.capturedAtIso,
                localCaptureUuid = localUuid,
                sourceAppLabel = item.sourceAppLabel.ifBlank { "Android" },
                sourceUrl = item.sourceUrl,
                imageBase64 = imageBase64,
                imageMimeType = "image/webp",
                thumbnailBase64 = thumbBase64,
                extractedTextHint = item.extractedTextHint
            )
        )
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "echoflow_sync_captures"

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<SyncCapturesWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
