package com.kshitijai.echoflow.audio

import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Lock-free single-producer / multi-consumer circular PCM ring buffer (16 kHz mono 16-bit PCM).
 * Enables one shared AudioRecord to simultaneously feed:
 *  1) MediaCodec/MediaMuxer AAC-LC .m4a recording
 *  2) sherpa-onnx VAD + KWS + Speaker Verification (including mid-recording "EchoFlow, stop")
 * Plus instant pre-roll and full-utterance snapshots for WeSpeaker verification.
 */
class PcmRingBuffer(
    capacityPowerOfTwo: Int = DEFAULT_CAPACITY
) {
    init {
        require(capacityPowerOfTwo > 0 && (capacityPowerOfTwo and (capacityPowerOfTwo - 1)) == 0) {
            "PcmRingBuffer capacity must be a positive power of two"
        }
    }

    val capacity: Int = capacityPowerOfTwo
    private val mask: Int = capacity - 1
    private val buffer = ShortArray(capacity)
    private val writePosition = AtomicLong(0L)

    fun totalWrittenSamples(): Long = writePosition.get()

    /**
     * Single-producer write path. Copies [count] samples from [source] starting at [offset].
     */
    fun write(source: ShortArray, offset: Int = 0, count: Int = source.size - offset) {
        if (count <= 0) return
        val startPos = writePosition.get()
        var remaining = count
        var srcIdx = offset
        var pos = startPos
        while (remaining > 0) {
            val ringIdx = (pos and mask.toLong()).toInt()
            val contiguous = min(remaining, capacity - ringIdx)
            System.arraycopy(source, srcIdx, buffer, ringIdx, contiguous)
            pos += contiguous
            srcIdx += contiguous
            remaining -= contiguous
        }
        writePosition.lazySet(startPos + count)
    }

    /**
     * Creates an independent consumer starting at the current write position
     * (or rewound by [preRollSamples] to preserve leading audio).
     */
    fun createConsumer(preRollSamples: Int = 0): Consumer {
        val currentWrite = writePosition.get()
        val earliestAvailable = maxOf(0L, currentWrite - capacity)
        val initialRead = maxOf(earliestAvailable, currentWrite - preRollSamples.coerceAtLeast(0))
        return Consumer(initialRead)
    }

    /**
     * Copies the most recent [sampleCount] PCM samples normalized to [-1.0, 1.0] FloatArray.
     * Used to feed the full ~2.4s utterance (including ~0.8s pre-roll) into WeSpeaker.
     */
    fun snapshotLastFloatSamples(sampleCount: Int): FloatArray {
        val wPos = writePosition.get()
        val available = min(wPos, capacity.toLong()).toInt()
        val count = min(sampleCount.coerceAtLeast(0), available)
        if (count == 0) return FloatArray(0)

        val out = FloatArray(count)
        var startPos = wPos - count
        var outIdx = 0
        var remaining = count
        while (remaining > 0) {
            val ringIdx = (startPos and mask.toLong()).toInt()
            val contiguous = min(remaining, capacity - ringIdx)
            for (i in 0 until contiguous) {
                out[outIdx + i] = buffer[ringIdx + i] / 32768.0f
            }
            startPos += contiguous
            outIdx += contiguous
            remaining -= contiguous
        }
        return out
    }

    inner class Consumer internal constructor(initialReadPos: Long) {
        private var readPos: Long = initialReadPos

        fun available(): Int {
            val wPos = writePosition.get()
            val lag = wPos - readPos
            if (lag <= 0L) return 0
            return min(lag, capacity.toLong()).toInt()
        }

        fun read(dest: ShortArray, maxSamples: Int = dest.size): Int {
            val wPos = writePosition.get()
            val earliest = wPos - capacity
            if (readPos < earliest) {
                // Consumer fell behind full ring capacity; skip cleanly to newest window
                readPos = earliest
            }
            val avail = (wPos - readPos).toInt()
            if (avail <= 0) return 0

            val toRead = min(avail, min(maxSamples, dest.size))
            var remaining = toRead
            var destIdx = 0
            var pos = readPos
            while (remaining > 0) {
                val ringIdx = (pos and mask.toLong()).toInt()
                val contiguous = min(remaining, capacity - ringIdx)
                System.arraycopy(buffer, ringIdx, dest, destIdx, contiguous)
                pos += contiguous
                destIdx += contiguous
                remaining -= contiguous
            }
            readPos = pos
            return toRead
        }

        fun readAsFloat(dest: FloatArray, maxSamples: Int = dest.size): Int {
            val temp = ShortArray(min(maxSamples, dest.size))
            val readCount = read(temp, temp.size)
            for (i in 0 until readCount) {
                dest[i] = temp[i] / 32768.0f
            }
            return readCount
        }
    }

    companion object {
        // 262,144 samples at 16 kHz = 16.384 seconds of mono PCM ring storage
        const val DEFAULT_CAPACITY = 1 shl 18
        const val SAMPLE_RATE_HZ = 16_000
    }
}
