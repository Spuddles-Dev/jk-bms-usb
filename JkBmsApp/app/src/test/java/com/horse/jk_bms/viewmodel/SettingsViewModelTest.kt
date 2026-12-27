package com.horse.jk_bms.viewmodel

import androidx.lifecycle.viewModelScope
import com.horse.jk_bms.protocol.validConfig
import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.repository.BmsRepository
import io.mockk.coVerify
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @Before
    fun setUp() { Dispatchers.setMain(StandardTestDispatcher()) }

    @After
    fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun testSessionEndClearsPreviousDeviceDraft() = runTest {
        val configs = MutableStateFlow<BmsConfig?>(validConfig())
        val repository = mockk<BmsRepository>()
        every { repository.config } returns configs
        val viewModel = SettingsViewModel(repository)
        try {
            runCurrent()
            assertNotNull(viewModel.state.value.editConfig)
            configs.value = null
            runCurrent()
            assertNull(viewModel.state.value.editConfig)
            assertNull(viewModel.state.value.config)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    @Test
    fun testCancelledTransactionClearsBusyState() = runTest {
        val configs = MutableStateFlow<BmsConfig?>(validConfig())
        val repository = mockk<BmsRepository>()
        every { repository.config } returns configs
        coEvery { repository.writeConfig(any(), any()) } throws CancellationException("Detached")
        val viewModel = SettingsViewModel(repository)
        try {
            runCurrent()
            viewModel.updateInput("volSmartSleep", "3.3")
            viewModel.prepareWrite()
            viewModel.writeConfig()
            runCurrent()
            assertFalse(viewModel.state.value.isWriting)
            assertNotNull(viewModel.state.value.error)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }
    @Test
    fun testInvalidRawTextBlocksReviewAndWrite() = runTest {
        val configs = MutableStateFlow<BmsConfig?>(validConfig())
        val repository = mockk<BmsRepository>()
        every { repository.config } returns configs
        val vm = SettingsViewModel(repository)
        try {
            runCurrent()
            for (text in listOf("", "-", "NaN", "3.3001")) {
                vm.updateInput("volSmartSleep", text)
                assertEquals(text, vm.state.value.inputs["volSmartSleep"])
                assertFalse(vm.state.value.isValid)
                vm.prepareWrite()
                vm.writeConfig()
                assertNull(vm.state.value.review)
            }
            coVerify(exactly = 0) { repository.writeConfig(any(), any()) }
        } finally { vm.viewModelScope.cancel() }
    }

    @Test
    fun testPollingMergesCleanFieldsAndFlagsDirtyConflicts() = runTest {
        val configs = MutableStateFlow<BmsConfig?>(validConfig())
        val repository = mockk<BmsRepository>()
        every { repository.config } returns configs
        val vm = SettingsViewModel(repository)
        try {
            runCurrent()
            assertFalse(vm.state.value.hasUnsavedChanges)
            vm.updateInput("volSmartSleep", "3,3")
            configs.value = validConfig().copy(capBatCell = 100f)
            runCurrent()
            assertEquals("3,3", vm.state.value.inputs["volSmartSleep"])
            assertEquals("100", vm.state.value.inputs["capBatCell"])
            assertTrue(vm.state.value.conflicts.isEmpty())
            vm.prepareWrite()
            assertNotNull(vm.state.value.review)
            configs.value = validConfig().copy(volSmartSleep = 2f, capBatCell = 100f)
            runCurrent()
            assertNull(vm.state.value.review)
            assertTrue("volSmartSleep" in vm.state.value.conflicts)
            assertFalse(vm.state.value.isValid)
            vm.resetEdits()
            assertFalse(vm.state.value.hasUnsavedChanges)
            assertEquals("2", vm.state.value.inputs["volSmartSleep"])
        } finally { vm.viewModelScope.cancel() }
    }

    @Test
    fun testEquivalentTextIsCleanAndReviewSubmitsExactFrozenValuesOnlyOnce() = runTest {
        val configs = MutableStateFlow<BmsConfig?>(validConfig())
        val repository = mockk<BmsRepository>()
        every { repository.config } returns configs
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { repository.writeConfig(any(), any()) } coAnswers { gate.await(); Result.success(Unit) }
        val vm = SettingsViewModel(repository)
        try {
            runCurrent()
            vm.updateInput("volSmartSleep", "1.200")
            assertFalse(vm.state.value.hasUnsavedChanges)
            vm.updateInput("volSmartSleep", "3,300")
            vm.prepareWrite()
            assertTrue(vm.state.value.review!!.changes.single().contains("1.2 → 3.3 V"))
            vm.writeConfig()
            vm.writeConfig()
            vm.updateInput("volSmartSleep", "4")
            runCurrent()
            coVerify(exactly = 1) {
                repository.writeConfig(match { kotlin.math.abs(it.volSmartSleep - 3.3f) < 0.00001f }, any())
            }
            assertEquals("3,300", vm.state.value.inputs["volSmartSleep"])
            gate.complete(Unit)
            runCurrent()
            assertFalse(vm.state.value.isWriting)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test
    fun testChangingInputInvalidatesPreviouslyReviewedSnapshot() = runTest {
        val configs = MutableStateFlow<BmsConfig?>(validConfig())
        val repository = mockk<BmsRepository>()
        every { repository.config } returns configs
        val vm = SettingsViewModel(repository)
        try {
            runCurrent()
            vm.updateInput("volSmartSleep", "3.3")
            vm.prepareWrite()
            vm.updateInput("volSmartSleep", "3.4")
            vm.writeConfig()
            runCurrent()
            assertNull(vm.state.value.review)
            coVerify(exactly = 0) { repository.writeConfig(any(), any()) }
        } finally { vm.viewModelScope.cancel() }
    }

}
