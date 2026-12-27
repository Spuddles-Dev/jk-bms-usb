package com.horse.jk_bms.connection

import com.horse.jk_bms.protocol.BmsConstants
import com.horse.jk_bms.protocol.FrameCode
import com.horse.jk_bms.protocol.FrameStreamDecoder
import com.horse.jk_bms.protocol.RawFrame
import com.horse.jk_bms.usb.SerialTransport
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.IOException

class FramedExchange(
    private val transport: SerialTransport,
    private val now: () -> Long,
) {
    private val decoder = FrameStreamDecoder()

    suspend fun exchange(request: ByteArray, expected: FrameCode): RawFrame {
        while (decoder.poll() != null) Unit
        currentCoroutineContext().ensureActive()
        val deadline = now() + BmsConstants.QUERY_TIMEOUT_MS
        transport.write(request, BmsConstants.QUERY_TIMEOUT_MS.toInt())
        while (true) {
            currentCoroutineContext().ensureActive()
            val remaining = deadline - now()
            if (remaining <= 0) throw IOException("Timeout waiting for ${expected.name}")
            val chunk = transport.read(minOf(100, remaining.toInt()))
            currentCoroutineContext().ensureActive()
            decoder.append(chunk)
            if (now() > deadline) throw IOException("Timeout waiting for ${expected.name}")
            while (true) {
                val frame = decoder.poll() ?: break
                if (frame.frameCode == expected) return frame
            }
            if (chunk.isEmpty()) delay(1)
        }
    }
}
