package com.horse.jk_bms.connection

import com.horse.jk_bms.protocol.FrameCode
import com.horse.jk_bms.protocol.FrameEncoder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.ArrayDeque

@OptIn(ExperimentalCoroutinesApi::class)
class FramedExchangeTest {
    private class Chunks : FakeTransport() {
        val chunks = ArrayDeque<ByteArray>()
        override suspend fun write(frame: ByteArray, timeoutMs: Int) { writes += frame }
        override suspend fun read(timeoutMs: Int): ByteArray {
            delay(5)
            return if (chunks.isEmpty()) byteArrayOf() else chunks.removeFirst()
        }
    }

    @Test
    fun testFragmentedAndUnrelatedResponses() = runTest {
        val transport = Chunks()
        val expected = FrameEncoder.buildQuery(FrameCode.CONFIG_READ, 2)
        transport.chunks.add(FrameEncoder.buildQuery(FrameCode.RUNTIME_DATA, 1) + expected.copyOfRange(0, 2))
        transport.chunks.add(expected.copyOfRange(2, 300))
        val exchange = FramedExchange(transport) { testScheduler.currentTime }
        assertEquals(FrameCode.CONFIG_READ, exchange.exchange(expected, FrameCode.CONFIG_READ).frameCode)
    }

    @Test
    fun testPartialTimeoutThenLateTailRecovers() = runTest {
        val transport = Chunks()
        val old = FrameEncoder.buildQuery(FrameCode.RUNTIME_DATA, 1)
        transport.chunks.add(old.copyOfRange(0, 180))
        val exchange = FramedExchange(transport) { testScheduler.currentTime }
        try {
            exchange.exchange(old, FrameCode.RUNTIME_DATA)
            error("Expected timeout")
        } catch (_: IOException) { }
        val fresh = FrameEncoder.buildQuery(FrameCode.CONFIG_READ, 2)
        transport.chunks.add(old.copyOfRange(180, 300) + fresh)
        assertEquals(2, exchange.exchange(fresh, FrameCode.CONFIG_READ).counter)
    }

    @Test
    fun testBufferedOldFrameIsNotUsedForNewQuery() = runTest {
        val transport = Chunks()
        val first = FrameEncoder.buildQuery(FrameCode.RUNTIME_DATA, 1)
        val old = FrameEncoder.buildQuery(FrameCode.CONFIG_READ, 2)
        transport.chunks.add(first + old)
        val exchange = FramedExchange(transport) { testScheduler.currentTime }
        exchange.exchange(first, FrameCode.RUNTIME_DATA)
        try {
            exchange.exchange(old, FrameCode.CONFIG_READ)
            error("Expected timeout rather than stale buffered response")
        } catch (_: IOException) { }
    }

    @Test
    fun testUnrelatedFramesCannotExtendDeadline() = runTest {
        val transport = object : FakeTransport() {
            override suspend fun write(frame: ByteArray, timeoutMs: Int) { }
            override suspend fun read(timeoutMs: Int): ByteArray {
                delay(5)
                return FrameEncoder.buildQuery(FrameCode.RUNTIME_DATA, 0)
            }
        }
        val exchange = FramedExchange(transport) { testScheduler.currentTime }
        try {
            exchange.exchange(FrameEncoder.buildQuery(FrameCode.CONFIG_READ, 1), FrameCode.CONFIG_READ)
            error("Expected timeout")
        } catch (_: IOException) { }
        assertTrue(testScheduler.currentTime <= 355)
    }
}
