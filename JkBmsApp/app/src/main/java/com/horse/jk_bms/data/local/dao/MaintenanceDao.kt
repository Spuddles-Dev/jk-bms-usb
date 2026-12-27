package com.horse.jk_bms.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

@Dao
interface MaintenanceDao {
    @Query("DELETE FROM runtime_data WHERE timestamp < :cutoff")
    suspend fun pruneRuntimeDataAge(cutoff: Long)

    @Query("DELETE FROM runtime_data WHERE id IN (SELECT id FROM runtime_data ORDER BY id DESC LIMIT -1 OFFSET :limit)")
    suspend fun pruneRuntimeDataCount(limit: Int)

    @Query("UPDATE runtime_data SET deviceId = :deviceId WHERE sessionId = :sessionId AND deviceId = :previousId")
    suspend fun identifyRuntimeData(sessionId: String, previousId: String, deviceId: String)

    @Query("DELETE FROM config WHERE timestamp < :cutoff")
    suspend fun pruneConfigAge(cutoff: Long)

    @Query("DELETE FROM config WHERE id IN (SELECT id FROM config ORDER BY id DESC LIMIT -1 OFFSET :limit)")
    suspend fun pruneConfigCount(limit: Int)

    @Query("UPDATE config SET deviceId = :deviceId WHERE sessionId = :sessionId AND deviceId = :previousId")
    suspend fun identifyConfig(sessionId: String, previousId: String, deviceId: String)

    @Query("DELETE FROM device_info WHERE timestamp < :cutoff")
    suspend fun pruneDeviceInfoAge(cutoff: Long)

    @Query("DELETE FROM device_info WHERE id IN (SELECT id FROM device_info ORDER BY id DESC LIMIT -1 OFFSET :limit)")
    suspend fun pruneDeviceInfoCount(limit: Int)

    @Query("UPDATE device_info SET deviceId = :deviceId WHERE sessionId = :sessionId AND deviceId = :previousId")
    suspend fun identifyDeviceInfo(sessionId: String, previousId: String, deviceId: String)

    @Query("DELETE FROM fault_record WHERE timestamp < :cutoff")
    suspend fun pruneFaultRecordAge(cutoff: Long)

    @Query("DELETE FROM fault_record WHERE id IN (SELECT id FROM fault_record ORDER BY id DESC LIMIT -1 OFFSET :limit)")
    suspend fun pruneFaultRecordCount(limit: Int)

    @Query("UPDATE fault_record SET deviceId = :deviceId WHERE sessionId = :sessionId AND deviceId = :previousId")
    suspend fun identifyFaultRecord(sessionId: String, previousId: String, deviceId: String)

    @Query("DELETE FROM system_log WHERE timestamp < :cutoff")
    suspend fun pruneSystemLogAge(cutoff: Long)

    @Query("DELETE FROM system_log WHERE id IN (SELECT id FROM system_log ORDER BY id DESC LIMIT -1 OFFSET :limit)")
    suspend fun pruneSystemLogCount(limit: Int)

    @Query("UPDATE system_log SET deviceId = :deviceId WHERE sessionId = :sessionId AND deviceId = :previousId")
    suspend fun identifySystemLog(sessionId: String, previousId: String, deviceId: String)

    @Transaction
    suspend fun identifySession(sessionId: String, previousId: String, deviceId: String) {
        identifyRuntimeData(sessionId, previousId, deviceId)
        identifyConfig(sessionId, previousId, deviceId)
        identifyDeviceInfo(sessionId, previousId, deviceId)
        identifyFaultRecord(sessionId, previousId, deviceId)
        identifySystemLog(sessionId, previousId, deviceId)
    }

    @Transaction
    suspend fun prune(cutoff: Long, runtimeLimit: Int, snapshotLimit: Int, faultLimit: Int, systemLimit: Int) {
        require(listOf(runtimeLimit, snapshotLimit, faultLimit, systemLimit).all { it > 0 })
        pruneRuntimeDataAge(cutoff)
        pruneConfigAge(cutoff)
        pruneDeviceInfoAge(cutoff)
        pruneFaultRecordAge(cutoff)
        pruneSystemLogAge(cutoff)
        pruneRuntimeDataCount(runtimeLimit)
        pruneConfigCount(snapshotLimit)
        pruneDeviceInfoCount(snapshotLimit)
        pruneFaultRecordCount(faultLimit)
        pruneSystemLogCount(systemLimit)
    }
}
