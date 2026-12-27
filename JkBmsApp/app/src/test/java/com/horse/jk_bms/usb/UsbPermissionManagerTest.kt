package com.horse.jk_bms.usb

import android.app.Application
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.horse.jk_bms.connection.device
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.Runs
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [21, 25, 35], application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class UsbPermissionManagerTest {
    private lateinit var context: Application
    private lateinit var manager: UsbManager
    private lateinit var permissions: UsbPermissionManager
    private val selected by lazy { device().device }
    private var granted = false

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        manager = mockk()
        every { manager.hasPermission(any<UsbDevice>()) } answers { granted }
        every { manager.deviceList } returns hashMapOf(selected.deviceName to selected)
        every { manager.requestPermission(any<UsbDevice>(), any()) } just Runs
        permissions = UsbPermissionManager(context, manager)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun receivers() = shadowOf(context).registeredReceivers.filter {
        (0 until it.intentFilter.countActions()).any { index ->
            it.intentFilter.getAction(index).startsWith("${context.packageName}.USB_PERMISSION.")
        }
    }

    @Test
    fun testExistingPermissionDoesNotRequestOrRegister() = runTest {
        granted = true
        permissions.awaitPermission(selected)
        verify(exactly = 0) { manager.requestPermission(any<UsbDevice>(), any()) }
        assertTrue(receivers().isEmpty())
    }

    @Test
    fun testGrantCompletesAndUnregisters() = runTest {
        val result = async { permissions.awaitPermission(selected) }
        runCurrent()
        val receiver = receivers().single()
        verify(exactly = 1) { manager.requestPermission(selected, any()) }
        granted = true
        receiver.broadcastReceiver.onReceive(
            context, Intent((0 until receiver.intentFilter.countActions()).map { receiver.intentFilter.getAction(it) }
                .first { it.startsWith("${context.packageName}.USB_PERMISSION.") })
                .putExtra(UsbManager.EXTRA_DEVICE, selected)
                .putExtra(UsbManager.EXTRA_PERMISSION_GRANTED, true),
        )
        result.await()
        assertTrue(receivers().isEmpty())
    }

    @Test
    fun testDenialCompletesWithErrorAndUnregisters() = runTest {
        val result = async { runCatching { permissions.awaitPermission(selected) } }
        runCurrent()
        val receiver = receivers().single()
        receiver.broadcastReceiver.onReceive(
            context, Intent((0 until receiver.intentFilter.countActions()).map { receiver.intentFilter.getAction(it) }
                .first { it.startsWith("${context.packageName}.USB_PERMISSION.") })
                .putExtra(UsbManager.EXTRA_DEVICE, selected)
                .putExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false),
        )
        assertTrue(result.await().exceptionOrNull()!!.message!!.contains("denied"))
        assertTrue(receivers().isEmpty())
    }

    @Test
    fun testUnrelatedDeviceIgnoredThenDetachCancelsRequest() = runTest {
        val result = async { runCatching { permissions.awaitPermission(selected) } }
        runCurrent()
        val receiver = receivers().single()
        receiver.broadcastReceiver.onReceive(
            context, Intent(UsbManager.ACTION_USB_DEVICE_DETACHED).putExtra(UsbManager.EXTRA_DEVICE, device("other").device),
        )
        runCurrent()
        assertFalse(result.isCompleted)
        receiver.broadcastReceiver.onReceive(
            context, Intent(UsbManager.ACTION_USB_DEVICE_DETACHED).putExtra(UsbManager.EXTRA_DEVICE, selected),
        )
        assertTrue(result.await().exceptionOrNull()!!.message!!.contains("removed"))
        assertTrue(receivers().isEmpty())
    }

    @Test
    fun testCancellationUnregistersPendingReceiver() = runTest {
        val request = launch { permissions.awaitPermission(selected) }
        runCurrent()
        assertTrue(receivers().isNotEmpty())
        request.cancelAndJoin()
        assertTrue(receivers().isEmpty())
    }

    @Test
    fun testTimeoutUnregistersPendingReceiver() = runTest {
        val request = async { runCatching { permissions.awaitPermission(selected) } }
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(request.await().isFailure)
        assertTrue(receivers().isEmpty())
    }

    @Test
    fun testRequestFailureUnregistersReceiver() = runTest {
        every { manager.requestPermission(any<UsbDevice>(), any()) } throws SecurityException("Request failed")
        assertTrue(runCatching { permissions.awaitPermission(selected) }.isFailure)
        assertTrue(receivers().isEmpty())
    }

    @Test
    fun testDetachedBeforeRequestDoesNotOpenDialog() = runTest {
        every { manager.deviceList } returns hashMapOf()
        assertTrue(runCatching { permissions.awaitPermission(selected) }.isFailure)
        verify(exactly = 0) { manager.requestPermission(any<UsbDevice>(), any()) }
        assertTrue(receivers().isEmpty())
    }
}
