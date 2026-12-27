package com.horse.jk_bms.usb

import android.app.Application
import android.content.Intent
import android.hardware.usb.UsbManager
import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.connection.BmsConnection
import com.horse.jk_bms.connection.FakeTransport
import com.horse.jk_bms.connection.SessionRuntime
import com.horse.jk_bms.repository.BmsRepository
import com.horse.jk_bms.viewmodel.ConnectionViewModel
import com.horse.jk_bms.viewmodel.DashboardViewModel
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
class UsbEventReceiverTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    @After
    fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun testReceiverUnregistersWhenOwnerStops() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val events = UsbEventReceiver(context)
        val collector = launch { events.events.collect { } }
        runCurrent()
        assertTrue(shadowOf(context).registeredReceivers.any {
            it.intentFilter.hasAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        })
        collector.cancelAndJoin()
        assertFalse(shadowOf(context).registeredReceivers.any {
            it.intentFilter.hasAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        })
    }

    @Test
    fun testDetachStillHandledAfterConnectionScreenIsCleared() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val transport = FakeTransport()
        val connection = BmsConnection(
            transport, mockk(relaxed = true), UsbEventReceiver(context),
            SessionRuntime(backgroundScope, { testScheduler.currentTime }, { testScheduler.currentTime }),
        )
        val repository = BmsRepository(connection)
        val picker = ConnectionViewModel(repository)
        var navigated = false
        picker.connect(transport.devices.first()) { navigated = true }
        runCurrent()
        assertTrue(navigated)
        picker.viewModelScope.cancel()
        val receiver = shadowOf(context).registeredReceivers.single {
            it.intentFilter.hasAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        receiver.broadcastReceiver.onReceive(
            context, Intent(UsbManager.ACTION_USB_DEVICE_DETACHED)
                .putExtra(UsbManager.EXTRA_DEVICE, transport.devices.first().device),
        )
        runCurrent()
        assertFalse(connection.isConnected.value)
        assertEquals(1, transport.closes)
    }

    @Test
    fun testDashboardDisconnectClosesBeforeNavigation() = runTest {
        val transport = FakeTransport()
        val connection = BmsConnection(
            transport, mockk(relaxed = true), UsbEventReceiver(RuntimeEnvironment.getApplication()),
            SessionRuntime(backgroundScope, { testScheduler.currentTime }, { testScheduler.currentTime }),
        )
        val dashboard = DashboardViewModel(BmsRepository(connection))
        connection.connect(transport.devices.first())
        var navigated = false
        dashboard.disconnect {
            assertFalse(connection.isConnected.value)
            assertEquals(1, transport.closes)
            navigated = true
        }
        runCurrent()
        assertTrue(navigated)
        dashboard.viewModelScope.cancel()
    }
}
