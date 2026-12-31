package com.kshitijai.echoflow.voice

import kotlin.math.sqrt

data class VoiceVerificationResult(
    val passed: Boolean,
    val score: Float,
    val threshold: Float
)

/**
 * Pure Kotlin speaker verification math (L2 normalization, multi-sample mean enrollment,
 * and cosine similarity gating) used on top of WeSpeaker / 3D-Speaker ONNX embeddings.
 */
object VoiceprintMatcher {

    fun l2Normalize(embedding: FloatArray): FloatArray {
        if (embedding.isEmpty()) return FloatArray(0)
        var sumSq = 0.0
        for (v in embedding) {
            sumSq += (v.toDouble() * v.toDouble())
        }
        val norm = sqrt(sumSq)
        if (norm <= 1e-12) return FloatArray(embedding.size)
        return FloatArray(embedding.size) { i -> (embedding[i] / norm).toFloat() }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA) * sqrt(normB)
        if (denom <= 1e-12) return 0f
        return (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    /**
     * Computes the L2-normalized mean embedding across 5-8 enrolled voice samples.
     */
    fun computeMeanEmbedding(samples: List<FloatArray>): FloatArray {
        require(samples.isNotEmpty()) { "At least one voice sample is required" }
        val dim = samples.first().size
        require(dim > 0) { "Voice embedding dimension must be > 0" }
        require(samples.all { it.size == dim }) { "All voice embeddings must have equal dimensions" }

        val sum = DoubleArray(dim)
        for (sample in samples) {
            val normalized = l2Normalize(sample)
            for (i in 0 until dim) {
                sum[i] += normalized[i].toDouble()
            }
        }
        val mean = FloatArray(dim) { i -> (sum[i] / samples.size).toFloat() }
        return l2Normalize(mean)
    }

    fun verify(
        candidateEmbedding: FloatArray,
        enrolledEmbedding: FloatArray,
        threshold: Float
    ): VoiceVerificationResult {
        if (candidateEmbedding.isEmpty() || enrolledEmbedding.isEmpty()) {
            return VoiceVerificationResult(passed = false, score = 0f, threshold = threshold)
        }
        val score = cosineSimilarity(candidateEmbedding, enrolledEmbedding)
        return VoiceVerificationResult(
            passed = score >= threshold,
            score = score,
            threshold = threshold
        )
    }
}
