package com.horse.jk_bms.data.repository

import com.horse.jk_bms.data.local.dao.MaintenanceDao
import com.horse.jk_bms.data.local.dao.ConfigDao
import com.horse.jk_bms.data.local.dao.DeviceInfoDao
import com.horse.jk_bms.data.local.dao.FaultDao
import com.horse.jk_bms.data.local.dao.RuntimeDataDao
import com.horse.jk_bms.data.local.dao.SystemLogDao
import com.horse.jk_bms.data.local.entity.ConfigEntity
import com.horse.jk_bms.data.local.entity.DeviceInfoEntity
import com.horse.jk_bms.data.local.entity.FaultRecordEntity
import com.horse.jk_bms.data.local.entity.RuntimeDataEntity
import com.horse.jk_bms.data.local.entity.SystemLogEntity
import com.horse.jk_bms.data.local.entity.toEntity
import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.model.BmsDeviceInfo
import com.horse.jk_bms.model.BmsFaultInfo
import com.horse.jk_bms.model.BmsRuntimeData
import com.horse.jk_bms.model.BmsSystemLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DataLogRepository @Inject constructor(
    private val runtimeDataDao: RuntimeDataDao,
    private val configDao: ConfigDao,
    private val deviceInfoDao: DeviceInfoDao,
    private val faultDao: FaultDao,
    private val systemLogDao: SystemLogDao,
    private val maintenanceDao: MaintenanceDao,
) {
    private val writes = Mutex()

    suspend fun logRuntimeData(data: BmsRuntimeData, session: LoggingSession, timestamp: Long) =
        withContext(Dispatchers.IO) {
            writes.withLock {
                if (session.lastRtc?.let { data.rtcCounter < it } == true) session.rtcEpoch++
                session.lastRtc = data.rtcCounter
                runtimeDataDao.insert(data.toEntity().copy(
                    timestamp = timestamp, sessionId = session.id, deviceId = session.deviceId,
                ))
                Unit
            }
        }

    suspend fun logConfig(config: BmsConfig, session: LoggingSession, timestamp: Long) = withContext(Dispatchers.IO) {
        writes.withLock {
            val entity = config.toEntity().copy(timestamp = timestamp, sessionId = session.id, deviceId = session.deviceId)
            val previous = configDao.getLatestForSession(session.id, session.deviceId)
            if (entity.copy(id = 0, timestamp = 0) != previous?.copy(id = 0, timestamp = 0)) configDao.insert(entity)
            Unit
        }
    }

    suspend fun logDeviceInfo(info: BmsDeviceInfo, session: LoggingSession, timestamp: Long) = withContext(Dispatchers.IO) {
        writes.withLock {
            val serial = info.deviceSN.trim()
            if (serial.length in 2..64 && serial.any { it != '0' } && serial.all { it.code in 33..126 } &&
                serial.lowercase() !in setOf("unknown", "n/a")) {
                val identity = "reported:" + fingerprint(info.manuDeviceID.trim() + "\u0000" + serial)
                if (session.deviceId != identity) {
                    if (session.deviceId.startsWith("unidentified:")) {
                        maintenanceDao.identifySession(session.id, session.deviceId, identity)
                    } else {
                        session.rtcEpoch++
                        session.lastRtc = null
                    }
                    session.deviceId = identity
                }
            }
            val entity = info.toEntity().copy(timestamp = timestamp, sessionId = session.id, deviceId = session.deviceId)
            val previous = deviceInfoDao.getLatestForSession(session.id, session.deviceId)
            if (entity.copy(id = 0, timestamp = 0, oddRunTime = 0) !=
                previous?.copy(id = 0, timestamp = 0, oddRunTime = 0)) deviceInfoDao.insert(entity)
            Unit
        }
    }

    suspend fun logFaultInfo(info: BmsFaultInfo, session: LoggingSession, timestamp: Long) = withContext(Dispatchers.IO) {
        writes.withLock {
            val entities = info.records.mapIndexed { offset, record ->
                val index = (info.beginIndex + offset) and 0xFFFF
                val content = record.toEntity().copy(timestamp = 0)
                content.copy(
                    timestamp = timestamp, sessionId = session.id, deviceId = session.deviceId,
                    sourceIndex = index, rtcEpoch = session.rtcEpoch,
                    eventKey = "${session.rtcEpoch}:$index:${fingerprint(content.toString())}",
                )
            }
            if (entities.isNotEmpty()) faultDao.insertAll(entities)
            Unit
        }
    }

    suspend fun logSystemLog(log: BmsSystemLog, session: LoggingSession, timestamp: Long) = withContext(Dispatchers.IO) {
        writes.withLock {
            val entity = log.toEntity().copy(timestamp = timestamp, sessionId = session.id, deviceId = session.deviceId)
            val previous = systemLogDao.getLatestForSession(session.id, session.deviceId)
            if (entity.copy(id = 0, timestamp = 0) != previous?.copy(id = 0, timestamp = 0)) systemLogDao.insert(entity)
            Unit
        }
    }

    suspend fun getRuntimeDataRange(from: Long): List<RuntimeDataEntity> = withContext(Dispatchers.IO) {
        runtimeDataDao.getRange(from)
    }

    suspend fun getLatestRuntimeData(): RuntimeDataEntity? = withContext(Dispatchers.IO) {
        runtimeDataDao.getLatest()
    }

    suspend fun getLatestConfig(): ConfigEntity? = withContext(Dispatchers.IO) {
        configDao.getLatest()
    }

    suspend fun getLatestDeviceInfo(): DeviceInfoEntity? = withContext(Dispatchers.IO) {
        deviceInfoDao.getLatest()
    }

    suspend fun getAllFaults(): List<FaultRecordEntity> = withContext(Dispatchers.IO) {
        faultDao.getAll()
    }

    suspend fun getAllConfigs(): List<ConfigEntity> = withContext(Dispatchers.IO) {
        configDao.getAll()
    }

    suspend fun getAllDeviceInfo(): List<DeviceInfoEntity> = withContext(Dispatchers.IO) {
        deviceInfoDao.getAll()
    }

    suspend fun getAllSystemLogs(): List<SystemLogEntity> = withContext(Dispatchers.IO) {
        systemLogDao.getAll()
    }

    suspend fun getRuntimeDataCount(): Int = withContext(Dispatchers.IO) {
        runtimeDataDao.count()
    }

    suspend fun cleanup(now: Long = System.currentTimeMillis(), policy: RetentionPolicy = RetentionPolicy()) =
        withContext(Dispatchers.IO) {
            writes.withLock {
                maintenanceDao.prune(
                    now - policy.ageMillis, policy.runtimeRows, policy.snapshotRows, policy.faultRows, policy.systemRows,
                )
            }
        }
}
