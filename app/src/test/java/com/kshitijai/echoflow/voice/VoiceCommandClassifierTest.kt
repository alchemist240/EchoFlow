package com.kshitijai.echoflow.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VoiceCommandClassifierTest {

    @Test
    fun classifiesAllSupportedVoiceCommandsAndLabels() {
        assertEquals(VoiceCommand.START_AUDIO, VoiceCommandClassifier.classify("START_AUDIO"))
        assertEquals(VoiceCommand.START_AUDIO, VoiceCommandClassifier.classify("Hey EchoFlow, start recording"))
        assertEquals(VoiceCommand.START_AUDIO, VoiceCommandClassifier.classify("EchoFlow, start recording"))
        assertEquals(VoiceCommand.START_AUDIO, VoiceCommandClassifier.classify("EchoFlow, start record"))

        assertEquals(VoiceCommand.STOP_AUDIO, VoiceCommandClassifier.classify("STOP_AUDIO"))
        assertEquals(VoiceCommand.STOP_AUDIO, VoiceCommandClassifier.classify("Hey EchoFlow, stop"))
        assertEquals(VoiceCommand.STOP_AUDIO, VoiceCommandClassifier.classify("EchoFlow, stop"))
        assertEquals(VoiceCommand.STOP_AUDIO, VoiceCommandClassifier.classify("EchoFlow, stop recording"))

        assertEquals(VoiceCommand.ANALYZE_SCREEN, VoiceCommandClassifier.classify("ANALYZE_SCREEN"))
        assertEquals(VoiceCommand.ANALYZE_SCREEN, VoiceCommandClassifier.classify("Hey EchoFlow, capture my screen"))
        assertEquals(VoiceCommand.ANALYZE_SCREEN, VoiceCommandClassifier.classify("Hey EchoFlow, analyze my screen"))
        assertEquals(VoiceCommand.ANALYZE_SCREEN, VoiceCommandClassifier.classify("EchoFlow, capture my screen"))
        assertEquals(VoiceCommand.ANALYZE_SCREEN, VoiceCommandClassifier.classify("EchoFlow, capture"))
        assertEquals(VoiceCommand.ANALYZE_SCREEN, VoiceCommandClassifier.classify("EchoFlow, analyze"))
    }

    @Test
    fun rejectsUnrelatedPhrases() {
        assertNull(VoiceCommandClassifier.classify(""))
        assertNull(VoiceCommandClassifier.classify("Hey Google, start recording"))
        assertNull(VoiceCommandClassifier.classify("stop recording"))
        assertNull(VoiceCommandClassifier.classify("EchoFlow hello world"))
    }

    @Test
    fun bpeTokenizerEncodesAllRulesUsingLiveKwsTokensIfPresent() {
        val tokensFile = File("src/main/assets/models/kws/tokens.txt")
        val vocab = if (tokensFile.exists()) {
            BpeKeywordTokenizer.parseVocabFromTokensText(tokensFile.readText(Charsets.UTF_8))
        } else {
            // Minimal fallback alphabet for clean CI runs before fetch-models.ps1
            val chars = ('A'..'Z').map { it.toString() } + ('A'..'Z').map { "\u2581$it" }
            chars.toSet()
        }

        val generated = BpeKeywordTokenizer.generateKeywordsFile(vocab)
        val lines = generated.lines().filter { it.isNotBlank() }
        assertEquals(VoiceCommandClassifier.SUPPORTED_RULES.size, lines.size)

        for (line in lines) {
            val tokenSection = line.substringBefore(" :").trim()
            val pieces = tokenSection.split(" ")
            assertTrue("Expected tokens in line: $line", pieces.isNotEmpty())
            for (piece in pieces) {
                assertTrue("Token '$piece' missing from vocab in line: $line", piece in vocab)
            }
            val label = line.substringAfter("@").trim()
            assertNotNull("Label '$label' should map to a VoiceCommand", VoiceCommandClassifier.classify(label))
        }
    }
}
