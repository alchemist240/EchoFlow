package com.kshitijai.echoflow.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class VoiceprintMatcherTest {

    @Test
    fun l2NormalizeProducesUnitVector() {
        val normalized = VoiceprintMatcher.l2Normalize(floatArrayOf(3f, 4f))
        assertEquals(0.6f, normalized[0], 1e-5f)
        assertEquals(0.8f, normalized[1], 1e-5f)
        val norm = sqrt(normalized[0] * normalized[0] + normalized[1] * normalized[1])
        assertEquals(1.0f, norm, 1e-5f)
    }

    @Test
    fun cosineSimilarityHandlesIdenticalOrthogonalAndOpposite() {
        val a = floatArrayOf(1f, 0f, 0f)
        val b = floatArrayOf(0f, 1f, 0f)
        val c = floatArrayOf(-1f, 0f, 0f)

        assertEquals(1.0f, VoiceprintMatcher.cosineSimilarity(a, a), 1e-5f)
        assertEquals(0.0f, VoiceprintMatcher.cosineSimilarity(a, b), 1e-5f)
        assertEquals(-1.0f, VoiceprintMatcher.cosineSimilarity(a, c), 1e-5f)
    }

    @Test
    fun meanEnrollmentEmbeddingVerifiesMatchingSpeakerAndRejectsImpostor() {
        val samples = listOf(
            floatArrayOf(0.80f, 0.55f, 0.12f, 0.05f),
            floatArrayOf(0.82f, 0.52f, 0.15f, 0.03f),
            floatArrayOf(0.78f, 0.58f, 0.10f, 0.07f),
            floatArrayOf(0.81f, 0.54f, 0.13f, 0.04f),
            floatArrayOf(0.79f, 0.56f, 0.11f, 0.06f)
        )
        val enrolled = VoiceprintMatcher.computeMeanEmbedding(samples)

        val genuine = VoiceprintMatcher.verify(
            candidateEmbedding = floatArrayOf(0.80f, 0.54f, 0.14f, 0.04f),
            enrolledEmbedding = enrolled,
            threshold = 0.62f
        )
        assertTrue(genuine.passed)
        assertTrue(genuine.score > 0.99f)

        val impostor = VoiceprintMatcher.verify(
            candidateEmbedding = floatArrayOf(-0.10f, 0.15f, 0.95f, 0.25f),
            enrolledEmbedding = enrolled,
            threshold = 0.62f
        )
        assertFalse(impostor.passed)
        assertTrue(impostor.score < 0.62f)
    }

    @Test
    fun emptyEmbeddingsNeverPassVerification() {
        val result = VoiceprintMatcher.verify(FloatArray(0), floatArrayOf(1f, 0f), 0.62f)
        assertFalse(result.passed)
        assertEquals(0f, result.score, 1e-6f)
    }
}
