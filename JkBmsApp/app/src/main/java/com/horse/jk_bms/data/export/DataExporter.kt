package com.horse.jk_bms.data.export

import android.util.Base64
import java.security.MessageDigest
import com.horse.jk_bms.data.repository.DataLogRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

internal fun exportDeviceId(id: String): String {
    if (id.isBlank()) return ""
    val digest = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
    return "device-" + Base64.encodeToString(digest, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
}

enum class ExportFormat(val mime: String) { CSV("text/csv"), JSON("application/json") }

@Singleton
class DataExporter @Inject constructor(private val repository: DataLogRepository) {
    private fun prepare(directory: File) {
        directory.mkdirs()
        val cutoff = System.currentTimeMillis() - 86400000L
        directory.listFiles()?.filter { it.name.startsWith("jk-bms-") && it.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    suspend fun exportRuntimeData(fromTimestamp: Long, format: ExportFormat, outputDir: File): File =
        withContext(Dispatchers.IO) {
            prepare(outputDir)
            val file = File(outputDir, "jk-bms-runtime-${UUID.randomUUID()}.${format.name.lowercase()}")
            val partial = File(outputDir, file.name + ".part")
            try {
                val (upper, expected) = repository.runtimeWindow(fromTimestamp)
                var after = 0L
                partial.bufferedWriter().use { writer ->
                    if (format == ExportFormat.CSV) writer.appendLine(CsvFormatter.header)
                    else writer.write("{\"schema_version\":2,\"kind\":\"runtime\",\"rows\":[")
                    var written = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val page = repository.runtimePage(fromTimestamp, upper, after)
                        if (page.isEmpty()) break
                        for (entry in page) {
                            if (format == ExportFormat.CSV) writer.appendLine(CsvFormatter.runtimeRow(entry))
                            else {
                                if (written > 0) writer.write(",")
                                writer.write(JsonFormatter.runtimeRow(entry).toString())
                            }
                            written++
                        }
                        after = page.last().id
                    }
                    check(written == expected) { "History changed during export. Please retry." }
                    if (format == ExportFormat.JSON) writer.write("]}")
                }
                coroutineContext.ensureActive()
                check(partial.renameTo(file))
                file
            } finally { partial.delete() }
        }

    suspend fun exportFaults(outputDir: File, format: ExportFormat): File = withContext(Dispatchers.IO) {
        prepare(outputDir)
        val file = File(outputDir, "jk-bms-faults-${UUID.randomUUID()}.${format.name.lowercase()}")
        val partial = File(outputDir, file.name + ".part")
        try {
            val (upper, expected) = repository.faultWindow()
            var after = 0L
            partial.bufferedWriter().use { writer ->
                if (format == ExportFormat.CSV) writer.appendLine(
                    "schema_version,observed_timestamp_ms,observed_timestamp_utc,device_id,session_id,bms_rtc_count,log_code,max_cell,min_cell,max_voltage_V,min_voltage_V,pack_voltage_V,current_A,id,source_index,rtc_epoch,remaining_capacity_Ah,full_charge_capacity_Ah,max_temp_C,min_temp_C,mos_temp_C,heat_current_A")
                else writer.write("{\"schema_version\":2,\"kind\":\"faults\",\"rows\":[")
                var written = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val page = repository.faultPage(after, upper)
                    if (page.isEmpty()) break
                    for (entry in page) {
                        if (format == ExportFormat.CSV) writer.appendLine(listOf(
                            2, entry.timestamp, CsvFormatter.utc(entry.timestamp), exportDeviceId(entry.deviceId), entry.sessionId, entry.rtcCount, entry.logCode,
                            entry.maxVolCellNo, entry.minVolCellNo, entry.volCellMax, entry.volCellMin, entry.volBat,
                            entry.curBat, entry.id, entry.sourceIndex, entry.rtcEpoch.takeIf { entry.sourceIndex != null },
                            entry.socCapRemain, entry.socFullChargeCap, entry.maxTemp, entry.minTemp, entry.tempMos,
                            entry.heatCurrent).joinToString(",") { CsvFormatter.escape(it) })
                        else {
                            if (written > 0) writer.write(",")
                            writer.write(JsonFormatter.faultRow(entry).toString())
                        }
                        written++
                    }
                    after = page.last().id
                }
                check(written == expected) { "History changed during export. Please retry." }
                if (format == ExportFormat.JSON) writer.write("]}")
            }
            coroutineContext.ensureActive()
            check(partial.renameTo(file))
            file
        } finally { partial.delete() }
    }
}
