package com.kshitijai.echoflow.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class AuthError(val code: Int, val message: String) : ApiResult<Nothing>()
    data class ClientError(val code: Int, val message: String) : ApiResult<Nothing>()
    data class RetryableError(val code: Int?, val message: String) : ApiResult<Nothing>()
}

sealed class ConnectionTestResult {
    data class Connected(val detail: String) : ConnectionTestResult()
    data class AuthFailed(val code: Int, val detail: String) : ConnectionTestResult()
    data class NetworkError(val detail: String) : ConnectionTestResult()
}

class EchoLogApiClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson(),
    private val allowCleartextLocalhostForTests: Boolean = false
) {
    suspend fun requestAudioUploadUrl(
        baseUrl: String,
        bearerToken: String,
        requestPayload: AudioUploadUrlRequest
    ): ApiResult<AudioUploadUrlResponse> = withContext(Dispatchers.IO) {
        val safeBase = validateSecureUrl(baseUrl)
            ?: return@withContext ApiResult.ClientError(400, "Refused insecure baseUrl (HTTPS required)")
        if (!CaptureValidators.isValidEntryDate(requestPayload.entryDate)) {
            return@withContext ApiResult.ClientError(400, "Invalid local entryDate: ${requestPayload.entryDate}")
        }
        if (requestPayload.fileSize <= 0L || requestPayload.fileSize > CaptureValidators.MAX_AUDIO_BYTES) {
            return@withContext ApiResult.ClientError(400, "Audio file size out of bounds: ${requestPayload.fileSize}")
        }
        val url = "$safeBase/api/captures/audio-url"
        val body = json.encodeToString(requestPayload).toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${bearerToken.trim()}")
            .header("Accept", "application/json")
            .post(body)
            .build()

        executeJsonRequest(request) { responseBody ->
            json.decodeFromString<AudioUploadUrlResponse>(responseBody)
        }
    }

    /**
     * Direct binary PUT to Supabase signed upload URL.
     * Raw audio/mp4 bytes only — NEVER wrapped in multipart/form-data.
     */
    suspend fun uploadAudioBytes(
        signedUrl: String,
        audioFile: File,
        contentType: String = "audio/mp4"
    ): ApiResult<Unit> = withContext(Dispatchers.IO) {
        val safeSignedUrl = validateSecureUrl(signedUrl)
            ?: return@withContext ApiResult.ClientError(400, "Refused insecure signedUrl (HTTPS required)")
        if (!audioFile.exists() || audioFile.length() <= 0L) {
            return@withContext ApiResult.ClientError(400, "Local audio file missing or empty")
        }
        val mediaType = contentType.toMediaType()
        val request = Request.Builder()
            .url(safeSignedUrl)
            .header("Content-Type", contentType)
            .put(audioFile.asRequestBody(mediaType))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyText = CaptureValidators.redactSecrets(response.body?.string())
                when {
                    response.isSuccessful -> ApiResult.Success(Unit)
                    response.code == 401 || response.code == 403 ->
                        ApiResult.AuthError(response.code, bodyText.ifBlank { "Signed upload rejected (${response.code})" })
                    response.code in 500..599 || response.code == 408 || response.code == 429 ->
                        ApiResult.RetryableError(response.code, bodyText.ifBlank { "Storage transient error (${response.code})" })
                    else ->
                        ApiResult.ClientError(response.code, bodyText.ifBlank { "Storage upload failed (${response.code})" })
                }
            }
        } catch (e: IOException) {
            ApiResult.RetryableError(null, e.message ?: "Network error during binary upload")
        }
    }

    suspend fun completeAudioCapture(
        baseUrl: String,
        bearerToken: String,
        requestPayload: AudioCaptureCompleteRequest
    ): ApiResult<CaptureAckResponse> = withContext(Dispatchers.IO) {
        val safeBase = validateSecureUrl(baseUrl)
            ?: return@withContext ApiResult.ClientError(400, "Refused insecure baseUrl (HTTPS required)")
        val url = "$safeBase/api/captures/audio"
        val body = json.encodeToString(requestPayload).toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${bearerToken.trim()}")
            .header("Accept", "application/json")
            .post(body)
            .build()

        executeJsonRequest(request) { responseBody ->
            json.decodeFromString<CaptureAckResponse>(responseBody)
        }
    }

    suspend fun uploadScreenCapture(
        baseUrl: String,
        bearerToken: String,
        requestPayload: ScreenCaptureRequest
    ): ApiResult<CaptureAckResponse> = withContext(Dispatchers.IO) {
        val safeBase = validateSecureUrl(baseUrl)
            ?: return@withContext ApiResult.ClientError(400, "Refused insecure baseUrl (HTTPS required)")
        if (!CaptureValidators.isValidLocalCaptureUuid(requestPayload.localCaptureUuid)) {
            return@withContext ApiResult.ClientError(400, "Invalid localCaptureUuid format")
        }
        if (!CaptureValidators.isValidEntryDate(requestPayload.entryDate)) {
            return@withContext ApiResult.ClientError(400, "Invalid entryDate format")
        }
        val url = "$safeBase/api/captures/screen"
        val body = json.encodeToString(requestPayload).toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${bearerToken.trim()}")
            .header("Accept", "application/json")
            .post(body)
            .build()

        executeJsonRequest(request) { responseBody ->
            json.decodeFromString<CaptureAckResponse>(responseBody)
        }
    }

    /**
     * Zero-side-effect connection probe against /api/captures/audio-url.
     * EchoLog verifies Bearer auth & scope before validating payload size (0 -> 400),
     * so 400/422/200 confirms valid auth without allocating storage or creating records.
     */
    suspend fun testConnection(
        baseUrl: String,
        bearerToken: String
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val cleanUrl = validateSecureUrl(baseUrl)
            ?: return@withContext ConnectionTestResult.AuthFailed(0, "HTTPS URL required (cleartext HTTP is blocked)")
        val cleanToken = bearerToken.trim()
        if (cleanToken.isBlank()) {
            return@withContext ConnectionTestResult.AuthFailed(0, "Bearer token is empty")
        }
        val probeBody = """{"entryDate":"probe","mimeType":"audio/mp4","fileSize":0}"""
            .toRequestBody(JSON_MEDIA_TYPE)
        val request = Request.Builder()
            .url("$cleanUrl/api/captures/audio-url")
            .header("Authorization", "Bearer $cleanToken")
            .header("Accept", "application/json")
            .post(probeBody)
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    200, 400, 422 -> ConnectionTestResult.Connected("EchoLog reachable & token verified (HTTP ${response.code})")
                    401 -> ConnectionTestResult.AuthFailed(401, "Unauthorized: token invalid or revoked")
                    403 -> ConnectionTestResult.AuthFailed(403, "Forbidden: token missing required capture scope")
                    else -> ConnectionTestResult.NetworkError("Unexpected server response: HTTP ${response.code}")
                }
            }
        } catch (e: IOException) {
            ConnectionTestResult.NetworkError(e.message ?: "Unable to reach EchoLog server")
        }
    }

    fun parsePairingQr(rawText: String): PairingQrPayload? {
        return runCatching {
            val payload = json.decodeFromString<PairingQrPayload>(rawText.trim())
            val safeBase = validateSecureUrl(payload.baseUrl) ?: return null
            if (payload.token.trim().startsWith("ef_") && payload.token.trim().length >= 16) {
                payload.copy(
                    baseUrl = safeBase,
                    token = payload.token.trim()
                )
            } else {
                null
            }
        }.getOrNull()
    }

    private inline fun <T> executeJsonRequest(
        request: Request,
        parser: (String) -> T
    ): ApiResult<T> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val safeErrorBody = CaptureValidators.redactSecrets(rawBody)
                when {
                    response.isSuccessful -> {
                        runCatching { parser(rawBody) }.fold(
                            onSuccess = { ApiResult.Success(it) },
                            onFailure = { ApiResult.ClientError(response.code, "Malformed JSON: ${it.message}") }
                        )
                    }
                    response.code == 401 || response.code == 403 ->
                        ApiResult.AuthError(response.code, safeErrorBody.ifBlank { "Auth rejected (${response.code})" })
                    response.code in 500..599 || response.code == 408 || response.code == 429 ->
                        ApiResult.RetryableError(response.code, safeErrorBody.ifBlank { "Server error (${response.code})" })
                    else ->
                        ApiResult.ClientError(response.code, safeErrorBody.ifBlank { "HTTP ${response.code}" })
                }
            }
        } catch (e: IOException) {
            ApiResult.RetryableError(null, CaptureValidators.redactSecrets(e.message).ifBlank { "Network unavailable" })
        }
    }

    private fun validateSecureUrl(rawUrl: String): String? {
        val normalized = rawUrl.trim().trimEnd('/')
        if (normalized.startsWith("https://", ignoreCase = true) && normalized.length > "https://".length) {
            return normalized
        }
        if (allowCleartextLocalhostForTests &&
            (normalized.startsWith("http://localhost", ignoreCase = true) ||
                normalized.startsWith("http://127.0.0.1", ignoreCase = true))
        ) {
            return normalized
        }
        return null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultJson(): Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = true
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
