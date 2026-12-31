package com.kshitijai.echoflow.voice

import android.content.Context
import android.content.res.AssetManager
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

    @Volatile
    var isInitialized: Boolean = false
        private set

    @Volatile
    var statusMessage: String = "Speech models not initialized"
        private set

    fun initialize(): Boolean = synchronized(lock) {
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

            // Generate exact BPE-tokenized keywords file against this model's tokens.txt
            val vocab = BpeKeywordTokenizer.parseVocabFromTokensText(tokensFile.readText(Charsets.UTF_8))
            val keywordsText = BpeKeywordTokenizer.generateKeywordsFile(vocab)
            val keywordsFile = File(kwsDir, "echoflow_keywords.txt")
            keywordsFile.writeText(keywordsText, Charsets.UTF_8)

            val vadConfig = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadModel.absolutePath,
                    threshold = 0.48f,
                    minSilenceDuration = 0.45f,
                    minSpeechDuration = 0.20f,
                    windowSize = VAD_WINDOW_SIZE,
                    maxSpeechDuration = 6.0f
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
                    modelType = "zipformer2"
                ),
                maxActivePaths = 4,
                keywordsFile = keywordsFile.absolutePath,
                keywordsScore = 1.6f,
                keywordsThreshold = 0.24f,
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
            true
        } catch (t: Throwable) {
            statusMessage = "Engine init error: ${t.message}"
            isInitialized = false
            false
        }
    }

    /**
     * Runs Stage 1 (Silero VAD) and Stage 2 (Zipformer KWS) on incoming 16 kHz mono float frames.
     * KWS runs only when Silero VAD reports active speech (plus short hangover) to minimize battery.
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

        if (!speechActive && !localVad.isSpeechDetected()) {
            return false to null
        }

        val chunk = if (sampleCount == samples.size) samples else samples.copyOf(sampleCount)
        localStream.acceptWaveform(chunk, SAMPLE_RATE)

        var matchedCommand: VoiceCommand? = null
        while (localSpotter.isReady(localStream)) {
            localSpotter.decode(localStream)
            val result = localSpotter.getResult(localStream)
            if (result.keyword.isNotBlank()) {
                val cmd = VoiceCommandClassifier.classify(result.keyword)
                if (cmd != null) {
                    matchedCommand = cmd
                    localSpotter.reset(localStream)
                    break
                }
            }
        }
        return true to matchedCommand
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
        const val SAMPLE_RATE = 16_000
        const val VAD_WINDOW_SIZE = 512
        // At least 0.6s of audio required for a meaningful speaker embedding
        const val MIN_SPEAKER_SAMPLES = 9_600
        // ~2.4 seconds full utterance window (0.8s pre-roll + command body) for low EER verification
        const val FULL_UTTERANCE_SAMPLES = 38_400
    }
}
