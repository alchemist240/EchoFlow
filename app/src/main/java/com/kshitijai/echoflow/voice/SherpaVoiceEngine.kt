package com.kshitijai.echoflow.voice

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.io.FileOutputStream

/**
 * Wraps the 3-stage offline sherpa-onnx cascade:
 *  Stage 1: Silero VAD (silero_vad.onnx)
 *  Stage 2: Open-Vocabulary Zipformer KWS (sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01)
 *  Stage 3: WeSpeaker VoxCeleb ResNet34 SpeakerEmbeddingExtractor
 */
class SherpaVoiceEngine(private val context: Context) {

    private var vad: Vad? = null
    private var keywordSpotter: KeywordSpotter? = null
    private var kwsStream: OnlineStream? = null
    private var speakerExtractor: SpeakerEmbeddingExtractor? = null

    private val lock = Any()
    private val vadAccumulator = FloatArray(VAD_WINDOW_SIZE)
    private var vadAccCount = 0

    // 0.5s rolling pre-roll buffer so VAD's 150-200ms onset latency never clips "Hey EchoFlow"
    private val preRollRing = FloatArray(PRE_ROLL_SAMPLES)
    private var preRollWritePos = 0
    private var preRollFilled = 0
    private var kwsActive = false
    private var kwsHangoverRemaining = 0

    @Volatile
    var isInitialized: Boolean = false
        private set

    @Volatile
    var statusMessage: String = "Speech models not initialized"
        private set

    private var lastCustomStart: List<String> = emptyList()
    private var lastCustomStop: List<String> = emptyList()
    private var lastCustomScreen: List<String> = emptyList()

    fun initialize(
        customStartPhrases: List<String> = lastCustomStart,
        customStopPhrases: List<String> = lastCustomStop,
        customScreenPhrases: List<String> = lastCustomScreen
    ): Boolean = synchronized(lock) {
        lastCustomStart = customStartPhrases
        lastCustomStop = customStopPhrases
        lastCustomScreen = customScreenPhrases
        if (isInitialized) return true
        return try {
            val modelsRoot = extractModelsToInternalStorage()
            val vadModel = File(modelsRoot, "vad/silero_vad.onnx")
            val kwsDir = File(modelsRoot, "kws")
            val speakerModel = File(modelsRoot, "speaker/wespeaker_en_voxceleb_resnet34.onnx")

            val encoderFile = findFirstExisting(
                kwsDir,
                "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                "encoder-epoch-12-avg-2-chunk-16-left-64.onnx"
            )
            val decoderFile = findFirstExisting(
                kwsDir,
                "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
                "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
            )
            val joinerFile = findFirstExisting(
                kwsDir,
                "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                "joiner-epoch-12-avg-2-chunk-16-left-64.onnx"
            )
            val tokensFile = File(kwsDir, "tokens.txt")

            if (!vadModel.exists() || encoderFile == null || decoderFile == null || joinerFile == null || !tokensFile.exists() || !speakerModel.exists()) {
                statusMessage = "Missing ONNX model assets. Run scripts/fetch-models.ps1 before building."
                isInitialized = false
                return false
            }

            // Generate rank-optimal Viterbi BPE keywords file (built-in + user custom wake phrases)
            val tokenRanks = BpeKeywordTokenizer.parseTokenRanks(tokensFile.readText(Charsets.UTF_8))
            val rules = VoiceCommandClassifier.buildCombinedRules(
                customStartPhrases = customStartPhrases,
                customStopPhrases = customStopPhrases,
                customScreenPhrases = customScreenPhrases
            )
            val keywordsText = BpeKeywordTokenizer.generateKeywordsFile(tokenRanks, rules)
            val keywordsFile = File(kwsDir, "echoflow_keywords.txt")
            keywordsFile.writeText(keywordsText, Charsets.UTF_8)

            val vadConfig = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadModel.absolutePath,
                    threshold = 0.40f,
                    minSilenceDuration = 0.50f,
                    minSpeechDuration = 0.15f,
                    windowSize = VAD_WINDOW_SIZE,
                    maxSpeechDuration = 8.0f
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 1,
                provider = "cpu",
                debug = false
            )
            vad = Vad(assetManager = null, config = vadConfig)

            val kwsConfig = KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = encoderFile.absolutePath,
                        decoder = decoderFile.absolutePath,
                        joiner = joinerFile.absolutePath
                    ),
                    tokens = tokensFile.absolutePath,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu",
                    modelType = ""
                ),
                maxActivePaths = 4,
                keywordsFile = keywordsFile.absolutePath,
                keywordsScore = 1.65f,
                keywordsThreshold = 0.25f,
                numTrailingBlanks = 1
            )
            val spotter = KeywordSpotter(assetManager = null, config = kwsConfig)
            keywordSpotter = spotter
            kwsStream = spotter.createStream()

            val speakerConfig = SpeakerEmbeddingExtractorConfig(
                model = speakerModel.absolutePath,
                numThreads = 2,
                debug = false,
                provider = "cpu"
            )
            speakerExtractor = SpeakerEmbeddingExtractor(assetManager = null, config = speakerConfig)

            isInitialized = true
            statusMessage = "Offline VAD + KWS + WeSpeaker ready"
            Log.i(TAG, "SherpaVoiceEngine initialized (keywords=${keywordsText.lines().count { it.isNotBlank() }})")
            true
        } catch (t: Throwable) {
            statusMessage = "Engine init error: ${t.message}"
            Log.e(TAG, statusMessage, t)
            isInitialized = false
            false
        }
    }

    /**
     * Hot-reloads the open-vocabulary KWS keywords file when the user adds/removes custom wake words.
     */
    fun reloadKeywords(
        customStartPhrases: List<String>,
        customStopPhrases: List<String>,
        customScreenPhrases: List<String>
    ): Boolean = synchronized(lock) {
        lastCustomStart = customStartPhrases
        lastCustomStop = customStopPhrases
        lastCustomScreen = customScreenPhrases
        if (!isInitialized) return false
        return try {
            val kwsDir = File(context.filesDir, "models/kws")
            val encoderFile = findFirstExisting(
                kwsDir,
                "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                "encoder-epoch-12-avg-2-chunk-16-left-64.onnx"
            ) ?: return false
            val decoderFile = findFirstExisting(
                kwsDir,
                "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
                "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx"
            ) ?: return false
            val joinerFile = findFirstExisting(
                kwsDir,
                "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                "joiner-epoch-12-avg-2-chunk-16-left-64.onnx"
            ) ?: return false
            val tokensFile = File(kwsDir, "tokens.txt")
            if (!tokensFile.exists()) return false

            val tokenRanks = BpeKeywordTokenizer.parseTokenRanks(tokensFile.readText(Charsets.UTF_8))
            val rules = VoiceCommandClassifier.buildCombinedRules(
                customStartPhrases = customStartPhrases,
                customStopPhrases = customStopPhrases,
                customScreenPhrases = customScreenPhrases
            )
            val keywordsText = BpeKeywordTokenizer.generateKeywordsFile(tokenRanks, rules)
            val keywordsFile = File(kwsDir, "echoflow_keywords.txt")
            keywordsFile.writeText(keywordsText, Charsets.UTF_8)

            runCatching { kwsStream?.release() }
            runCatching { keywordSpotter?.release() }

            val kwsConfig = KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = encoderFile.absolutePath,
                        decoder = decoderFile.absolutePath,
                        joiner = joinerFile.absolutePath
                    ),
                    tokens = tokensFile.absolutePath,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu",
                    modelType = ""
                ),
                maxActivePaths = 4,
                keywordsFile = keywordsFile.absolutePath,
                keywordsScore = 1.65f,
                keywordsThreshold = 0.25f,
                numTrailingBlanks = 1
            )
            val spotter = KeywordSpotter(assetManager = null, config = kwsConfig)
            keywordSpotter = spotter
            kwsStream = spotter.createStream()
            kwsActive = false
            kwsHangoverRemaining = 0
            Log.i(TAG, "Hot-reloaded KWS keywords (${keywordsText.lines().count { it.isNotBlank() }} rules)")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to hot-reload KWS keywords", t)
            false
        }
    }

    /**
     * Runs Stage 1 (Silero VAD) and Stage 2 (Zipformer KWS) on incoming 16 kHz mono float frames.
     * - Maintains a 0.5s rolling pre-roll flushed into KWS on speech onset so "Hey EchoFlow" is never clipped.
     * - Maintains a 1.2s post-speech hangover so Zipformer's chunk lookahead finishes decoding the final word.
     * - Parks KWS completely during extended silence to minimize battery usage.
     */
    fun feedAudioAndSpotCommand(
        samples: FloatArray,
        sampleCount: Int = samples.size
    ): Pair<Boolean, VoiceCommand?> = synchronized(lock) {
        val localVad = vad ?: return false to null
        val localSpotter = keywordSpotter ?: return false to null
        val localStream = kwsStream ?: return false to null

        var speechActive = false
        var offset = 0
        while (offset < sampleCount) {
            val needed = VAD_WINDOW_SIZE - vadAccCount
            val toCopy = minOf(needed, sampleCount - offset)
            System.arraycopy(samples, offset, vadAccumulator, vadAccCount, toCopy)
            vadAccCount += toCopy
            offset += toCopy

            if (vadAccCount == VAD_WINDOW_SIZE) {
                localVad.acceptWaveform(vadAccumulator)
                if (localVad.isSpeechDetected()) {
                    speechActive = true
                }
                while (!localVad.empty()) {
                    localVad.pop()
                }
                vadAccCount = 0
            }
        }

        val isSpeakingNow = speechActive || localVad.isSpeechDetected()

        if (isSpeakingNow) {
            if (!kwsActive) {
                // Transition idle -> active: flush 0.5s pre-roll so leading wake word syllables aren't lost
                val preRoll = snapshotPreRoll()
                if (preRoll.isNotEmpty()) {
                    localStream.acceptWaveform(preRoll, SAMPLE_RATE)
                }
                kwsActive = true
            }
            kwsHangoverRemaining = KWS_HANGOVER_SAMPLES
        } else if (kwsActive) {
            kwsHangoverRemaining -= sampleCount
            if (kwsHangoverRemaining <= 0) {
                // End of speech + hangover window: push short silence tail to flush Zipformer lookahead,
                // decode any final keyword, then reset KWS stream for low-power idle.
                localStream.acceptWaveform(FloatArray(TAIL_PAD_SAMPLES), SAMPLE_RATE)
                val finalMatch = decodeKws(localSpotter, localStream)
                localSpotter.reset(localStream)
                kwsActive = false
                kwsHangoverRemaining = 0
                appendToPreRoll(samples, sampleCount)
                return false to finalMatch
            }
        } else {
            // Pure silence: store in rolling pre-roll only, zero KWS CPU usage
            appendToPreRoll(samples, sampleCount)
            return false to null
        }

        val chunk = if (sampleCount == samples.size) samples else samples.copyOf(sampleCount)
        localStream.acceptWaveform(chunk, SAMPLE_RATE)
        appendToPreRoll(samples, sampleCount)

        val matchedCommand = decodeKws(localSpotter, localStream)
        if (matchedCommand != null) {
            kwsActive = false
            kwsHangoverRemaining = 0
            // Clear pre-roll so the just-matched wake phrase is never re-fed into the next window
            preRollFilled = 0
            preRollWritePos = 0
        }
        return isSpeakingNow to matchedCommand
    }

    private fun decodeKws(spotter: KeywordSpotter, stream: OnlineStream): VoiceCommand? {
        while (spotter.isReady(stream)) {
            spotter.decode(stream)
            val result = spotter.getResult(stream)
            if (result.keyword.isNotBlank()) {
                Log.i(TAG, "KWS spotted raw keyword: '${result.keyword}'")
                val cmd = VoiceCommandClassifier.classify(result.keyword)
                if (cmd != null) {
                    spotter.reset(stream)
                    return cmd
                }
            }
        }
        return null
    }

    private fun appendToPreRoll(samples: FloatArray, count: Int) {
        for (i in 0 until count) {
            preRollRing[preRollWritePos] = samples[i]
            preRollWritePos = (preRollWritePos + 1) % PRE_ROLL_SAMPLES
            if (preRollFilled < PRE_ROLL_SAMPLES) preRollFilled++
        }
    }

    private fun snapshotPreRoll(): FloatArray {
        if (preRollFilled == 0) return FloatArray(0)
        val out = FloatArray(preRollFilled)
        val start = (preRollWritePos - preRollFilled + PRE_ROLL_SAMPLES) % PRE_ROLL_SAMPLES
        for (i in 0 until preRollFilled) {
            out[i] = preRollRing[(start + i) % PRE_ROLL_SAMPLES]
        }
        return out
    }

    /**
     * Stage 3: Extracts L2-normalized WeSpeaker embedding over the FULL ~2.2-2.5s captured utterance.
     */
    fun extractSpeakerEmbedding(utteranceSamples: FloatArray): FloatArray? = synchronized(lock) {
        val extractor = speakerExtractor ?: return null
        if (utteranceSamples.size < MIN_SPEAKER_SAMPLES) return null

        val stream = extractor.createStream()
        return try {
            stream.acceptWaveform(utteranceSamples, SAMPLE_RATE)
            stream.inputFinished()
            if (!extractor.isReady(stream)) {
                null
            } else {
                val raw = extractor.compute(stream)
                VoiceprintMatcher.l2Normalize(raw)
            }
        } finally {
            stream.release()
        }
    }

    fun resetVadAndKws() = synchronized(lock) {
        vadAccCount = 0
        kwsActive = false
        kwsHangoverRemaining = 0
        preRollWritePos = 0
        preRollFilled = 0
        runCatching { vad?.reset() }
        val spotter = keywordSpotter
        val stream = kwsStream
        if (spotter != null && stream != null) {
            runCatching { spotter.reset(stream) }
        }
    }

    fun release() = synchronized(lock) {
        runCatching { kwsStream?.release() }
        runCatching { keywordSpotter?.release() }
        runCatching { vad?.release() }
        runCatching { speakerExtractor?.release() }
        kwsStream = null
        keywordSpotter = null
        vad = null
        speakerExtractor = null
        isInitialized = false
    }

    private fun extractModelsToInternalStorage(): File {
        val targetRoot = File(context.filesDir, "models")
        val stampFile = File(targetRoot, ".extracted_v1")
        if (stampFile.exists() && File(targetRoot, "vad/silero_vad.onnx").exists()) {
            return targetRoot
        }
        copyAssetTree(context.assets, "models", targetRoot)
        stampFile.parentFile?.mkdirs()
        stampFile.writeText("v1")
        return targetRoot
    }

    private fun copyAssetTree(assets: AssetManager, assetPath: String, destDir: File) {
        val children = assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            destDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            }
        } else {
            destDir.mkdirs()
            for (child in children) {
                copyAssetTree(assets, "$assetPath/$child", File(destDir, child))
            }
        }
    }

    private fun findFirstExisting(dir: File, vararg names: String): File? {
        for (name in names) {
            val file = File(dir, name)
            if (file.exists() && file.length() > 0L) return file
        }
        return null
    }

    companion object {
        private const val TAG = "EchoFlowVoice"
        const val SAMPLE_RATE = 16_000
        const val VAD_WINDOW_SIZE = 512
        const val PRE_ROLL_SAMPLES = 8_000         // 0.50s pre-roll
        const val KWS_HANGOVER_SAMPLES = 19_200    // 1.20s post-speech hangover
        const val TAIL_PAD_SAMPLES = 6_400         // 0.40s zero tail pad for Zipformer lookahead
        // At least 0.6s of audio required for a meaningful speaker embedding
        const val MIN_SPEAKER_SAMPLES = 9_600
        // ~2.4 seconds full utterance window (0.8s pre-roll + command body) for low EER verification
        const val FULL_UTTERANCE_SAMPLES = 38_400
    }
}
