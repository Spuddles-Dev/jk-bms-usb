package com.horse.jk_bms.diagnostics

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.horse.jk_bms.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class DiagnosticDeliveryTest {
    @Test
    fun testDisableClearsPendingReportsAndStopsWorker() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Diagnostics.initialize(context)
        val journal = Diagnostics.journal()!!
        try {
            repeat(64) { Diagnostics.record(DiagnosticCode.SCREEN, "TEST") }
            Diagnostics.setEnabled(false)
            Diagnostics.record(DiagnosticCode.SCREEN, "DISABLED")
            val worker = TestListenableWorkerBuilder<DiagnosticUploadWorker>(context).build()
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            assertTrue(journal.batch().isEmpty())
            assertTrue(!context.getSharedPreferences("diagnostics", 0).getBoolean("enabled", true))
        } finally {
            Diagnostics.setEnabled(true)
        }
    }

    @Test
    fun testConfiguredHttpsReceiverAcknowledgesNativeReport() = runBlocking {
        assumeTrue(Diagnostics.remoteConfigured)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        withContext(Dispatchers.IO) {
            val connection = URL(URL(BuildConfig.DIAGNOSTICS_URL), "/health").openConnection() as HttpsURLConnection
            try {
                connection.sslSocketFactory = DiagnosticTls.socketFactory(context)
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                assertEquals(200, connection.responseCode)
            } finally { connection.disconnect() }
        }
        Diagnostics.initialize(context)
        Diagnostics.setEnabled(true)
        val journal = Diagnostics.journal()!!
        val event = diagnosticEvent(DiagnosticCode.HEARTBEAT, UUID.randomUUID().toString(),
            System.currentTimeMillis(), 0, "1.0-test", Build.VERSION.SDK_INT, "INSTRUMENTATION_TEST")
        journal.append(event)
        val worker = TestListenableWorkerBuilder<DiagnosticUploadWorker>(context).build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        assertTrue(journal.batch().none { it.getString("id") == event.getString("id") })
    }
}
