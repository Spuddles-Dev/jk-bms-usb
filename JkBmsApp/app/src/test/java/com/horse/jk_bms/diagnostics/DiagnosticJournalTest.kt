package com.horse.jk_bms.diagnostics

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [21, 25, 35], application = Application::class)
class DiagnosticJournalTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun event(error: Throwable? = null) = diagnosticEvent(
        DiagnosticCode.USB_ERROR, UUID.randomUUID().toString(), 1000, 100, "1.0-debug", 21, "CONFIG_READ", error,
    )

    @Test
    fun testEventExcludesExceptionMessagesCausesAndArbitraryOperationText() {
        val error = IOException("password=secret; serial=JK-123", IOException("private battery settings"))
        error.stackTrace = arrayOf(StackTraceElement("com.horse.jk_bms.Connection", "read", "Connection.kt", 12))
        val json = event(error).toString()
        assertTrue(json.contains("IOException"))
        assertTrue(json.contains("Connection.kt:12"))
        listOf("password", "secret", "JK-123", "private battery").forEach { assertFalse(json.contains(it)) }
        val invalid = diagnosticEvent(DiagnosticCode.SCREEN, UUID.randomUUID().toString(), 1, 1, "1.0", 21,
            "https://private-input")
        assertFalse(invalid.has("operation"))
    }

    @Test
    fun testObfuscatedStackFramesRemainAvailableWithoutExceptionText() {
        val error = IOException("private text")
        error.stackTrace = arrayOf(StackTraceElement("p4.q", "a", "SourceFile", 23))
        val report = event(error)
        assertEquals("p4.q.a(SourceFile:23)", report.getJSONArray("stack").getString(0))
        assertFalse(report.toString().contains("private text"))
    }

    @Test
    fun testJournalSurvivesRestartAndBoundsCountAndAge() {
        val directory = temporary.newFolder()
        var now = 1000L
        val journal = DiagnosticJournal(directory, 3) { now }
        repeat(5) { journal.append(event()); now++ }
        assertEquals(3, DiagnosticJournal(directory, 3) { now }.batch().size)
        now += 8 * 24 * 60 * 60 * 1000L
        assertTrue(journal.batch().isEmpty())
    }

    @Test
    fun testOfflineAndRejectedResponsesRetainEventsUntilExactAcknowledgement() {
        val journal = DiagnosticJournal(temporary.newFolder())
        val original = event()
        journal.append(original)
        assertThrows(IOException::class.java) { DiagnosticDelivery(journal) { throw IOException("offline") }.uploadBatch() }
        for (response in listOf(DiagnosticResponse(503, ""), DiagnosticResponse(302, ""),
            DiagnosticResponse(202, "{}"), DiagnosticResponse(202, "{\"accepted\":[]}"))) {
            assertFalse(DiagnosticDelivery(journal) { response }.uploadBatch())
            assertEquals(1, journal.batch().size)
        }
        val next = event()
        assertTrue(DiagnosticDelivery(journal) {
            journal.append(next)
            DiagnosticResponse(202, JSONObject().put("accepted", JSONArray(listOf(original.getString("id")))).toString())
        }.uploadBatch())
        assertEquals(next.getString("id"), journal.batch().single().getString("id"))
    }

    @Test
    fun testCrashRecordingAlwaysDelegatesEvenWhenStorageFails() {
        val error = IOException("fatal")
        var delegated: Throwable? = null
        val handler = DiagnosticCrashHandler({ throw IOException("disk full") }, { _, failure -> delegated = failure })
        handler.uncaughtException(Thread.currentThread(), error)
        assertTrue(delegated === error)
    }

    @Test
    fun testMalformedFilesAndOversizedEventsCannotGrowQueue() {
        val directory = temporary.newFolder()
        val journal = DiagnosticJournal(directory)
        java.io.File(directory, "broken.json").writeText("{")
        assertTrue(journal.batch().isEmpty())
        assertThrows(IllegalArgumentException::class.java) { journal.append(event().put("oversized", "x".repeat(5000))) }
        assertTrue(journal.batch().isEmpty())
        journal.append(event())
        journal.acknowledge(setOf("../../installation-id"))
        assertEquals(1, journal.batch().size)
        journal.clear()
        assertTrue(journal.batch().isEmpty())
    }
}
