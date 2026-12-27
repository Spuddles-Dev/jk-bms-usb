package com.horse.jk_bms.protocol

import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.protocol.BmsConstants.COUNTER_OFFSET
import com.horse.jk_bms.protocol.BmsConstants.DATA_OFFSET
import com.horse.jk_bms.protocol.BmsConstants.DATA_SIZE
import com.horse.jk_bms.protocol.BmsConstants.FRAME_CODE_OFFSET
import com.horse.jk_bms.protocol.BmsConstants.FRAME_SIZE
import com.horse.jk_bms.protocol.BmsConstants.HEADER_MAGIC
import com.horse.jk_bms.protocol.BmsConstants.HEADER_SIZE

object FrameEncoder {

    fun buildQuery(frameCode: FrameCode, counter: Int): ByteArray {
        val frame = ByteArray(FRAME_SIZE)
        System.arraycopy(HEADER_MAGIC, 0, frame, 0, HEADER_SIZE)
        frame[FRAME_CODE_OFFSET] = frameCode.code
        frame[COUNTER_OFFSET] = (counter and 0xFF).toByte()
        Checksum.writeChecksum(frame)
        return frame
    }

    fun buildConfigWrite(config: BmsConfig, counter: Int): ByteArray {
        ConfigFieldValidator.requireValid(config)
        val data = ByteArray(DATA_SIZE)
        ConfigSchema.fields.forEach { it.write(data, config) }
        FieldEncoder.writeBitmap(data, 276, config.switchStatus)

        val frame = ByteArray(FRAME_SIZE)
        System.arraycopy(HEADER_MAGIC, 0, frame, 0, HEADER_SIZE)
        frame[FRAME_CODE_OFFSET] = FrameCode.CONFIG_WRITE.code
        frame[COUNTER_OFFSET] = (counter and 0xFF).toByte()
        System.arraycopy(data, 0, frame, DATA_OFFSET, DATA_SIZE)
        Checksum.writeChecksum(frame)
        return frame
    }
}
