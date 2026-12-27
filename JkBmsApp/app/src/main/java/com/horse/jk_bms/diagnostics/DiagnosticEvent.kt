package com.horse.jk_bms.diagnostics

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class DiagnosticCode {
    APP_START, APP_STOP, SCREEN, CONNECTION, USB_ERROR, WRITE_START, WRITE_VERIFIED, WRITE_FAILED,
    STORAGE_ERROR, LOG_DROPPED, HEARTBEAT, CRASH,
}

fun diagnosticEvent(
    code: DiagnosticCode,
    installation: String,
    timestamp: Long,
    elapsedMs: Long,
    appVersion: String,
    api: Int,
    operation: String? = null,
    error: Throwable? = null,
    value: Long? = null,
): JSONObject = JSONObject().apply {
    put("id", UUID.randomUUID().toString())
    put("installation", installation)
    put("timestamp", timestamp)
    put("elapsedMs", elapsedMs)
    put("appVersion", appVersion)
    put("api", api)
    put("event", code.name)
    operation?.takeIf { it.matches(Regex("[A-Z0-9_]{1,48}")) }?.let { put("operation", it) }
    error?.let {
        put("exception", it.javaClass.name.take(160))
        val appFrames = it.stackTrace.filter { frame -> frame.className.startsWith("com.horse.jk_bms.") }
        put("stack", JSONArray(appFrames.ifEmpty { it.stackTrace.toList() }
            .take(12).map { frame -> frame.toString().replace(Regex("[^A-Za-z0-9_.$(): -]"), "_").take(200) }))
    }
    value?.takeIf { it >= 0 }?.let { put("value", it) }
}

class DiagnosticCrashHandler(
    private val record: (Throwable) -> Unit,
    private val delegate: Thread.UncaughtExceptionHandler,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try { runCatching { record(error) } } finally { delegate.uncaughtException(thread, error) }
    }
}
