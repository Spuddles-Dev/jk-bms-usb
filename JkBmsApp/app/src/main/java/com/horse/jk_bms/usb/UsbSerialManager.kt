package com.horse.jk_bms.usb

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.horse.jk_bms.protocol.BmsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class UsbDeviceInfo(
    val device: UsbDevice,
    val port: UsbSerialPort,
    val driver: UsbSerialDriver,
) {
    val key: String get() = "${device.deviceName}:${port.portNumber}"
}

@Singleton
class UsbSerialManager @Inject constructor(
    private val usbManager: UsbManager,
    private val permissions: UsbPermissionManager,
) : SerialTransport {
    private var connection: UsbDeviceConnection? = null
    private var port: UsbSerialPort? = null

    override fun listSerialDevices(): List<UsbDeviceInfo> =
        UsbSerialProber.getDefaultProber().findAllDrivers(usbManager).flatMap { driver ->
            driver.ports.map { UsbDeviceInfo(driver.device, it, driver) }
        }

    override fun hasPermission(info: UsbDeviceInfo): Boolean = usbManager.hasPermission(info.device)

    override suspend fun requestPermission(info: UsbDeviceInfo) = permissions.awaitPermission(info.device)

    override fun serialNumber(info: UsbDeviceInfo): String? = try {
        if (hasPermission(info)) info.device.serialNumber?.takeIf { it.isNotBlank() } else null
    } catch (_: Exception) {
        null
    }

    override suspend fun open(info: UsbDeviceInfo) {
        try {
            withContext(Dispatchers.IO) {
                check(port == null) { "USB port already open" }
                val acquired = usbManager.openDevice(info.device) ?: throw IOException("Failed to open USB device")
                try {
                    info.port.open(acquired)
                    info.port.setParameters(
                        BmsConstants.BAUD_RATE, UsbSerialPort.DATABITS_8,
                        UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE,
                    )
                    info.port.setDTR(true)
                    info.port.setRTS(true)
                    currentCoroutineContext().ensureActive()
                    connection = acquired
                    port = info.port
                } catch (error: Throwable) {
                    try { info.port.close() } catch (_: Exception) { }
                    try { acquired.close() } catch (_: Exception) { }
                    throw error
                }
            }
        } catch (error: Throwable) {
            withContext(NonCancellable) { close() }
            throw error
        }
    }

    override suspend fun close(): Unit = withContext(Dispatchers.IO) {
        val previousPort = port
        val previousConnection = connection
        port = null
        connection = null
        try { previousPort?.close() } catch (_: Exception) { }
        try { previousConnection?.close() } catch (_: Exception) { }
    }

    override suspend fun write(frame: ByteArray, timeoutMs: Int) = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val activePort = port ?: throw IOException("Not connected")
        activePort.write(frame, timeoutMs)
    }

    override suspend fun read(timeoutMs: Int): ByteArray = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val activePort = port ?: throw IOException("Not connected")
        val chunk = ByteArray(BmsConstants.FRAME_SIZE * 2)
        val count = activePort.read(chunk, timeoutMs)
        chunk.copyOf(count)
    }
}
