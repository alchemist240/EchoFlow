package com.kshitijai.echoflow.voice

enum class VoiceCommand(val labelTag: String, val displayLabel: String) {
    START_AUDIO("START_AUDIO", "Start Audio Recording"),
    STOP_AUDIO("STOP_AUDIO", "Stop Audio Recording"),
    ANALYZE_SCREEN("ANALYZE_SCREEN", "Analyze Screen")
}

data class KeywordRule(
    val phrase: String,
    val command: VoiceCommand,
    val boostingScore: Float = 1.6f,
    val triggerThreshold: Float = 0.25f
)

/**
 * Exact voice command catalog and SentencePiece BPE tokenizer for sherpa-onnx KWS
 * (`sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`).
 */
object VoiceCommandClassifier {

    val SUPPORTED_RULES: List<KeywordRule> = listOf(
        // START_AUDIO
        KeywordRule("HEY ECHO FLOW START RECORDING", VoiceCommand.START_AUDIO, 1.5f, 0.25f),
        KeywordRule("ECHO FLOW START RECORDING", VoiceCommand.START_AUDIO, 1.6f, 0.25f),
        KeywordRule("ECHO FLOW START RECORD", VoiceCommand.START_AUDIO, 1.6f, 0.25f),

        // STOP_AUDIO
        KeywordRule("HEY ECHO FLOW STOP", VoiceCommand.STOP_AUDIO, 1.7f, 0.22f),
        KeywordRule("ECHO FLOW STOP RECORDING", VoiceCommand.STOP_AUDIO, 1.7f, 0.22f),
        KeywordRule("ECHO FLOW STOP", VoiceCommand.STOP_AUDIO, 1.8f, 0.22f),

        // ANALYZE_SCREEN
        KeywordRule("HEY ECHO FLOW CAPTURE MY SCREEN", VoiceCommand.ANALYZE_SCREEN, 1.5f, 0.25f),
        KeywordRule("HEY ECHO FLOW ANALYZE MY SCREEN", VoiceCommand.ANALYZE_SCREEN, 1.5f, 0.25f),
        KeywordRule("ECHO FLOW CAPTURE MY SCREEN", VoiceCommand.ANALYZE_SCREEN, 1.6f, 0.25f),
        KeywordRule("ECHO FLOW CAPTURE", VoiceCommand.ANALYZE_SCREEN, 1.6f, 0.28f),
        KeywordRule("ECHO FLOW ANALYZE", VoiceCommand.ANALYZE_SCREEN, 1.6f, 0.28f)
    )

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
            normalized.contains("START RECORD") -> VoiceCommand.START_AUDIO
            normalized.contains("CAPTURE") || normalized.contains("ANALYZE") -> VoiceCommand.ANALYZE_SCREEN
            else -> null
        }
    }
}

/**
 * Greedy longest-match SentencePiece BPE tokenizer against sherpa-onnx's `tokens.txt`,
 * guaranteeing every emitted keyword line contains only valid in-vocabulary tokens.
 */
object BpeKeywordTokenizer {
    private const val SPIECE_PREFIX = "\u2581" // '▁'

    fun parseVocabFromTokensText(tokensText: String): Set<String> {
        val vocab = HashSet<String>()
        tokensText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty()) {
                val spaceIdx = trimmed.indexOf(' ')
                val token = if (spaceIdx > 0) trimmed.substring(0, spaceIdx) else trimmed
                if (!token.startsWith("<")) {
                    vocab.add(token)
                }
            }
        }
        return vocab
    }

    fun tokenizePhrase(phrase: String, vocab: Set<String>): List<String>? {
        val words = phrase.trim().uppercase()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (words.isEmpty()) return null

        val result = ArrayList<String>()
        for (word in words) {
            val spWord = SPIECE_PREFIX + word
            val tokens = greedySegment(spWord, vocab) ?: return null
            result.addAll(tokens)
        }
        return result
    }

    private fun greedySegment(text: String, vocab: Set<String>): List<String>? {
        val pieces = ArrayList<String>()
        var idx = 0
        while (idx < text.length) {
            var matched: String? = null
            for (end in text.length downTo idx + 1) {
                val candidate = text.substring(idx, end)
                if (candidate in vocab) {
                    matched = candidate
                    idx = end
                    break
                }
            }
            if (matched == null) {
                // Skip leading '▁' if standalone '▁' wasn't in vocab and retry raw word
                if (idx == 0 && text.startsWith(SPIECE_PREFIX)) {
                    idx = 1
                    continue
                }
                return null
            }
            pieces.add(matched)
        }
        return pieces
    }

    fun generateKeywordsFile(
        vocab: Set<String>,
        rules: List<KeywordRule> = VoiceCommandClassifier.SUPPORTED_RULES
    ): String {
        val sb = StringBuilder()
        for (rule in rules) {
            val tokens = tokenizePhrase(rule.phrase, vocab) ?: continue
            sb.append(tokens.joinToString(" "))
            sb.append(" :").append(rule.boostingScore)
            sb.append(" #").append(rule.triggerThreshold)
            sb.append(" @").append(rule.command.labelTag)
            sb.append('\n')
        }
        return sb.toString()
    }
}
