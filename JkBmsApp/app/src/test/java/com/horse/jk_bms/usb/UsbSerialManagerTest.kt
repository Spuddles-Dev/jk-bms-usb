package com.horse.jk_bms.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import com.horse.jk_bms.connection.device
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.Runs
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UsbSerialManagerTest {
    @Test
    fun testResourcesClosedAtEachSetupFailure() = runTest {
        for (stage in 0..3) {
            val info = device()
            val manager = mockk<UsbManager>()
            val connection = mockk<UsbDeviceConnection>(relaxed = true)
            every { manager.openDevice(info.device) } returns connection
            every { info.port.open(connection) } just Runs
            every { info.port.setParameters(any(), any(), any(), any()) } just Runs
            every { info.port.setDTR(any()) } just Runs
            every { info.port.setRTS(any()) } just Runs
            every { info.port.close() } just Runs
            val failure = IOException("Stage $stage")
            when (stage) {
                0 -> every { info.port.open(connection) } throws failure
                1 -> every { info.port.setParameters(any(), any(), any(), any()) } throws failure
                2 -> every { info.port.setDTR(any()) } throws failure
                3 -> every { info.port.setRTS(any()) } throws failure
            }
            val transport = UsbSerialManager(manager, mockk())
            assertTrue(runCatching { transport.open(info) }.isFailure)
            verify(exactly = 1) { info.port.close() }
            verify(exactly = 1) { connection.close() }
        }
    }

    @Test
    fun testDisconnectClosesConnectionEvenWhenPortCloseFails() = runTest {
        val info = device()
        val manager = mockk<UsbManager>()
        val connection = mockk<UsbDeviceConnection>(relaxed = true)
        every { manager.openDevice(info.device) } returns connection
        every { info.port.open(connection) } just Runs
        every { info.port.setParameters(any(), any(), any(), any()) } just Runs
        every { info.port.setDTR(any()) } just Runs
        every { info.port.setRTS(any()) } just Runs
        every { info.port.close() } throws IOException("Close failed")
        val transport = UsbSerialManager(manager, mockk())
        transport.open(info)
        transport.close()
        transport.close()
        verify(exactly = 1) { connection.close() }
    }
}
