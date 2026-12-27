package com.horse.jk_bms.model

enum class LogKind(val label: String) {
    RUNTIME("Runtime"), CONFIG("Configuration"), DEVICE("Device info"), FAULT("Fault history"),
    SYSTEM("System logs"), CLEANUP("Retention"),
}

data class LoggingStatus(
    val errors: Map<LogKind, String> = emptyMap(),
    val droppedBatches: Long = 0,
) {
    val isDegraded: Boolean get() = errors.isNotEmpty() || droppedBatches > 0
}
