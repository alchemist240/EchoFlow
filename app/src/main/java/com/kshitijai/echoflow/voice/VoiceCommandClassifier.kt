package com.kshitijai.echoflow.voice

enum class VoiceCommand(val labelTag: String, val displayLabel: String) {
    START_AUDIO("START_AUDIO", "Start Audio Recording"),
    STOP_AUDIO("STOP_AUDIO", "Stop Audio Recording"),
    ANALYZE_SCREEN("ANALYZE_SCREEN", "Analyze Screen")
}

data class KeywordRule(
    val phrase: String,
    val command: VoiceCommand,
    val boostingScore: Float = 2.0f,
    val triggerThreshold: Float = 0.18f
)

/**
 * Exact voice command catalog and SentencePiece Viterbi BPE tokenizer for sherpa-onnx KWS
 * (`sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`).
 */
object VoiceCommandClassifier {

    /**
     * Built-in default rules. Includes both 2-word ("ECHO FLOW") and 1-word ("ECHOFLOW")
     * phonetic forms plus high-recall core triggers (e.g. "ECHO FLOW CAPTURE" automatically
     * matches "Hey EchoFlow, capture my screen" and "EchoFlow, capture the screen").
     */
    val SUPPORTED_RULES: List<KeywordRule> = listOf(
        // START_AUDIO
        KeywordRule("HEY ECHO FLOW START RECORDING", VoiceCommand.START_AUDIO, 2.0f, 0.16f),
        KeywordRule("ECHO FLOW START RECORDING", VoiceCommand.START_AUDIO, 2.0f, 0.16f),
        KeywordRule("ECHO FLOW START RECORD", VoiceCommand.START_AUDIO, 2.0f, 0.17f),
        KeywordRule("ECHO FLOW START", VoiceCommand.START_AUDIO, 2.1f, 0.18f),
        KeywordRule("ECHOFLOW START", VoiceCommand.START_AUDIO, 2.1f, 0.18f),
        KeywordRule("ECHO FLOW RECORD", VoiceCommand.START_AUDIO, 2.1f, 0.18f),
        KeywordRule("ECHOFLOW RECORD", VoiceCommand.START_AUDIO, 2.1f, 0.18f),

        // STOP_AUDIO
        KeywordRule("HEY ECHO FLOW STOP", VoiceCommand.STOP_AUDIO, 2.2f, 0.16f),
        KeywordRule("ECHO FLOW STOP RECORDING", VoiceCommand.STOP_AUDIO, 2.1f, 0.16f),
        KeywordRule("ECHO FLOW STOP", VoiceCommand.STOP_AUDIO, 2.2f, 0.17f),
        KeywordRule("ECHOFLOW STOP", VoiceCommand.STOP_AUDIO, 2.2f, 0.17f),

        // ANALYZE_SCREEN
        KeywordRule("HEY ECHO FLOW CAPTURE MY SCREEN", VoiceCommand.ANALYZE_SCREEN, 2.0f, 0.16f),
        KeywordRule("HEY ECHO FLOW ANALYZE MY SCREEN", VoiceCommand.ANALYZE_SCREEN, 2.0f, 0.16f),
        KeywordRule("ECHO FLOW CAPTURE MY SCREEN", VoiceCommand.ANALYZE_SCREEN, 2.0f, 0.16f),
        KeywordRule("ECHO FLOW CAPTURE THE SCREEN", VoiceCommand.ANALYZE_SCREEN, 2.0f, 0.16f),
        KeywordRule("ECHO FLOW CAPTURE", VoiceCommand.ANALYZE_SCREEN, 2.2f, 0.18f),
        KeywordRule("ECHOFLOW CAPTURE", VoiceCommand.ANALYZE_SCREEN, 2.2f, 0.18f),
        KeywordRule("ECHO FLOW ANALYZE", VoiceCommand.ANALYZE_SCREEN, 2.2f, 0.18f),
        KeywordRule("ECHOFLOW ANALYZE", VoiceCommand.ANALYZE_SCREEN, 2.2f, 0.18f)
    )

    fun buildCombinedRules(
        customStartPhrases: List<String> = emptyList(),
        customStopPhrases: List<String> = emptyList(),
        customScreenPhrases: List<String> = emptyList()
    ): List<KeywordRule> {
        val combined = ArrayList<KeywordRule>(SUPPORTED_RULES.size + 16)
        combined.addAll(SUPPORTED_RULES)
        for (p in customStartPhrases) {
            sanitizePhrase(p)?.let { combined.add(KeywordRule(it, VoiceCommand.START_AUDIO, 2.2f, 0.17f)) }
        }
        for (p in customStopPhrases) {
            sanitizePhrase(p)?.let { combined.add(KeywordRule(it, VoiceCommand.STOP_AUDIO, 2.2f, 0.17f)) }
        }
        for (p in customScreenPhrases) {
            sanitizePhrase(p)?.let { combined.add(KeywordRule(it, VoiceCommand.ANALYZE_SCREEN, 2.2f, 0.17f)) }
        }
        return combined.distinctBy { "${it.phrase}|${it.command.labelTag}" }
    }

    fun sanitizePhrase(raw: String?): String? {
        val cleaned = raw?.trim()
            ?.uppercase()
            ?.replace(Regex("[^A-Z ]"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        return cleaned.takeIf { it.length >= 3 }
    }

    fun classify(rawKeyword: String?): VoiceCommand? {
        val text = rawKeyword?.trim()?.uppercase().orEmpty()
        if (text.isEmpty()) return null

        // Direct @LABEL match returned by sherpa-onnx KWS
        VoiceCommand.entries.firstOrNull { it.labelTag == text }?.let { return it }

        // Fallback phrase normalization for spoken text / raw keywords
        val normalized = text
            .replace("▁", " ")
            .replace("ECHOFLOW", "ECHO FLOW")
            .replace(Regex("[^A-Z ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (!normalized.contains("ECHO FLOW")) return null

        return when {
            normalized.contains("STOP") -> VoiceCommand.STOP_AUDIO
            normalized.contains("RECORD") || normalized.contains("START") -> VoiceCommand.START_AUDIO
            normalized.contains("CAPTURE") || normalized.contains("ANALYZE") -> VoiceCommand.ANALYZE_SCREEN
            else -> null
        }
    }
}

/**
 * Rank-optimal Viterbi BPE tokenizer against sherpa-onnx's `tokens.txt`.
 * Minimizes (pieceCount, sumOfTokenIds) so high-frequency SentencePiece tokens
 * such as `▁START`, `▁MY`, `▁THE`, and `ING` (rank 12) are chosen accurately
 * instead of broken greedy splits like `DI NG`.
 */
object BpeKeywordTokenizer {
    private const val SPIECE_PREFIX = "\u2581" // '▁'
    private const val TOKEN_COUNT_WEIGHT = 10_000L

    fun parseTokenRanks(tokensText: String): Map<String, Int> {
        val ranks = HashMap<String, Int>(512)
        var fallbackIndex = 0
        tokensText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty()) {
                val spaceIdx = trimmed.indexOf(' ')
                val token = if (spaceIdx > 0) trimmed.substring(0, spaceIdx) else trimmed
                val id = if (spaceIdx > 0) {
                    trimmed.substring(spaceIdx + 1).trim().toIntOrNull() ?: fallbackIndex
                } else {
                    fallbackIndex
                }
                if (!token.startsWith("<")) {
                    ranks[token] = id
                }
                fallbackIndex++
            }
        }
        return ranks
    }

    fun parseVocabFromTokensText(tokensText: String): Set<String> = parseTokenRanks(tokensText).keys

    fun tokenizePhrase(phrase: String, tokenRanks: Map<String, Int>): List<String>? {
        val words = phrase.trim().uppercase()
            .replace(Regex("[^A-Z ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (words.isEmpty()) return null

        val result = ArrayList<String>()
        for (word in words) {
            val spWord = SPIECE_PREFIX + word
            val tokens = viterbiSegment(spWord, tokenRanks)
                ?: viterbiSegment(word, tokenRanks)
                ?: return null
            result.addAll(tokens)
        }
        return result
    }

    fun tokenizePhrase(phrase: String, vocab: Set<String>): List<String>? {
        val ranks = vocab.withIndex().associate { (idx, tok) -> tok to idx }
        return tokenizePhrase(phrase, ranks)
    }

    private fun viterbiSegment(text: String, tokenRanks: Map<String, Int>): List<String>? {
        val n = text.length
        val inf = Long.MAX_VALUE / 4
        val dp = LongArray(n + 1) { inf }
        val prev = IntArray(n + 1) { -1 }
        dp[0] = 0L

        for (i in 0 until n) {
            if (dp[i] >= inf) continue
            for (j in i + 1..n) {
                val piece = text.substring(i, j)
                val rank = tokenRanks[piece] ?: continue
                val cost = dp[i] + TOKEN_COUNT_WEIGHT + rank.toLong()
                if (cost < dp[j]) {
                    dp[j] = cost
                    prev[j] = i
                }
            }
        }

        if (prev[n] < 0) return null
        val pieces = ArrayList<String>()
        var cur = n
        while (cur > 0) {
            val p = prev[cur]
            pieces.add(text.substring(p, cur))
            cur = p
        }
        pieces.reverse()
        return pieces
    }

    fun generateKeywordsFile(
        tokenRanks: Map<String, Int>,
        rules: List<KeywordRule> = VoiceCommandClassifier.SUPPORTED_RULES
    ): String {
        val sb = StringBuilder()
        val seenLines = HashSet<String>()
        for (rule in rules) {
            val tokens = tokenizePhrase(rule.phrase, tokenRanks) ?: continue
            val tokenStr = tokens.joinToString(" ")
            val key = "$tokenStr@${rule.command.labelTag}"
            if (!seenLines.add(key)) continue
            sb.append(tokenStr)
            sb.append(" :").append(rule.boostingScore)
            sb.append(" #").append(rule.triggerThreshold)
            sb.append(" @").append(rule.command.labelTag)
            sb.append('\n')
        }
        return sb.toString()
    }

    fun generateKeywordsFile(
        vocab: Set<String>,
        rules: List<KeywordRule> = VoiceCommandClassifier.SUPPORTED_RULES
    ): String {
        val ranks = vocab.withIndex().associate { (idx, tok) -> tok to idx }
        return generateKeywordsFile(ranks, rules)
    }
}
