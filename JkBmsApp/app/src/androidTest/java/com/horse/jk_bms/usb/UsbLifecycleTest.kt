package com.horse.jk_bms.usb

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.horse.jk_bms.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UsbLifecycleTest {
    @Test
    fun testReceiverRegistersAndUnregistersOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val receiver = UsbEventReceiver(context)
        val collector = launch(Dispatchers.Main) { receiver.events.collect { } }
        delay(250)
        assertTrue(collector.isActive)
        collector.cancelAndJoin()
    }

    @Test
    fun testConnectionScreenSurvivesActivityRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.recreate()
            scenario.onActivity { assertFalse(it.isFinishing) }
        }
    }
}
