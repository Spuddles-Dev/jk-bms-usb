package com.horse.jk_bms.usb

interface SerialTransport {
    fun listSerialDevices(): List<UsbDeviceInfo>
    fun hasPermission(info: UsbDeviceInfo): Boolean
    suspend fun requestPermission(info: UsbDeviceInfo)
    fun serialNumber(info: UsbDeviceInfo): String?
    suspend fun open(info: UsbDeviceInfo)
    suspend fun close()
    suspend fun write(frame: ByteArray, timeoutMs: Int)
    suspend fun read(timeoutMs: Int): ByteArray
}
