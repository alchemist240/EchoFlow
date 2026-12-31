package com.kshitijai.echoflow.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * Guided voiceprint enrollment and live "Test My Voice" recorder.
 * Captures clean 2.6-second 16 kHz mono PCM utterances and extracts WeSpeaker embeddings.
 */
class VoiceEnrollmentController(
    private val voiceEngine: SherpaVoiceEngine
) {
    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    private val _liveRmsLevel = MutableStateFlow(0f)
    val liveRmsLevel: StateFlow<Float> = _liveRmsLevel.asStateFlow()

    @SuppressLint("MissingPermission")
    suspend fun recordUtteranceEmbedding(durationMs: Long = 2600L): Result<FloatArray> =
        withContext(Dispatchers.IO) {
            if (_isCapturing.value) {
                return@withContext Result.failure(IllegalStateException("Already capturing a voice sample"))
            }
            if (!voiceEngine.isInitialized && !voiceEngine.initialize()) {
                return@withContext Result.failure(IllegalStateException(voiceEngine.statusMessage))
            }

            _isCapturing.value = true
            _liveRmsLevel.value = 0f
            val totalSamples = ((SherpaVoiceEngine.SAMPLE_RATE * durationMs) / 1000L).toInt()
            val captured = FloatArray(totalSamples)

            val minBuf = AudioRecord.getMinBufferSize(
                SherpaVoiceEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SherpaVoiceEngine.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                _isCapturing.value = false
                return@withContext Result.failure(IllegalStateException("Microphone unavailable (AudioRecord init failed)"))
            }

            return@withContext try {
                audioRecord.startRecording()
                val shortBuf = ShortArray(512)
                var written = 0
                while (written < totalSamples) {
                    val toRead = minOf(shortBuf.size, totalSamples - written)
                    val read = audioRecord.read(shortBuf, 0, toRead)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val normalized = shortBuf[i] / 32768.0f
                            captured[written + i] = normalized
                            sumSq += normalized * normalized
                        }
                        val rms = sqrt(sumSq / read).toFloat()
                        _liveRmsLevel.value = (rms * 5f).coerceIn(0f, 1f)
                        written += read
                    } else if (read < 0) {
                        break
                    }
                }
                audioRecord.stop()

                val embedding = voiceEngine.extractSpeakerEmbedding(captured)
                    ?: return@withContext Result.failure(IllegalStateException("Could not compute voiceprint embedding; speak clearly and retry"))
                Result.success(embedding)
            } catch (t: Throwable) {
                Result.failure(t)
            } finally {
                runCatching { audioRecord.release() }
                _liveRmsLevel.value = 0f
                _isCapturing.value = false
            }
        }

    companion object {
        val ENROLLMENT_PROMPTS = listOf(
            "Hey EchoFlow, start recording",
            "EchoFlow, capture my screen",
            "Hey EchoFlow, stop recording",
            "EchoFlow, analyze my screen",
            "Hey EchoFlow, start record",
            "EchoFlow, stop"
        )
    }
}
