package com.kshitijai.echoflow.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecentScreenshotMatcherTest {

    @Test
    fun picksNewestFreshScreenshotAndIgnoresCameraOrStaleOrProcessedPhotos() {
        val now = 1_700_000_100L
        val candidates = listOf(
            // Camera photo (must be ignored!)
            ScreenshotCandidate(101L, "IMG_20270101.jpg", "DCIM/Camera/", now - 5L),
            // Already processed screenshot (must be ignored!)
            ScreenshotCandidate(102L, "Screenshot_new.png", "Pictures/Screenshots/", now - 8L),
            // Valid fresh screenshot (should win!)
            ScreenshotCandidate(103L, "Screenshot_valid.png", "Pictures/Screenshots/", now - 15L),
            // Too old (> 45s)
            ScreenshotCandidate(104L, "Screenshot_old.png", "Pictures/Screenshots/", now - 90L)
        )

        val picked = RecentScreenshotMatcher.selectFreshScreenshot(
            candidates = candidates,
            nowSeconds = now,
            alreadyProcessedIds = setOf(102L)
        )
        assertEquals(103L, picked?.mediaStoreId)
    }

    @Test
    fun returnsNullWhenNoFreshScreenshotExists() {
        val now = 1_700_000_100L
        val staleOnly = listOf(
            ScreenshotCandidate(201L, "Screenshot_old.png", "Pictures/Screenshots/", now - 120L)
        )
        assertNull(
            RecentScreenshotMatcher.selectFreshScreenshot(
                candidates = staleOnly,
                nowSeconds = now,
                alreadyProcessedIds = emptySet()
            )
        )
    }
}
