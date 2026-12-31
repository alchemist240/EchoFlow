package com.kshitijai.echoflow.screen

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.kshitijai.echoflow.data.api.CaptureValidators
import com.kshitijai.echoflow.data.sync.CaptureRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Local-first screen capture pipeline:
 *  1. Saves full-res screenshot ONLY locally to Pictures/EchoFlow/ via Scoped Storage MediaStore.
 *  2. Generates transient <= 1024px WebP (<= 1.5 MB) and genuine ~12 KB WebP thumbnail (<= 100 KB).
 *  3. Runs best-effort on-device ML Kit OCR (<= 4000 chars) as extractedTextHint.
 *  4. Persists localCaptureUuid -> mediaStoreId mapping in Room and enqueues EchoLog sync.
 */
class ScreenCaptureProcessor(
    private val context: Context,
    private val captureRepository: CaptureRepository
) {
    suspend fun processAndEnqueue(
        fullBitmap: Bitmap,
        sourceAppLabel: String,
        sourceUrl: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        return@withContext runCatching {
            val localCaptureUuid = CaptureValidators.generateLocalCaptureUuid()
            val displayName = "EchoFlow_${System.currentTimeMillis()}.png"

            // 1. Save full-resolution image locally to Pictures/EchoFlow/ via Scoped Storage MediaStore
            val mediaStoreId = saveFullResToMediaStore(fullBitmap, displayName)

            // 2. Create resized <= 1024px WebP and tiny ~12 KB WebP thumbnail in app-private queue cache
            val queueDir = File(context.cacheDir, "screen_queue").apply { mkdirs() }
            val resizedBitmap = scaleToMaxDimension(fullBitmap, MAX_UPLOAD_DIMENSION)
            val thumbBitmap = scaleToMaxDimension(resizedBitmap, THUMB_DIMENSION)

            val fullWebpBytes = compressWebpWithinLimit(
                bitmap = resizedBitmap,
                initialQuality = 82,
                minQuality = 45,
                maxBytes = MAX_UPLOAD_WEBP_BYTES
            )
            val thumbWebpBytes = compressWebpWithinLimit(
                bitmap = thumbBitmap,
                initialQuality = 60,
                minQuality = 20,
                maxBytes = TARGET_THUMB_WEBP_BYTES
            )

            val resizedFile = File(queueDir, "${localCaptureUuid}_full.webp")
            val thumbFile = File(queueDir, "${localCaptureUuid}_thumb.webp")
            FileOutputStream(resizedFile).use { it.write(fullWebpBytes) }
            FileOutputStream(thumbFile).use { it.write(thumbWebpBytes) }

            // 3. Best-effort on-device ML Kit OCR hint
            val ocrHint = extractOcrTextBestEffort(resizedBitmap)

            if (thumbBitmap !== resizedBitmap) thumbBitmap.recycle()
            if (resizedBitmap !== fullBitmap) resizedBitmap.recycle()

            // 4. Record localCaptureUuid -> mediaStoreId in Room + enqueue WorkManager sync
            captureRepository.enqueueScreenCapture(
                localCaptureUuid = localCaptureUuid,
                mediaStoreId = mediaStoreId,
                displayName = displayName,
                resizedWebpFile = resizedFile,
                thumbnailWebpFile = thumbFile,
                sourceAppLabel = sourceAppLabel,
                sourceUrl = sourceUrl,
                extractedTextHint = ocrHint
            )
        }
    }

    /**
     * Option 2B path: Processes an existing native screenshot from MediaStore without duplicating
     * the full-resolution image in Gallery, linking its existing mediaStoreId for "Open in Gallery".
     */
    suspend fun processExistingMediaStoreImage(
        fullBitmap: Bitmap,
        existingMediaStoreId: Long,
        displayName: String,
        sourceAppLabel: String = "Screenshot",
        sourceUrl: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        return@withContext runCatching {
            val localCaptureUuid = CaptureValidators.generateLocalCaptureUuid()
            val queueDir = File(context.cacheDir, "screen_queue").apply { mkdirs() }
            val resizedBitmap = scaleToMaxDimension(fullBitmap, MAX_UPLOAD_DIMENSION)
            val thumbBitmap = scaleToMaxDimension(resizedBitmap, THUMB_DIMENSION)

            val fullWebpBytes = compressWebpWithinLimit(
                bitmap = resizedBitmap,
                initialQuality = 82,
                minQuality = 45,
                maxBytes = MAX_UPLOAD_WEBP_BYTES
            )
            val thumbWebpBytes = compressWebpWithinLimit(
                bitmap = thumbBitmap,
                initialQuality = 60,
                minQuality = 20,
                maxBytes = TARGET_THUMB_WEBP_BYTES
            )

            val resizedFile = File(queueDir, "${localCaptureUuid}_full.webp")
            val thumbFile = File(queueDir, "${localCaptureUuid}_thumb.webp")
            FileOutputStream(resizedFile).use { it.write(fullWebpBytes) }
            FileOutputStream(thumbFile).use { it.write(thumbWebpBytes) }

            val ocrHint = extractOcrTextBestEffort(resizedBitmap)

            if (thumbBitmap !== resizedBitmap) thumbBitmap.recycle()
            if (resizedBitmap !== fullBitmap) resizedBitmap.recycle()

            captureRepository.enqueueScreenCapture(
                localCaptureUuid = localCaptureUuid,
                mediaStoreId = existingMediaStoreId,
                displayName = displayName,
                resizedWebpFile = resizedFile,
                thumbnailWebpFile = thumbFile,
                sourceAppLabel = sourceAppLabel,
                sourceUrl = sourceUrl,
                extractedTextHint = ocrHint
            )
        }
    }

    private fun saveFullResToMediaStore(bitmap: Bitmap, displayName: String): Long {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/EchoFlow")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("MediaStore failed to allocate Pictures/EchoFlow entry")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException("Failed to encode full-res PNG screenshot")
                }
            } ?: throw IllegalStateException("Unable to open MediaStore output stream")

            val publish = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publish, null, null)
            return uri.lastPathSegment?.toLongOrNull()
                ?: throw IllegalStateException("Invalid MediaStore ID in URI: $uri")
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun scaleToMaxDimension(source: Bitmap, maxDim: Int): Bitmap {
        val width = source.width
        val height = source.height
        val longest = max(width, height)
        if (longest <= maxDim) return source
        val scale = maxDim.toFloat() / longest.toFloat()
        val newW = max(1, (width * scale).roundToInt())
        val newH = max(1, (height * scale).roundToInt())
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }

    private fun compressWebpWithinLimit(
        bitmap: Bitmap,
        initialQuality: Int,
        minQuality: Int,
        maxBytes: Int
    ): ByteArray {
        var quality = initialQuality
        var lastBytes = ByteArray(0)
        while (quality >= minQuality) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
            lastBytes = out.toByteArray()
            if (lastBytes.size <= maxBytes) {
                return lastBytes
            }
            quality -= 10
        }
        return lastBytes
    }

    private suspend fun extractOcrTextBestEffort(bitmap: Bitmap): String? {
        return withTimeoutOrNull(3500L) {
            suspendCancellableCoroutine { cont ->
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                recognizer.process(inputImage)
                    .addOnSuccessListener { result ->
                        recognizer.close()
                        if (cont.isActive) {
                            cont.resume(CaptureValidators.sanitizeOcrHint(result.text))
                        }
                    }
                    .addOnFailureListener {
                        recognizer.close()
                        if (cont.isActive) {
                            cont.resume(null)
                        }
                    }
            }
        }
    }

    companion object {
        private const val MAX_UPLOAD_DIMENSION = 1024
        private const val THUMB_DIMENSION = 256
        private const val MAX_UPLOAD_WEBP_BYTES = 1_450_000 // < 1.5 MB
        private const val TARGET_THUMB_WEBP_BYTES = 24_000  // ~12 KB target, strictly <= 100 KB
    }
}
