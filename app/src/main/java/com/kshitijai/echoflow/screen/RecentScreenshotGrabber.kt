package com.kshitijai.echoflow.screen

import android.content.ContentUris
import android.content.Context
import android.graphics.ImageDecoder
import android.provider.MediaStore
import com.kshitijai.echoflow.data.sync.CaptureRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ScreenshotCandidate(
    val mediaStoreId: Long,
    val displayName: String,
    val relativePath: String?,
    val dateAddedSeconds: Long
)

/**
 * Pure freshness & path validator for Option 2B (3-Finger Screenshot + Voice "EchoFlow, capture").
 */
object RecentScreenshotMatcher {
    const val DEFAULT_MAX_AGE_SECONDS = 45L

    fun selectFreshScreenshot(
        candidates: List<ScreenshotCandidate>,
        nowSeconds: Long,
        alreadyProcessedIds: Set<Long>,
        maxAgeSeconds: Long = DEFAULT_MAX_AGE_SECONDS
    ): ScreenshotCandidate? {
        return candidates
            .asSequence()
            .filter { it.mediaStoreId > 0L && it.mediaStoreId !in alreadyProcessedIds }
            .filter { isScreenshotLocation(it.relativePath, it.displayName) }
            .filter { (nowSeconds - it.dateAddedSeconds) in 0L..maxAgeSeconds }
            .maxByOrNull { it.dateAddedSeconds }
    }

    fun isScreenshotLocation(relativePath: String?, displayName: String?): Boolean {
        val path = relativePath.orEmpty().lowercase()
        val name = displayName.orEmpty().lowercase()
        return path.contains("screenshot") || name.startsWith("screenshot")
    }
}

/**
 * Option 2B Fallback: When EchoFlow is NOT set as the Default Digital Assistant (e.g. if user
 * keeps Google Gemini for Circle to Search), saying "EchoFlow, capture" after taking a native
 * OnePlus 3-finger screenshot automatically grabs that fresh screenshot from MediaStore and
 * syncs it to EchoLog with zero AccessibilityService required.
 */
class RecentScreenshotGrabber(
    private val context: Context,
    private val captureRepository: CaptureRepository
) {
    private val processedIds = LinkedHashSet<Long>()

    suspend fun grabLatestAndEnqueue(): Result<String> = withContext(Dispatchers.IO) {
        return@withContext runCatching {
            val nowSec = System.currentTimeMillis() / 1000L
            val candidates = queryRecentImages(nowSec - RecentScreenshotMatcher.DEFAULT_MAX_AGE_SECONDS - 10L)
            val match = RecentScreenshotMatcher.selectFreshScreenshot(
                candidates = candidates,
                nowSeconds = nowSec,
                alreadyProcessedIds = processedIds
            ) ?: throw IllegalStateException(
                "No fresh screenshot in last 45s. Take a 3-finger screenshot first or set EchoFlow as Default Assistant."
            )

            val contentUri = ContentUris.withAppendedId(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                match.mediaStoreId
            )
            val source = ImageDecoder.createSource(context.contentResolver, contentUri)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            try {
                val processor = ScreenCaptureProcessor(context.applicationContext, captureRepository)
                val uuid = processor.processExistingMediaStoreImage(
                    fullBitmap = bitmap,
                    existingMediaStoreId = match.mediaStoreId,
                    displayName = match.displayName,
                    sourceAppLabel = "Screenshot"
                ).getOrThrow()
                processedIds.add(match.mediaStoreId)
                uuid
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    private fun queryRecentImages(minDateAddedSeconds: Long): List<ScreenshotCandidate> {
        val out = ArrayList<ScreenshotCandidate>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_ADDED
        )
        val selection = "${MediaStore.Images.Media.DATE_ADDED} >= ?"
        val selectionArgs = arrayOf(minDateAddedSeconds.toString())
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val pathIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
            val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            var count = 0
            while (cursor.moveToNext() && count < 10) {
                out.add(
                    ScreenshotCandidate(
                        mediaStoreId = cursor.getLong(idIdx),
                        displayName = cursor.getString(nameIdx).orEmpty(),
                        relativePath = cursor.getString(pathIdx),
                        dateAddedSeconds = cursor.getLong(dateIdx)
                    )
                )
                count++
            }
        }
        return out
    }
}
