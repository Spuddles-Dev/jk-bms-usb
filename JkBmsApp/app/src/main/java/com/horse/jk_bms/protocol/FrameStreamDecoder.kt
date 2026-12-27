package com.horse.jk_bms.protocol

class FrameStreamDecoder {
    private val bytes = ByteArray(BmsConstants.FRAME_SIZE * 4)
    var bufferedBytes: Int = 0
        private set

    fun append(chunk: ByteArray) {
        for (byte in chunk) {
            if (bufferedBytes == bytes.size) discard(1)
            bytes[bufferedBytes++] = byte
        }
    }

    fun poll(): RawFrame? {
        val found = FrameDecoder.findFrameInBuffer(bytes.copyOf(bufferedBytes))
        if (found != null) {
            discard(found.second)
            return found.first
        }
        if (bufferedBytes >= BmsConstants.FRAME_SIZE) {
            discard(bufferedBytes - BmsConstants.FRAME_SIZE + 1)
        }
        return null
    }

    private fun discard(count: Int) {
        bytes.copyInto(bytes, 0, count, bufferedBytes)
        bufferedBytes -= count
    }
}
