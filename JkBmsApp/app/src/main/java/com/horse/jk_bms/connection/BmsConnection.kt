package com.horse.jk_bms.connection

import com.horse.jk_bms.diagnostics.DiagnosticCode
import com.horse.jk_bms.diagnostics.Diagnostics
import com.horse.jk_bms.data.repository.LoggingSession
import com.horse.jk_bms.model.LoggingStatus
import com.horse.jk_bms.model.LogKind
import com.horse.jk_bms.data.repository.DataLogRepository
import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.model.BmsDeviceInfo
import com.horse.jk_bms.model.BmsFaultInfo
import com.horse.jk_bms.model.BmsRuntimeData
import com.horse.jk_bms.model.BmsSystemLog
import com.horse.jk_bms.protocol.ConfigFieldValidator
import com.horse.jk_bms.protocol.ConfigSchema
import com.horse.jk_bms.protocol.ConfigParser
import com.horse.jk_bms.protocol.DeviceInfoParser
import com.horse.jk_bms.protocol.FaultInfoParser
import com.horse.jk_bms.protocol.FrameCode
import com.horse.jk_bms.protocol.FrameEncoder
import com.horse.jk_bms.protocol.RuntimeDataParser
import com.horse.jk_bms.protocol.SystemLogParser
import com.horse.jk_bms.usb.SerialTransport
import com.horse.jk_bms.usb.UsbDeviceInfo
import com.horse.jk_bms.usb.UsbEvent
import com.horse.jk_bms.usb.UsbEvents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed class BmsEvent {
    data class RuntimeDataUpdated(val data: BmsRuntimeData) : BmsEvent()
    data class ConfigUpdated(val config: BmsConfig) : BmsEvent()
    data class DeviceInfoUpdated(val info: BmsDeviceInfo) : BmsEvent()
    data class FaultInfoUpdated(val faults: BmsFaultInfo) : BmsEvent()
    data class SystemLogUpdated(val log: BmsSystemLog) : BmsEvent()
    data class Error(val message: String) : BmsEvent()
}

sealed class SessionState {
    data object Disconnected : SessionState()
    data class PermissionPending(val deviceName: String) : SessionState()
    data class Connecting(val deviceName: String) : SessionState()
    data class Live(val deviceName: String) : SessionState()
    data class Stale(val deviceName: String) : SessionState()
    data class Recovering(val message: String) : SessionState()
}

@Singleton
class BmsConnection @Inject constructor(
    private val transport: SerialTransport,
    private val dataLogRepository: DataLogRepository,
    private val usbEvents: UsbEvents,
    private val runtime: SessionRuntime,
) {
    private val _events = MutableSharedFlow<BmsEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<BmsEvent> = _events.asSharedFlow()
    private val _state = MutableStateFlow<SessionState>(SessionState.Disconnected)
    val state: StateFlow<SessionState> = _state.asStateFlow()
    private val _devicesChanged = MutableStateFlow(0L)
    val devicesChanged: StateFlow<Long> = _devicesChanged.asStateFlow()
    private val _runtimeData = MutableStateFlow<BmsRuntimeData?>(null)
    val runtimeData = _runtimeData.asStateFlow()
    private val _config = MutableStateFlow<BmsConfig?>(null)
    val config = _config.asStateFlow()
    private val _deviceInfo = MutableStateFlow<BmsDeviceInfo?>(null)
    val deviceInfo = _deviceInfo.asStateFlow()
    private val _faultInfo = MutableStateFlow<BmsFaultInfo?>(null)
    val faultInfo = _faultInfo.asStateFlow()
    private val _systemLog = MutableStateFlow<BmsSystemLog?>(null)
    val systemLog = _systemLog.asStateFlow()
    private val _sessionId = MutableStateFlow<String?>(null)
    val sessionId = _sessionId.asStateFlow()
    private val _isConnected = MutableStateFlow(false)
    val isConnected = _isConnected.asStateFlow()
    private val _isPolling = MutableStateFlow(false)
    val isPolling = _isPolling.asStateFlow()
    private val _lastDataTimestamp = MutableStateFlow(0L)
    val lastDataTimestamp = _lastDataTimestamp.asStateFlow()
    private val _dataAgeSeconds = MutableStateFlow<Long?>(null)
    val dataAgeSeconds = _dataAgeSeconds.asStateFlow()
    private val _loggingStatus = MutableStateFlow(LoggingStatus())
    val loggingStatus = _loggingStatus.asStateFlow()
    private val lifecycle = Mutex()
    @Volatile private var session: Session? = null
    private var reconnectTarget: ReconnectTarget? = null

    private inner class Session(val info: UsbDeviceInfo) {
        val job = SupervisorJob(runtime.scope.coroutineContext[Job])
        val scope = CoroutineScope(runtime.scope.coroutineContext + job)
        val loggingSession = LoggingSession()
        val logQueue = Channel<LogWork>(64)
        val pendingLogs = AtomicInteger()
        val transactions = Mutex()
        val exchange = FramedExchange(transport, runtime.monotonicMillis)
        var totalRequests = 0L
        var counter = 0
        var failures = 0
        @Volatile var lastRuntimeAt = runtime.monotonicMillis()
        @Volatile var hasRuntime = false
        @Volatile var connected = false
        fun nextCounter(): Int = counter.also { totalRequests++; counter = (counter + 1) and 0xFF }
    }

    private data class LogWork(val kind: LogKind, val action: suspend () -> Unit)

    private data class ReconnectTarget(val vendor: Int, val product: Int, val port: Int, val serial: String)

    init {
        runtime.scope.launch {
            state.collect { state ->
                val operation = when (state) {
                    SessionState.Disconnected -> "DISCONNECTED"
                    is SessionState.PermissionPending -> "PERMISSION_PENDING"
                    is SessionState.Connecting -> "CONNECTING"
                    is SessionState.Live -> "LIVE"
                    is SessionState.Stale -> "STALE"
                    is SessionState.Recovering -> "RECOVERING"
                }
                Diagnostics.record(DiagnosticCode.CONNECTION, operation)
            }
        }
        runtime.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                usbEvents.events.collect { event ->
                    _devicesChanged.value++
                    when (event) {
                        is UsbEvent.DeviceDetached -> {
                            val active = session
                            if (active?.info?.device?.deviceName == event.deviceName) {
                                active.job.cancel()
                                lifecycle.withLock {
                                    if (session === active) {
                                        shutdownLocked()
                                        _state.value = SessionState.Recovering("USB device removed")
                                    }
                                }
                            }
                        }
                        is UsbEvent.DeviceAttached -> runtime.scope.launch {
                            lifecycle.withLock {
                                val target = reconnectTarget
                                if (session == null && target != null) {
                                    try {
                                        val match = listDevices().filter {
                                            it.device.vendorId == target.vendor && it.device.productId == target.product &&
                                                it.port.portNumber == target.port && transport.serialNumber(it) == target.serial
                                        }.singleOrNull()?.takeIf { it.device.deviceName == event.deviceName }
                                        if (match != null) connectLocked(match)
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        report(error)
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    lifecycle.withLock {
                        reconnectTarget = null
                        shutdownLocked()
                    }
                }
            }
        }
    }

    fun listDevices(): List<UsbDeviceInfo> = transport.listSerialDevices()

    suspend fun connect(info: UsbDeviceInfo): Result<Unit> = lifecycle.withLock {
        val active = session
        if (active?.connected == true && active.job.isActive && active.info.key == info.key) {
            return@withLock Result.success(Unit)
        }
        reconnectTarget = null
        connectLocked(info)
    }

    private suspend fun connectLocked(info: UsbDeviceInfo): Result<Unit> {
        shutdownLocked()
        currentCoroutineContext().ensureActive()
        val active = Session(info)
        session = active
        try {
            active.scope.async {
                if (!transport.hasPermission(info)) {
                    _state.value = SessionState.PermissionPending(info.device.deviceName)
                    transport.requestPermission(info)
                }
                currentCoroutineContext().ensureActive()
                _state.value = SessionState.Connecting(info.device.deviceName)
                transport.open(info)
                currentCoroutineContext().ensureActive()
                active.lastRuntimeAt = runtime.monotonicMillis()
                active.connected = true
                _isConnected.value = true
                _sessionId.value = active.loggingSession.id
                val serial = transport.serialNumber(info)
                reconnectTarget = serial?.let {
                    ReconnectTarget(info.device.vendorId, info.device.productId, info.port.portNumber, it)
                }
            }.await()
            startPolling(active)
            return Result.success(Unit)
        } catch (error: CancellationException) {
            withContext(NonCancellable) { shutdownLocked() }
            throw error
        } catch (error: Exception) {
            withContext(NonCancellable) { shutdownLocked() }
            report(error)
            return Result.failure(error)
        }
    }

    suspend fun disconnect() {
        session?.job?.cancel()
        withContext(NonCancellable) {
            lifecycle.withLock {
                reconnectTarget = null
                shutdownLocked()
            }
        }
    }

    private suspend fun shutdownLocked() = withContext(NonCancellable) {
        val previous = session
        previous?.job?.cancelAndJoin()
        previous?.logQueue?.cancel()
        val abandoned = previous?.pendingLogs?.getAndSet(0) ?: 0
        if (abandoned > 0) _loggingStatus.update { it.copy(droppedBatches = it.droppedBatches + abandoned) }
        if (previous != null) transport.close()
        session = null
        _sessionId.value = null
        _isConnected.value = false
        _isPolling.value = false
        _runtimeData.value = null
        _config.value = null
        _deviceInfo.value = null
        _faultInfo.value = null
        _systemLog.value = null
        _lastDataTimestamp.value = 0
        _dataAgeSeconds.value = null
        _state.value = SessionState.Disconnected
    }

    private fun startPolling(active: Session) {
        _loggingStatus.value = LoggingStatus()
        startLogging(active)
        _isPolling.value = true
        active.scope.launch {
            try {
                val sequence = listOf(
                    FrameCode.RUNTIME_DATA, FrameCode.CONFIG_READ, FrameCode.DEVICE_INFO, FrameCode.FAULT_INFO,
                )
                var index = 0
                while (isActive) {
                    if (active.failures >= 5) {
                        _state.value = SessionState.Recovering("Retrying USB communication")
                        delay(2000)
                        active.failures = 0
                    }
                    val result = queryFrame(sequence[index])
                    active.failures = if (result.isFailure) active.failures + 1 else 0
                    index = (index + 1) % sequence.size
                    delay(100)
                }
            } finally {
                if (session === active) _isPolling.value = false
            }
        }
        active.scope.launch {
            var heartbeatAt = runtime.monotonicMillis()
            while (isActive) {
                delay(250)
                if (runtime.monotonicMillis() - heartbeatAt >= 60000) {
                    heartbeatAt = runtime.monotonicMillis()
                    Diagnostics.record(DiagnosticCode.HEARTBEAT, "USB_SESSION", value = active.totalRequests)
                }
                if (active.hasRuntime) {
                    _dataAgeSeconds.value = (runtime.monotonicMillis() - active.lastRuntimeAt) / 1000
                }
                if (_state.value !is SessionState.Recovering) updateFreshness(active)
            }
        }
    }

    private fun updateFreshness(active: Session) {
        val age = runtime.monotonicMillis() - active.lastRuntimeAt
        _state.value = when {
            age >= 2000 -> SessionState.Stale(active.info.device.deviceName)
            active.hasRuntime -> SessionState.Live(active.info.device.deviceName)
            else -> SessionState.Connecting(active.info.device.deviceName)
        }
    }

    private suspend fun <T> transaction(action: suspend (Session) -> T): Result<T> {
        val active = session ?: return Result.failure(IOException("Not connected"))
        val operation = active.scope.async {
            active.transactions.withLock {
                currentCoroutineContext().ensureActive()
                if (session !== active || !active.connected) throw IOException("Not connected")
                action(active)
            }
        }
        return try {
            Result.success(operation.await())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            report(error)
            Result.failure(error)
        } finally {
            withContext(NonCancellable) { operation.cancelAndJoin() }
        }
    }

    suspend fun queryFrame(code: FrameCode): Result<*> = if (code == FrameCode.CONFIG_WRITE) {
        Result.failure<Nothing>(IllegalArgumentException("Use writeConfig for configuration writes"))
    } else transaction { active ->
        val frame = active.exchange.exchange(FrameEncoder.buildQuery(code, active.nextCounter()), code)
        currentCoroutineContext().ensureActive()
        when (code) {
            FrameCode.RUNTIME_DATA -> RuntimeDataParser.parse(frame.data).also {
                _runtimeData.value = it
                active.lastRuntimeAt = runtime.monotonicMillis()
                active.hasRuntime = true
                _lastDataTimestamp.value = runtime.wallTimeMillis()
                _dataAgeSeconds.value = 0
                updateFreshness(active)
                _events.tryEmit(BmsEvent.RuntimeDataUpdated(it))
                log(active, LogKind.RUNTIME) { time -> dataLogRepository.logRuntimeData(it, active.loggingSession, time) }
            }
            FrameCode.CONFIG_READ -> ConfigParser.parse(frame.data).also {
                _config.value = it
                _events.tryEmit(BmsEvent.ConfigUpdated(it))
                log(active, LogKind.CONFIG) { time -> dataLogRepository.logConfig(it, active.loggingSession, time) }
            }
            FrameCode.DEVICE_INFO -> DeviceInfoParser.parse(frame.data).also {
                _deviceInfo.value = it
                _events.tryEmit(BmsEvent.DeviceInfoUpdated(it))
                log(active, LogKind.DEVICE) { time -> dataLogRepository.logDeviceInfo(it, active.loggingSession, time) }
            }
            FrameCode.FAULT_INFO -> FaultInfoParser.parse(frame.data).also {
                _faultInfo.value = it
                _events.tryEmit(BmsEvent.FaultInfoUpdated(it))
                log(active, LogKind.FAULT) { time -> dataLogRepository.logFaultInfo(it, active.loggingSession, time) }
            }
            FrameCode.SYSTEM_LOG -> SystemLogParser.parse(frame.data).also {
                _systemLog.value = it
                _events.tryEmit(BmsEvent.SystemLogUpdated(it))
                log(active, LogKind.SYSTEM) { time -> dataLogRepository.logSystemLog(it, active.loggingSession, time) }
            }
            FrameCode.CONFIG_WRITE -> frame
        }
    }

    suspend fun writeConfig(config: BmsConfig, expected: BmsConfig): Result<Unit> {
        Diagnostics.record(DiagnosticCode.WRITE_START, "CONFIG_WRITE")
        val desired = ConfigSchema.snapshot(config)
        val baseline = ConfigSchema.snapshot(expected)
        try {
            ConfigFieldValidator.requireValid(desired)
            require(desired.enableFlags.contentEquals(baseline.enableFlags)) { "Enable flags are read-only" }
        } catch (error: IllegalArgumentException) {
            Diagnostics.record(DiagnosticCode.WRITE_FAILED, "VALIDATION", error)
            return Result.failure(error)
        }
        return transaction { active ->
            suspend fun readConfig(): BmsConfig {
                val frame = active.exchange.exchange(
                    FrameEncoder.buildQuery(FrameCode.CONFIG_READ, active.nextCounter()), FrameCode.CONFIG_READ,
                )
                currentCoroutineContext().ensureActive()
                return ConfigParser.parse(frame.data).also {
                    _config.value = it
                    _events.tryEmit(BmsEvent.ConfigUpdated(it))
                    log(active, LogKind.CONFIG) { time -> dataLogRepository.logConfig(it, active.loggingSession, time) }
                }
            }
            val current = readConfig()
            val conflicts = ConfigSchema.differences(baseline, current)
            require(conflicts.isEmpty()) { "Configuration changed; reload before writing: ${conflicts.joinToString()}" }
            val request = FrameEncoder.buildConfigWrite(desired, active.nextCounter())
            try {
                active.exchange.exchange(request, FrameCode.CONFIG_WRITE)
                val readback = readConfig()
                val mismatches = ConfigSchema.differences(desired, readback)
                check(mismatches.isEmpty()) { "Readback differs: ${mismatches.joinToString()}" }
                Diagnostics.record(DiagnosticCode.WRITE_VERIFIED, "CONFIG_WRITE")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Diagnostics.record(DiagnosticCode.WRITE_FAILED, "READBACK", error)
                throw IOException("Write unverified; refresh before retrying. ${error.message}", error)
            }
        }
    }

    private fun startLogging(active: Session) {
        active.scope.launch {
            for (work in active.logQueue) {
                try {
                    work.action()
                    _loggingStatus.update { it.copy(errors = it.errors - work.kind) }
                } catch (error: CancellationException) {
                    if (work.kind != LogKind.CLEANUP) {
                        _loggingStatus.update { it.copy(droppedBatches = it.droppedBatches + 1) }
                    }
                    throw error
                } catch (error: Exception) {
                    val message = error.message ?: "Storage operation failed"
                    _loggingStatus.update {
                        it.copy(errors = it.errors + (work.kind to message),
                            droppedBatches = it.droppedBatches + if (work.kind == LogKind.CLEANUP) 0 else 1)
                    }
                    Diagnostics.record(DiagnosticCode.STORAGE_ERROR, work.kind.name, error)
                    _events.tryEmit(BmsEvent.Error("Data logging failed: $message"))
                } finally {
                    active.pendingLogs.decrementAndGet()
                }
            }
        }
        active.scope.launch {
            while (isActive) {
                log(active, LogKind.CLEANUP) { time -> dataLogRepository.cleanup(time) }
                delay(5 * 60 * 1000L)
            }
        }
    }

    private fun log(active: Session, kind: LogKind, action: suspend (Long) -> Unit) {
        val timestamp = runtime.wallTimeMillis()
        active.pendingLogs.incrementAndGet()
        if (active.logQueue.trySend(LogWork(kind) { action(timestamp) }).isFailure) {
            active.pendingLogs.decrementAndGet()
            Diagnostics.record(DiagnosticCode.LOG_DROPPED, kind.name)
            _loggingStatus.update {
                it.copy(errors = it.errors + (kind to "Logging queue is full or closed"),
                    droppedBatches = it.droppedBatches + 1)
            }
        }
    }

    private fun report(error: Exception) {
        Diagnostics.record(DiagnosticCode.USB_ERROR, "TRANSACTION", error)
        _events.tryEmit(BmsEvent.Error(error.message ?: "USB operation failed"))
    }
}
