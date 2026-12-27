package com.horse.jk_bms.connection

import android.hardware.usb.UsbDevice
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.horse.jk_bms.protocol.Checksum
import com.horse.jk_bms.protocol.validConfig
import com.horse.jk_bms.protocol.FrameCode
import com.horse.jk_bms.protocol.FrameEncoder
import com.horse.jk_bms.usb.SerialTransport
import com.horse.jk_bms.usb.UsbDeviceInfo
import com.horse.jk_bms.usb.UsbEvent
import com.horse.jk_bms.usb.UsbEvents
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import java.io.IOException

fun device(name: String = "usb-a", portNumber: Int = 0): UsbDeviceInfo {
    val usb = mockk<UsbDevice>()
    every { usb.deviceName } returns name
    every { usb.vendorId } returns 1
    every { usb.productId } returns 2
    val port = mockk<UsbSerialPort>()
    every { port.portNumber } returns portNumber
    return UsbDeviceInfo(usb, port, mockk<UsbSerialDriver>())
}

class FakeUsbEvents : UsbEvents {
    val channel = Channel<UsbEvent>(Channel.UNLIMITED)
    override val events = channel.receiveAsFlow()
}

open class FakeTransport : SerialTransport {
    var devices = listOf(device())
    var permission = true
    var permissionGate: CompletableDeferred<Unit>? = null
    var permissionError: Exception? = null
    var openError: Exception? = null
    var permissionRequests = 0
    var serial: String? = "adapter-serial"
    val opened = mutableListOf<String>()
    var closes = 0
    var closedDuringRead = false
    var reading = false
    var openedNow = false
    var readDelay = 10L
    var blockingCode: FrameCode? = null
    var failCodes = emptySet<FrameCode>()
    val writes = mutableListOf<ByteArray>()
    var configPayload = FrameEncoder.buildConfigWrite(validConfig(), 0).copyOfRange(6, 299).also {
        it[290] = it[281]
        it[291] = it[282]
        it.fill(0, 281, 290)
    }
    var applyWrites = true
    var ackCode = FrameCode.CONFIG_WRITE
    var corruptAck = false
    var failReadback = false
    private var pending: ByteArray? = null
    var inFlight = 0
    var logCount = 0
    var maxInFlight = 0

    override fun listSerialDevices() = devices
    override fun hasPermission(info: UsbDeviceInfo) = permission
    override suspend fun requestPermission(info: UsbDeviceInfo) {
        permissionRequests++
        permissionError?.let { throw it }
        permissionGate?.await()
        permission = true
    }
    override fun serialNumber(info: UsbDeviceInfo) = serial
    override suspend fun open(info: UsbDeviceInfo) {
        openError?.let { throw it }
        opened += info.key
        openedNow = true
    }
    override suspend fun close() {
        closes++
        if (reading) closedDuringRead = true
        pending = null
        inFlight = 0
        openedNow = false
    }
    override suspend fun write(frame: ByteArray, timeoutMs: Int) {
        check(openedNow)
        writes += frame.copyOf()
        inFlight++
        maxInFlight = maxOf(maxInFlight, inFlight)
        pending = frame
        if (frame[4] == FrameCode.CONFIG_WRITE.code && applyWrites) {
            configPayload = frame.copyOfRange(6, 299).also {
                it[290] = it[281]
                it[291] = it[282]
                it.fill(0, 281, 290)
            }
        }
    }
    override suspend fun read(timeoutMs: Int): ByteArray {
        val request = pending ?: return byteArrayOf()
        val code = FrameCode.fromCode(request[4])!!
        reading = true
        try {
            if (code == blockingCode) withContext(NonCancellable) { delay(100) }
            else delay(readDelay)
            if (code in failCodes || (failReadback && code == FrameCode.CONFIG_READ &&
                    writes.any { it[4] == FrameCode.CONFIG_WRITE.code })) throw IOException("Read failed")
            return FrameEncoder.buildQuery(if (code == FrameCode.CONFIG_WRITE) ackCode else code, request[5].toInt()).also {
                if (code == FrameCode.CONFIG_READ) configPayload.copyInto(it, 6)
                if (code == FrameCode.SYSTEM_LOG) it[6] = logCount.toByte()
                Checksum.writeChecksum(it)
                if (code == FrameCode.CONFIG_WRITE && corruptAck) it[299] = (it[299].toInt() xor 1).toByte()
            }
        } finally {
            reading = false
            pending = null
            inFlight--
        }
    }
}
