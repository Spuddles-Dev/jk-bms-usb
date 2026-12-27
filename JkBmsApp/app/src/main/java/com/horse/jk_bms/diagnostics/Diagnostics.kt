package com.horse.jk_bms.diagnostics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.horse.jk_bms.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.UUID

object Diagnostics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _enabled = MutableStateFlow(true)
    val enabled = _enabled.asStateFlow()
    @Volatile private var backend: Backend? = null
    val remoteConfigured: Boolean get() = BuildConfig.DIAGNOSTICS_URL.isNotBlank() &&
        BuildConfig.DIAGNOSTICS_WRITE_TOKEN.isNotBlank()

    private class Backend(val context: android.app.Application, val journal: DiagnosticJournal, val installation: String) {
        @Volatile var generation = 0L
        val queue = Channel<Pair<Long, JSONObject>>(64)
        val lastEvents = mutableMapOf<String, Long>()
    }

    @Synchronized
    fun initialize(context: Context) {
        if (backend != null) return
        val app = context.applicationContext as android.app.Application
        val directory = File(app.noBackupFilesDir, "diagnostics").apply { mkdirs() }
        val idFile = File(directory, "installation-id")
        val installation = runCatching { UUID.fromString(idFile.readText()).toString() }.getOrElse {
            UUID.randomUUID().toString().also { idFile.writeText(it) }
        }
        _enabled.value = app.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).getBoolean("enabled", true)
        val current = Backend(app, DiagnosticJournal(directory), installation)
        backend = current
        scope.launch {
            for ((generation, event) in current.queue) {
                runCatching {
                    synchronized(current.journal) {
                        if (!_enabled.value || generation != current.generation) return@runCatching
                        current.journal.append(event)
                    }
                    if (remoteConfigured) DiagnosticUploadWorker.enqueue(app)
                }
            }
        }
        Thread.getDefaultUncaughtExceptionHandler()?.let { previous ->
            Thread.setDefaultUncaughtExceptionHandler(DiagnosticCrashHandler({ error ->
                synchronized(current.journal) {
                    if (_enabled.value) current.journal.append(event(current, DiagnosticCode.CRASH, error = error))
                }
            }, previous))
        }
        if (_enabled.value && remoteConfigured) DiagnosticUploadWorker.schedule(app)
        record(DiagnosticCode.APP_START)
        scope.launch {
            while (true) {
                delay(30000)
                if (_enabled.value && remoteConfigured && runCatching { current.journal.batch().isNotEmpty() }.getOrDefault(false)) {
                    runCatching { DiagnosticUploadWorker.enqueue(app) }
                }
            }
        }
    }

    fun setEnabled(enabled: Boolean) {
        _enabled.value = enabled
        val current = backend ?: return
        current.context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
        if (enabled) {
            if (remoteConfigured) DiagnosticUploadWorker.schedule(current.context)
            record(DiagnosticCode.APP_START)
        } else {
            synchronized(current.journal) {
                current.generation++
                runCatching { current.journal.clear() }
            }
            runCatching { DiagnosticUploadWorker.cancel(current.context) }
        }
    }

    fun record(code: DiagnosticCode, operation: String? = null, error: Throwable? = null, value: Long? = null) {
        val current = backend ?: return
        val generation = current.generation
        if (!_enabled.value) return
        runCatching {
            if (code in setOf(DiagnosticCode.USB_ERROR, DiagnosticCode.STORAGE_ERROR, DiagnosticCode.LOG_DROPPED)) {
                val key = "$code:$operation:${error?.javaClass?.name}"
                synchronized(current.lastEvents) {
                    val now = SystemClock.elapsedRealtime()
                    if (current.lastEvents[key]?.let { now - it < 60000 } == true) return
                    if (current.lastEvents.size >= 100) current.lastEvents.clear()
                    current.lastEvents[key] = now
                }
            }
            current.queue.trySend(generation to event(current, code, operation, error, value))
        }
    }

    internal fun journal(): DiagnosticJournal? = backend?.journal

    private fun event(current: Backend, code: DiagnosticCode, operation: String? = null,
                      error: Throwable? = null, value: Long? = null) = diagnosticEvent(
        code, current.installation, System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        BuildConfig.VERSION_NAME + if (BuildConfig.DEBUG) "-debug" else "", Build.VERSION.SDK_INT, operation, error, value,
    )
}
