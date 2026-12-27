package com.horse.jk_bms.data.repository

import java.security.MessageDigest
import java.util.UUID

class LoggingSession(val id: String = UUID.randomUUID().toString()) {
    internal var deviceId = "unidentified:$id"
    internal var lastRtc: Long? = null
    internal var rtcEpoch = 0L
}

internal fun fingerprint(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

data class RetentionPolicy(
    val ageMillis: Long = 7 * 24 * 60 * 60 * 1000L,
    val runtimeRows: Int = 1_000_000,
    val snapshotRows: Int = 10_000,
    val faultRows: Int = 50_000,
    val systemRows: Int = 10_000,
) {
    init {
        require(ageMillis > 0)
        require(listOf(runtimeRows, snapshotRows, faultRows, systemRows).all { it > 0 })
    }
}
