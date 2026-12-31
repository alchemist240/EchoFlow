package com.kshitijai.echoflow.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.kshitijai.echoflow.data.api.CaptureValidators
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Encodes 16 kHz mono 16-bit PCM consumed from [PcmRingBuffer] into standard AAC-LC .m4a (audio/mp4)
 * using Android MediaCodec + MediaMuxer. Automatically splits cleanly at <= 24 MB so EchoLog's
 * 25 MB upload limit is never exceeded even on long lectures or appointments.
 */
class AacM4aRecorder(
    private val outputDir: File,
    private val ringBuffer: PcmRingBuffer,
    private val onSegmentReady: (file: File, durationSeconds: Int) -> Unit,
    private val onDurationTick: (totalSeconds: Int) -> Unit,
    private val onError: (Throwable) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        outputDir.mkdirs()
        // Include ~0.5s pre-roll so the beginning of speech after trigger is crisp
        val consumer = ringBuffer.createConsumer(preRollSamples = SAMPLE_RATE / 2)

        workerThread = Thread({
            try {
                encodeLoop(consumer)
            } catch (t: Throwable) {
                onError(t)
            } finally {
                running.set(false)
            }
        }, "EchoFlow-AacEncoder").apply { start() }
    }

    fun stopAndAwait() {
        running.set(false)
        try {
            workerThread?.join(4_000L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        workerThread = null
    }

    val isRecording: Boolean
        get() = running.get()

    private fun encodeLoop(consumer: PcmRingBuffer.Consumer) {
        val pcmChunk = ShortArray(SAMPLES_PER_CHUNK)
        var segmentIndex = 1
        var sessionStartMs = System.currentTimeMillis()
        var lastTickSec = -1

        var activeSession = openSegment(segmentIndex)
        var totalSamplesInSegment = 0L
        var estimatedMuxedBytes = 0L

        try {
            while (running.get()) {
                val read = consumer.read(pcmChunk, pcmChunk.size)
                if (read <= 0) {
                    Thread.sleep(15L)
                    continue
                }

                val ptsUs = (totalSamplesInSegment * 1_000_000L) / SAMPLE_RATE
                val pcmBytes = shortsToLittleEndianBytes(pcmChunk, read)
                queuePcmInput(activeSession.codec, pcmBytes, ptsUs, endOfStream = false)
                estimatedMuxedBytes += drainEncoder(activeSession, endOfStream = false)
                totalSamplesInSegment += read

                val elapsedSec = ((System.currentTimeMillis() - sessionStartMs) / 1000L).toInt()
                if (elapsedSec != lastTickSec) {
                    lastTickSec = elapsedSec
                    onDurationTick(elapsedSec)
                }

                // Auto-split cleanly before EchoLog's 25 MB limit
                if (estimatedMuxedBytes >= CaptureValidators.SAFE_SEGMENT_AUDIO_BYTES) {
                    val segDurationSec = maxOf(1, (totalSamplesInSegment / SAMPLE_RATE).toInt())
                    val completedFile = closeSegment(activeSession, totalSamplesInSegment)
                    if (completedFile != null) {
                        onSegmentReady(completedFile, segDurationSec)
                    }
                    segmentIndex++
                    totalSamplesInSegment = 0L
                    estimatedMuxedBytes = 0L
                    activeSession = openSegment(segmentIndex)
                }
            }

            // Drain any remaining samples already buffered when stop was requested
            var tailRead = consumer.read(pcmChunk, pcmChunk.size)
            while (tailRead > 0) {
                val ptsUs = (totalSamplesInSegment * 1_000_000L) / SAMPLE_RATE
                queuePcmInput(activeSession.codec, shortsToLittleEndianBytes(pcmChunk, tailRead), ptsUs, endOfStream = false)
                drainEncoder(activeSession, endOfStream = false)
                totalSamplesInSegment += tailRead
                tailRead = consumer.read(pcmChunk, pcmChunk.size)
            }

            val finalDurationSec = maxOf(1, (totalSamplesInSegment / SAMPLE_RATE).toInt())
            val completedFile = closeSegment(activeSession, totalSamplesInSegment)
            if (completedFile != null && totalSamplesInSegment > 0L) {
                onSegmentReady(completedFile, finalDurationSec)
            }
        } catch (t: Throwable) {
            runCatching { closeSegment(activeSession, totalSamplesInSegment) }
            throw t
        }
    }

    private data class SegmentSession(
        val file: File,
        val codec: MediaCodec,
        val muxer: MediaMuxer,
        var trackIndex: Int = -1,
        var muxerStarted: Boolean = false
    )

    private fun openSegment(index: Int): SegmentSession {
        val file = File(outputDir, "echoflow_${System.currentTimeMillis()}_p$index.m4a")
        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            SAMPLE_RATE,
            CHANNEL_COUNT
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE_BPS)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, SAMPLES_PER_CHUNK * 4)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        return SegmentSession(file = file, codec = codec, muxer = muxer)
    }

    private fun closeSegment(session: SegmentSession, totalSamples: Long): File? {
        val eosPtsUs = (totalSamples * 1_000_000L) / SAMPLE_RATE
        runCatching {
            queuePcmInput(session.codec, ByteArray(0), eosPtsUs, endOfStream = true)
            drainEncoder(session, endOfStream = true)
        }
        runCatching { session.codec.stop() }
        runCatching { session.codec.release() }
        if (session.muxerStarted) {
            runCatching { session.muxer.stop() }
        }
        runCatching { session.muxer.release() }

        return if (session.file.exists() && session.file.length() > 0L) {
            session.file
        } else {
            session.file.delete()
            null
        }
    }

    private fun queuePcmInput(
        codec: MediaCodec,
        bytes: ByteArray,
        ptsUs: Long,
        endOfStream: Boolean
    ) {
        var offset = 0
        do {
            val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inputIndex >= 0) {
                val inputBuffer = codec.getInputBuffer(inputIndex) ?: return
                inputBuffer.clear()
                if (endOfStream && offset >= bytes.size) {
                    codec.queueInputBuffer(
                        inputIndex,
                        0,
                        0,
                        ptsUs,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                    return
                }
                val chunk = minOf(bytes.size - offset, inputBuffer.remaining())
                if (chunk > 0) {
                    inputBuffer.put(bytes, offset, chunk)
                    offset += chunk
                }
                val flags = if (endOfStream && offset >= bytes.size) {
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                } else {
                    0
                }
                codec.queueInputBuffer(inputIndex, 0, chunk, ptsUs, flags)
            }
        } while (offset < bytes.size || (endOfStream && inputIndex < 0))
    }

    private fun drainEncoder(session: SegmentSession, endOfStream: Boolean): Long {
        val bufferInfo = MediaCodec.BufferInfo()
        var writtenBytes = 0L

        while (true) {
            val outputIndex = session.codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) TIMEOUT_US else 0L)
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!session.muxerStarted) {
                        session.trackIndex = session.muxer.addTrack(session.codec.outputFormat)
                        session.muxer.start()
                        session.muxerStarted = true
                    }
                }
                outputIndex >= 0 -> {
                    val encodedData = session.codec.getOutputBuffer(outputIndex)
                    if (encodedData != null) {
                        val isCodecConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isCodecConfig && bufferInfo.size > 0 && session.muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            session.muxer.writeSampleData(session.trackIndex, encodedData, bufferInfo)
                            writtenBytes += bufferInfo.size
                        }
                    }
                    session.codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
        return writtenBytes
    }

    private fun shortsToLittleEndianBytes(samples: ShortArray, count: Int): ByteArray {
        val bytes = ByteArray(count * 2)
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until count) {
            bb.putShort(samples[i])
        }
        return bytes
    }

    companion object {
        private const val SAMPLE_RATE = PcmRingBuffer.SAMPLE_RATE_HZ
        private const val CHANNEL_COUNT = 1
        private const val BIT_RATE_BPS = 64_000
        private const val SAMPLES_PER_CHUNK = 1024
        private const val TIMEOUT_US = 10_000L
    }
}
