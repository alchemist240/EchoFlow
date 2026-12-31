package com.kshitijai.echoflow.data.api

import kotlinx.serialization.Serializable
import java.time.Clock
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@Serializable
data class PairingQrPayload(
    val baseUrl: String,
    val token: String,
    val scopes: List<String> = emptyList(),
    val deviceName: String = ""
)

@Serializable
data class AudioUploadUrlRequest(
    val entryDate: String,
    val mimeType: String = "audio/mp4",
    val fileSize: Long
)

@Serializable
data class AudioUploadUrlResponse(
    val storagePath: String,
    val token: String? = null,
    val signedUrl: String,
    val contentType: String = "audio/mp4"
)

@Serializable
data class AudioCaptureCompleteRequest(
    val entryDate: String,
    val storagePath: String,
    val mimeType: String = "audio/mp4",
    val durationSeconds: Int,
    val origin: String = "echoflow_apk",
    val capturedAt: String,
    val sourceAppLabel: String = "EchoFlow",
    val deleteAudioImmediately: Boolean = false
)

@Serializable
data class ScreenCaptureRequest(
    val entryDate: String,
    val origin: String = "echoflow_apk",
    val capturedAt: String,
    val localCaptureUuid: String,
    val sourceAppLabel: String,
    val sourceUrl: String? = null,
    val imageBase64: String,
    val imageMimeType: String = "image/webp",
    val thumbnailBase64: String,
    val extractedTextHint: String? = null
)

@Serializable
data class CaptureAckResponse(
    val captureId: String? = null,
    val title: String? = null,
    val summary: String? = null
)

object CaptureValidators {
    private val LOCAL_UUID_REGEX = Regex("^[a-zA-Z0-9_-]{8,80}$")
    private val LOCAL_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    const val MAX_AUDIO_BYTES: Long = 25L * 1024L * 1024L
    const val SAFE_SEGMENT_AUDIO_BYTES: Long = 24L * 1024L * 1024L
    const val MAX_THUMBNAIL_BYTES: Int = 100 * 1024
    const val MAX_OCR_HINT_CHARS: Int = 4000

    fun isValidLocalCaptureUuid(cid: String?): Boolean {
        if (cid.isNullOrBlank()) return false
        return LOCAL_UUID_REGEX.matches(cid)
    }

    fun isValidEntryDate(entryDate: String?): Boolean {
        if (entryDate.isNullOrBlank()) return false
        return LOCAL_DATE_REGEX.matches(entryDate)
    }

    fun generateLocalCaptureUuid(): String {
        val raw = UUID.randomUUID().toString().replace("-", "").take(16)
        return "cap_$raw"
    }

    private val CONTROL_AND_BIDI_REGEX = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]")
    private val TOKEN_REDACT_REGEX = Regex("(ef_(?:live|test)_[a-zA-Z0-9_-]+|Bearer\\s+\\S+|(?:token|apikey|authorization)=[^&\\s]+)", RegexOption.IGNORE_CASE)

    fun sanitizeOcrHint(text: String?): String? {
        val cleaned = text
            ?.replace(CONTROL_AND_BIDI_REGEX, "")
            ?.trim()
            .orEmpty()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length <= MAX_OCR_HINT_CHARS) {
            cleaned
        } else {
            cleaned.substring(0, MAX_OCR_HINT_CHARS)
        }
    }

    fun sanitizeAppLabel(label: String?): String {
        val cleaned = label
            ?.replace(CONTROL_AND_BIDI_REGEX, "")
            ?.replace(Regex("[\\r\\n]+"), " ")
            ?.trim()
            .orEmpty()
        return if (cleaned.isEmpty()) "Android" else cleaned.take(80)
    }

    fun redactSecrets(text: String?, maxLength: Int = 280): String {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val redacted = raw.replace(TOKEN_REDACT_REGEX, "[REDACTED]")
        return if (redacted.length <= maxLength) redacted else redacted.substring(0, maxLength)
    }
}

class LocalDateProvider(
    private val clock: Clock = Clock.systemDefaultZone()
) {
    fun todayLocalDate(): String {
        val localDate = LocalDate.now(clock)
        return localDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    fun nowLocalIsoTimestamp(): String {
        return OffsetDateTime.now(clock).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    fun localDateAtZone(zoneId: ZoneId): String {
        return LocalDate.now(clock.withZone(zoneId)).format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
}
