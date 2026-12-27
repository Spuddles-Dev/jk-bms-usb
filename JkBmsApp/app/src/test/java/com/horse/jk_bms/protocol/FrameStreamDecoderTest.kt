package com.horse.jk_bms.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameStreamDecoderTest {
    @Test
    fun testFragmentedHeaderAndFrame() {
        val decoder = FrameStreamDecoder()
        val frame = FrameEncoder.buildQuery(FrameCode.RUNTIME_DATA, 7)
        for (byte in frame.dropLast(1)) {
            decoder.append(byteArrayOf(byte))
            assertNull(decoder.poll())
        }
        decoder.append(byteArrayOf(frame.last()))
        assertEquals(7, decoder.poll()!!.counter)
        assertNull(decoder.poll())
    }

    @Test
    fun testNoiseAndCorruptionBeforeValidFrame() {
        val decoder = FrameStreamDecoder()
        val corrupt = FrameEncoder.buildQuery(FrameCode.CONFIG_READ, 3).apply { this[299] = 0 }
        decoder.append(byteArrayOf(1, 0x55, 2) + corrupt + FrameEncoder.buildQuery(FrameCode.RUNTIME_DATA, 9))
        assertEquals(9, decoder.poll()!!.counter)
        assertNull(decoder.poll())
    }

    @Test
    fun testBackToBackFramesPreserved() {
        val decoder = FrameStreamDecoder()
        decoder.append(FrameEncoder.buildQuery(FrameCode.CONFIG_READ, 1) + FrameEncoder.buildQuery(FrameCode.DEVICE_INFO, 2))
        assertEquals(FrameCode.CONFIG_READ, decoder.poll()!!.frameCode)
        assertEquals(FrameCode.DEVICE_INFO, decoder.poll()!!.frameCode)
        assertNull(decoder.poll())
    }

    @Test
    fun testBoundedMemoryAndRecoveryAfterLargeNoise() {
        val decoder = FrameStreamDecoder()
        decoder.append(ByteArray(100_000))
        assertTrue(decoder.bufferedBytes <= BmsConstants.FRAME_SIZE * 4)
        assertNull(decoder.poll())
        decoder.append(FrameEncoder.buildQuery(FrameCode.RUNTIME_DATA, 1))
        assertNotNull(decoder.poll())
    }
}
