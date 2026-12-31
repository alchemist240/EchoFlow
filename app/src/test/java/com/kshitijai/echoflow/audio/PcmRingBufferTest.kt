package com.kshitijai.echoflow.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmRingBufferTest {

    @Test
    fun dualConsumersReceiveIdenticalAudioFanOut() {
        val ring = PcmRingBuffer(capacityPowerOfTwo = 1024)
        val encoderConsumer = ring.createConsumer()
        val kwsConsumer = ring.createConsumer()

        val chunk1 = ShortArray(300) { (it * 10).toShort() }
        val chunk2 = ShortArray(400) { ((it + 300) * 10).toShort() }
        ring.write(chunk1)
        ring.write(chunk2)

        val out1 = ShortArray(700)
        val out2 = ShortArray(700)
        assertEquals(700, encoderConsumer.read(out1))
        assertEquals(700, kwsConsumer.read(out2))
        assertArrayEquals(out1, out2)
        assertEquals(0, encoderConsumer.available())
        assertEquals(0, kwsConsumer.available())
    }

    @Test
    fun wrapAroundPreservesOrderedSamples() {
        val ring = PcmRingBuffer(capacityPowerOfTwo = 64)
        val consumer = ring.createConsumer()

        val first = ShortArray(50) { (it + 1).toShort() }
        ring.write(first)
        val drainFirst = ShortArray(50)
        assertEquals(50, consumer.read(drainFirst))
        assertArrayEquals(first, drainFirst)

        // Write 40 samples crossing the 64-sample ring boundary
        val second = ShortArray(40) { (100 + it).toShort() }
        ring.write(second)
        val drainSecond = ShortArray(40)
        assertEquals(40, consumer.read(drainSecond))
        assertArrayEquals(second, drainSecond)
    }

    @Test
    fun snapshotLastFloatSamplesReturnsNormalizedPreRollAndUtterance() {
        val ring = PcmRingBuffer(capacityPowerOfTwo = 128)
        val data = ShortArray(100) { i ->
            if (i < 50) 16384 else (-16384).toShort()
        }
        ring.write(data)

        val snapshot = ring.snapshotLastFloatSamples(60)
        assertEquals(60, snapshot.size)
        // First 10 samples of snapshot come from indices 40..49 (+0.5f)
        for (i in 0 until 10) {
            assertEquals(0.5f, snapshot[i], 0.001f)
        }
        // Remaining 50 samples come from indices 50..99 (-0.5f)
        for (i in 10 until 60) {
            assertEquals(-0.5f, snapshot[i], 0.001f)
        }
    }

    @Test
    fun laggingConsumerRecoversCleanlyWithoutCrashing() {
        val ring = PcmRingBuffer(capacityPowerOfTwo = 32)
        val slowConsumer = ring.createConsumer()

        val burst = ShortArray(100) { it.toShort() }
        ring.write(burst)

        val out = ShortArray(32)
        val read = slowConsumer.read(out)
        assertEquals(32, read)
        // Should recover to newest 32 samples (68..99)
        assertEquals(68.toShort(), out[0])
        assertEquals(99.toShort(), out[31])
    }
}
