package com.horse.jk_bms.connection

import com.horse.jk_bms.data.repository.DataLogRepository
import com.horse.jk_bms.model.LogKind
import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.protocol.validConfig
import com.horse.jk_bms.protocol.FrameCode
import com.horse.jk_bms.usb.UsbEvent
import io.mockk.coVerify
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.StandardTestDispatcher
import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.repository.BmsRepository
import com.horse.jk_bms.viewmodel.LogsViewModel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class BmsConnectionTest {
    private fun TestScope.connection(
        transport: FakeTransport,
        events: FakeUsbEvents = FakeUsbEvents(),
        logs: DataLogRepository = mockk(relaxed = true),
    ) = BmsConnection(
        transport, logs, events,
        SessionRuntime(backgroundScope, { testScheduler.currentTime }, { 1000 + testScheduler.currentTime }),
    )

    @Test
    fun testLogsEntryDuplicateRetryAndDisconnect() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val transport = FakeTransport()
        val connection = connection(transport)
        val logs = LogsViewModel(BmsRepository(connection))
        try {
            connection.connect(transport.devices.first())
            runCurrent()
            assertEquals("Loading logs…", logs.status.value)
            logs.refresh()
            advanceTimeBy(200)
            assertEquals(1, transport.writes.count { it[4] == FrameCode.SYSTEM_LOG.code })
            assertEquals("No log entries", logs.status.value)
            transport.failCodes = setOf(FrameCode.SYSTEM_LOG)
            logs.refresh()
            advanceTimeBy(200)
            assertTrue(logs.status.value.contains("Could not"))
            transport.failCodes = emptySet()
            transport.logCount = 1
            logs.refresh()
            advanceTimeBy(200)
            assertEquals("", logs.status.value)
            assertEquals(1, transport.maxInFlight)
            logs.refresh()
            connection.disconnect()
            runCurrent()
            assertEquals("Disconnected", logs.status.value)
            assertNull(logs.systemLog.value)
        } finally {
            logs.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun testPermissionGrantedBeforePortOpens() = runTest {
        val transport = FakeTransport().apply { permission = false; permissionGate = CompletableDeferred() }
        val connection = connection(transport)
        val attempt = async { connection.connect(transport.devices.first()) }
        runCurrent()
        assertTrue(connection.state.value is SessionState.PermissionPending)
        assertTrue(transport.opened.isEmpty())
        transport.permissionGate!!.complete(Unit)
        assertTrue(attempt.await().isSuccess)
        assertEquals(1, transport.permissionRequests)
        assertTrue(connection.isConnected.value)
        connection.disconnect()
    }

    @Test
    fun testPermissionDeniedDoesNotOpenOrPoll() = runTest {
        val transport = FakeTransport().apply { permission = false; permissionError = IOException("Denied") }
        val connection = connection(transport)
        assertTrue(connection.connect(transport.devices.first()).isFailure)
        assertTrue(transport.opened.isEmpty())
        assertTrue(transport.writes.isEmpty())
        assertFalse(connection.isConnected.value)
    }

    @Test
    fun testDisconnectCancelsPermissionAndIgnoresLateGrant() = runTest {
        val transport = FakeTransport().apply { permission = false; permissionGate = CompletableDeferred() }
        val connection = connection(transport)
        val attempt = async { connection.connect(transport.devices.first()) }
        runCurrent()
        connection.disconnect()
        transport.permissionGate!!.complete(Unit)
        runCurrent()
        assertTrue(attempt.isCancelled)
        assertTrue(transport.opened.isEmpty())
        assertEquals(SessionState.Disconnected, connection.state.value)
    }

    @Test
    fun testCancelledConnectClosesSession() = runTest {
        val transport = FakeTransport().apply { permission = false; permissionGate = CompletableDeferred() }
        val connection = connection(transport)
        val attempt = launch { connection.connect(transport.devices.first()) }
        runCurrent()
        attempt.cancelAndJoin()
        assertFalse(connection.isConnected.value)
        assertEquals(SessionState.Disconnected, connection.state.value)
    }

    @Test
    fun testDuplicateConnectDoesNotCreateSecondPoller() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        val one = async { connection.connect(transport.devices.first()) }
        val two = async { connection.connect(transport.devices.first()) }
        assertTrue(one.await().isSuccess)
        assertTrue(two.await().isSuccess)
        assertEquals(1, transport.opened.size)
        advanceTimeBy(250)
        assertEquals(3, transport.writes.size)
        connection.disconnect()
    }

    @Test
    fun testPollRefreshAndWriteNeverOverlap() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        val operations = listOf(
            async { connection.queryFrame(FrameCode.DEVICE_INFO) },
            async { connection.queryFrame(FrameCode.SYSTEM_LOG) },
            async { connection.writeConfig(validConfig(), validConfig()) },
        )
        operations.forEach { assertTrue(it.await().isSuccess) }
        assertEquals(1, transport.maxInFlight)
        transport.writes.forEachIndexed { index, frame -> assertEquals(index and 255, frame[5].toInt() and 255) }
        connection.disconnect()
    }

    @Test
    fun testDisconnectWaitsForBlockingReadAndStopsActivity() = runTest {
        val transport = FakeTransport().apply { blockingCode = FrameCode.RUNTIME_DATA }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        runCurrent()
        assertTrue(transport.reading)
        val shutdown = async { connection.disconnect() }
        runCurrent()
        assertFalse(shutdown.isCompleted)
        shutdown.await()
        assertFalse(transport.closedDuringRead)
        assertFalse(connection.isConnected.value)
        assertNull(connection.runtimeData.value)
        assertEquals(0L, connection.lastDataTimestamp.value)
        val writes = transport.writes.size
        advanceTimeBy(5000)
        runCurrent()
        assertEquals(writes, transport.writes.size)
    }

    @Test
    fun testCancelledWriteDoesNotStopPollingOrOverlapReads() = runTest {
        val transport = FakeTransport().apply { blockingCode = FrameCode.CONFIG_WRITE }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        val write = launch { connection.writeConfig(validConfig(), validConfig()) }
        advanceTimeBy(20)
        runCurrent()
        assertTrue(transport.reading)
        write.cancelAndJoin()
        val before = transport.writes.size
        advanceTimeBy(300)
        runCurrent()
        assertTrue(transport.writes.size > before)
        assertEquals(1, transport.maxInFlight)
        connection.disconnect()
    }

    @Test
    fun testUnrelatedDetachDoesNotDisconnectSelectedAdapter() = runTest {
        val transport = FakeTransport()
        val events = FakeUsbEvents()
        val connection = connection(transport, events)
        connection.connect(transport.devices.first())
        events.channel.send(UsbEvent.DeviceDetached("another-adapter"))
        runCurrent()
        assertTrue(connection.isConnected.value)
        assertEquals(0, transport.closes)
        connection.disconnect()
    }

    @Test
    fun testDetachClearsDataAndMatchingSerialReconnects() = runTest {
        val transport = FakeTransport()
        val events = FakeUsbEvents()
        val connection = connection(transport, events)
        connection.connect(transport.devices.first())
        advanceTimeBy(20)
        runCurrent()
        assertTrue(connection.runtimeData.value != null)
        events.channel.send(UsbEvent.DeviceDetached("usb-a"))
        runCurrent()
        assertFalse(connection.isConnected.value)
        assertNull(connection.runtimeData.value)
        transport.devices = listOf(device("usb-b"))
        events.channel.send(UsbEvent.DeviceAttached("usb-b"))
        runCurrent()
        assertTrue(connection.isConnected.value)
        assertEquals(listOf("usb-a:0", "usb-b:0"), transport.opened)
        connection.disconnect()
    }

    @Test
    fun testManualDisconnectSuppressesReconnect() = runTest {
        val transport = FakeTransport()
        val events = FakeUsbEvents()
        val connection = connection(transport, events)
        connection.connect(transport.devices.first())
        connection.disconnect()
        events.channel.send(UsbEvent.DeviceAttached("usb-a"))
        runCurrent()
        assertEquals(1, transport.opened.size)
        assertFalse(connection.isConnected.value)
    }

    @Test
    fun testMissingSerialRequiresExplicitSelection() = runTest {
        val transport = FakeTransport().apply { serial = null }
        val events = FakeUsbEvents()
        val connection = connection(transport, events)
        connection.connect(transport.devices.first())
        events.channel.send(UsbEvent.DeviceDetached("usb-a"))
        events.channel.send(UsbEvent.DeviceAttached("usb-a"))
        runCurrent()
        assertFalse(connection.isConnected.value)
        assertEquals(1, transport.opened.size)
    }

    @Test
    fun testSetupFailureClosesSessionAndAllowsRetry() = runTest {
        val transport = FakeTransport().apply { openError = IOException("Setup failed") }
        val connection = connection(transport)
        assertTrue(connection.connect(transport.devices.first()).isFailure)
        assertEquals(1, transport.closes)
        transport.openError = null
        assertTrue(connection.connect(transport.devices.first()).isSuccess)
        connection.disconnect()
    }

    @Test
    fun testMonotonicTimerMarksStoppedRuntimeStale() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        advanceTimeBy(20)
        runCurrent()
        assertTrue(connection.state.value is SessionState.Live)
        transport.failCodes = setOf(FrameCode.RUNTIME_DATA)
        advanceTimeBy(2300)
        runCurrent()
        assertTrue(connection.state.value is SessionState.Stale)
        connection.disconnect()
    }

    @Test
    fun testCircuitBreakerPausesAfterFiveFailures() = runTest {
        val transport = FakeTransport().apply { failCodes = FrameCode.entries.toSet(); readDelay = 0 }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        advanceTimeBy(600)
        runCurrent()
        assertEquals(5, transport.writes.size)
        assertTrue(connection.state.value is SessionState.Recovering)
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(5, transport.writes.size)
        connection.disconnect()
    }

    @Test
    fun testLoggingFailureLeavesMonitoringUsable() = runTest {
        val transport = FakeTransport()
        val logs = mockk<DataLogRepository>(relaxed = true)
        coEvery { logs.logRuntimeData(any(), any(), any()) } throws IOException("Database full")
        val connection = connection(transport, logs = logs)
        connection.connect(transport.devices.first())
        advanceTimeBy(500)
        runCurrent()
        assertTrue(connection.isConnected.value)
        assertTrue(transport.writes.size >= 4)
        connection.disconnect()
    }

    @Test
    fun testDuplicateSerialDoesNotReconnectAmbiguously() = runTest {
        val transport = FakeTransport()
        val events = FakeUsbEvents()
        val connection = connection(transport, events)
        connection.connect(transport.devices.first())
        events.channel.send(UsbEvent.DeviceDetached("usb-a"))
        runCurrent()
        transport.devices = listOf(device("usb-b"), device("usb-c"))
        events.channel.send(UsbEvent.DeviceAttached("usb-b"))
        runCurrent()
        assertEquals(1, transport.opened.size)
        assertFalse(connection.isConnected.value)
    }

    @Test
    fun testDetachDuringReconnectPermissionDoesNotBlockEventListener() = runTest {
        val transport = object : FakeTransport() {
            override fun serialNumber(info: com.horse.jk_bms.usb.UsbDeviceInfo): String? {
                if (info.device.deviceName == "usb-b") permission = false
                return serial
            }
        }
        val events = FakeUsbEvents()
        val connection = connection(transport, events)
        connection.connect(transport.devices.first())
        events.channel.send(UsbEvent.DeviceDetached("usb-a"))
        runCurrent()
        transport.devices = listOf(device("usb-b"))
        transport.permissionGate = CompletableDeferred()
        events.channel.send(UsbEvent.DeviceAttached("usb-b"))
        runCurrent()
        assertTrue(connection.state.value is SessionState.PermissionPending)
        events.channel.send(UsbEvent.DeviceDetached("usb-b"))
        runCurrent()
        assertFalse(connection.isConnected.value)
        assertFalse(connection.state.value is SessionState.PermissionPending)
        transport.permissionGate!!.complete(Unit)
        runCurrent()
        assertEquals(1, transport.opened.size)
    }

    @Test
    fun testNewSelectionJoinsOldReadBeforeOpeningNewPort() = runTest {
        val transport = FakeTransport().apply { blockingCode = FrameCode.RUNTIME_DATA }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        runCurrent()
        assertTrue(transport.reading)
        assertTrue(connection.connect(device("usb-b")).isSuccess)
        assertFalse(transport.closedDuringRead)
        assertEquals(listOf("usb-a:0", "usb-b:0"), transport.opened)
        connection.disconnect()
    }

    @Test
    fun testCounterWrapRemainsOrderedAcrossTransactions() = runTest {
        val transport = FakeTransport().apply { readDelay = 0 }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        repeat(260) { assertTrue(connection.queryFrame(FrameCode.DEVICE_INFO).isSuccess) }
        transport.writes.forEachIndexed { index, frame -> assertEquals(index and 255, frame[5].toInt() and 255) }
        connection.disconnect()
    }

    @Test
    fun testDataAgeAdvancesIndependentlyOfWallClock() = runTest {
        val transport = FakeTransport()
        var wallClock = 1000L
        val connection = BmsConnection(
            transport, mockk(relaxed = true), FakeUsbEvents(),
            SessionRuntime(backgroundScope, { testScheduler.currentTime }, { wallClock }),
        )
        connection.connect(transport.devices.first())
        advanceTimeBy(20)
        runCurrent()
        transport.failCodes = setOf(FrameCode.RUNTIME_DATA)
        wallClock = -100_000L
        advanceTimeBy(3000)
        runCurrent()
        assertTrue(connection.dataAgeSeconds.value!! >= 2)
        assertEquals(1000L, connection.lastDataTimestamp.value)
        connection.disconnect()
        assertNull(connection.dataAgeSeconds.value)
    }


    @Test
    fun testCancelledReplacementStillClosesOldPort() = runTest {
        val transport = FakeTransport().apply { blockingCode = FrameCode.RUNTIME_DATA }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        runCurrent()
        val replacement = launch { connection.connect(device("usb-b")) }
        runCurrent()
        replacement.cancelAndJoin()
        assertEquals(1, transport.opened.size)
        assertEquals(1, transport.closes)
        assertFalse(transport.closedDuringRead)
        assertFalse(connection.isConnected.value)
    }

    @Test
    fun testQueryApiCannotSendEmptyConfigurationWrite() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        val result = connection.queryFrame(FrameCode.CONFIG_WRITE)
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
        assertTrue(transport.writes.isEmpty())
    }

    @Test
    fun testInvalidConfigIsRejectedBeforeAnyTransactionTraffic() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        runCurrent()
        val before = transport.writes.size
        assertTrue(connection.writeConfig(validConfig().copy(devAddr = -1), validConfig()).isFailure)
        assertEquals(before, transport.writes.size)
        connection.disconnect()
    }

    @Test
    fun testStaleBaselineAbortsBeforeWrite() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        val result = connection.writeConfig(validConfig(), validConfig().copy(volSmartSleep = 3.3f))
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("Configuration changed"))
        assertFalse(transport.writes.any { it[4] == FrameCode.CONFIG_WRITE.code })
        connection.disconnect()
    }

    @Test
    fun testWriteRequiresReadbackAndDoesNotParseEmptyAckAsConfig() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        val desired = validConfig().copy(volSmartSleep = 3.3f, tmpBatDCHUT = -17, tmpBatDCHUTPR = -12)
        assertTrue(connection.writeConfig(desired, validConfig()).isSuccess)
        assertEquals(3.3f, connection.config.value!!.volSmartSleep, 0.00001f)
        assertEquals(-17, connection.config.value!!.tmpBatDCHUT)
        val index = transport.writes.indexOfFirst { it[4] == FrameCode.CONFIG_WRITE.code }
        assertEquals(FrameCode.CONFIG_READ.code, transport.writes[index - 1][4])
        assertEquals(FrameCode.CONFIG_READ.code, transport.writes[index + 1][4])
        assertEquals(1, transport.maxInFlight)
        connection.disconnect()
    }

    @Test
    fun testReadbackMismatchIsUnverifiedAndPublishesActualValues() = runTest {
        val transport = FakeTransport().apply { applyWrites = false }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        val result = connection.writeConfig(validConfig().copy(volSmartSleep = 3.3f), validConfig())
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("Readback differs: volSmartSleep"))
        assertEquals(1.2f, connection.config.value!!.volSmartSleep, 0.00001f)
        connection.disconnect()
    }

    @Test
    fun testUnrelatedAckCannotReportSuccessEvenWhenWriteApplied() = runTest {
        val transport = FakeTransport().apply { ackCode = FrameCode.RUNTIME_DATA }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        val result = connection.writeConfig(validConfig().copy(volSmartSleep = 3.3f), validConfig())
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("Write unverified"))
        connection.disconnect()
    }

    @Test
    fun testReadOnlyEnableFlagsCannotBeChanged() = runTest {
        val transport = FakeTransport()
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        assertTrue(connection.writeConfig(validConfig().copy(enableFlags = ByteArray(9) { 1 }), validConfig()).isFailure)
        assertFalse(transport.writes.any { it[4] == FrameCode.CONFIG_WRITE.code })
        connection.disconnect()
    }

    @Test
    fun testMalformedAckAndFailedReadbackCannotReportSuccess() = runTest {
        for (badAck in listOf(true, false)) {
            val transport = FakeTransport().apply { corruptAck = badAck; failReadback = !badAck }
            val connection = connection(transport)
            connection.connect(transport.devices.first())
            val result = connection.writeConfig(validConfig().copy(volSmartSleep = 3.3f), validConfig())
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()!!.message!!.contains("Write unverified"))
            connection.disconnect()
        }
    }

    @Test
    fun testQueuedWriteDetachesCallerArraysBeforeSuspending() = runTest {
        val transport = FakeTransport().apply { blockingCode = FrameCode.RUNTIME_DATA }
        val connection = connection(transport)
        connection.connect(transport.devices.first())
        val desired = validConfig().copy(cellConWireRes = FloatArray(32).also { it[0] = 1f })
        val write = async { connection.writeConfig(desired, validConfig()) }
        runCurrent()
        desired.cellConWireRes[0] = 2f
        assertTrue(write.await().isSuccess)
        assertEquals(1f, connection.config.value!!.cellConWireRes[0], 0.00001f)
        connection.disconnect()
    }

    @Test
    fun testStorageErrorPersistsAcrossOtherSuccessfulCategoriesAndRecovers() = runTest {
        val transport = FakeTransport()
        val logs = mockk<DataLogRepository>(relaxed = true)
        coEvery { logs.logConfig(any(), any(), any()) } throws IOException("Database full")
        val connection = connection(transport, logs = logs)
        connection.connect(transport.devices.first())
        advanceTimeBy(800)
        runCurrent()
        assertTrue(LogKind.CONFIG in connection.loggingStatus.value.errors)
        assertTrue(connection.loggingStatus.value.droppedBatches > 0)
        assertTrue(connection.isConnected.value)
        coEvery { logs.logConfig(any(), any(), any()) } returns Unit
        advanceTimeBy(500)
        runCurrent()
        assertFalse(LogKind.CONFIG in connection.loggingStatus.value.errors)
        assertTrue(connection.loggingStatus.value.isDegraded)
        connection.disconnect()
    }

    @Test
    fun testSlowStorageHasOneWorkerBoundedBacklogAndDoesNotBlockPolling() = runTest {
        val transport = FakeTransport()
        val logs = mockk<DataLogRepository>(relaxed = true)
        val gate = CompletableDeferred<Unit>()
        coEvery { logs.logRuntimeData(any(), any(), any()) } coAnswers { gate.await() }
        val connection = connection(transport, logs = logs)
        connection.connect(transport.devices.first())
        advanceTimeBy(20000)
        runCurrent()
        assertTrue(transport.writes.size > 100)
        coVerify(exactly = 1) { logs.logRuntimeData(any(), any(), any()) }
        assertTrue(connection.loggingStatus.value.droppedBatches > 0)
        val count = transport.writes.size
        connection.disconnect()
        gate.complete(Unit)
        advanceTimeBy(1000)
        assertEquals(count, transport.writes.size)
    }

    @Test
    fun testCleanupRunsAtStartAndOnElapsedTimeEvenDuringUsbFailures() = runTest {
        val transport = FakeTransport().apply { failCodes = FrameCode.entries.toSet() }
        val logs = mockk<DataLogRepository>(relaxed = true)
        val connection = connection(transport, logs = logs)
        connection.connect(transport.devices.first())
        runCurrent()
        coVerify(exactly = 1) { logs.cleanup(any(), any()) }
        advanceTimeBy(300001)
        runCurrent()
        coVerify(exactly = 2) { logs.cleanup(any(), any()) }
        connection.disconnect()
    }

}
