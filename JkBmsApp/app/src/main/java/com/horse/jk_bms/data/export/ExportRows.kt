package com.horse.jk_bms.data.export

import com.horse.jk_bms.data.local.Converters
import com.horse.jk_bms.data.local.entity.FaultRecordEntity
import com.horse.jk_bms.data.local.entity.RuntimeDataEntity
import org.json.JSONObject
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal class ExportRows(private val out: Writer, private val header: List<String>, format: ExportFormat) {
    private val json = format == ExportFormat.JSON
    private val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private var first = true

    init {
        out.write(if (json) "[" else header.joinToString(",") + "\r\n")
    }

    fun runtime(e: RuntimeDataEntity): List<Any?> = with(e) {
        listOf(id, utc.format(timestamp), sessionId, deviceId, batVol, batCurrent, batWatt, soc, soh, batteryType,
            socCycleCount, tempMos, batTemp1, batTemp2, batTemp3, batTemp4, batTemp5,
            Converters.toFloatArray(cellVoltages).count { it > 0f }, celMaxVol, celMinVol, cellVolAve, maxVoltDelta,
            socCapabilityRemain, socFullChargeCapacity, heatingStatus, chargeStatus, dischargeStatus,
            cellWireResStat?.let { Converters.toBooleanArray(it).joinToString("") { bit -> if (bit) "1" else "0" } },
            enableFlags)
    }

    fun fault(e: FaultRecordEntity): List<Any?> = with(e) {
        listOf(id, utc.format(timestamp), sessionId, deviceId, sourceIndex, rtcEpoch.takeIf { sourceIndex != null },
            rtcCount, logCode, maxVolCellNo, minVolCellNo, volCellMax, volCellMin, volBat, curBat, socCapRemain,
            socFullChargeCap, maxTemp, minTemp, tempMos, heatCurrent)
    }

    fun write(values: List<Any?>) {
        check(header.size == values.size)
        if (json) {
            if (!first) out.write(",")
            first = false
            val row = JSONObject()
            header.forEachIndexed { i, key -> row.put(key, values[i] ?: JSONObject.NULL) }
            out.write(row.toString())
        } else {
            out.write(values.joinToString(",") {
                when (it) {
                    null -> ""
                    is String -> "\"" + it.replace("\"", "\"\"") + "\""
                    else -> it.toString()
                }
            })
            out.write("\r\n")
        }
    }

    fun finish() {
        if (json) out.write("]")
    }

    companion object {
        private val common = listOf("id", "timestamp_utc", "session_id", "device_id")
        val runtimeHeader = common + listOf("battery_voltage_v", "current_a", "power_w", "soc_pct", "soh_pct",
            "battery_type", "cycle_count", "mos_temp_c", "bat_temp1_c", "bat_temp2_c", "bat_temp3_c", "bat_temp4_c",
            "bat_temp5_c", "active_cells", "max_volt_cell", "min_volt_cell", "avg_cell_voltage_v", "max_volt_delta_v",
            "remaining_capacity_ah", "full_charge_capacity_ah", "heating_status", "charge_status", "discharge_status",
            "wire_status_bits", "enable_flags_base64")
        val faultHeader = common + listOf("source_index", "rtc_epoch", "rtc_count_s", "log_code", "max_vol_cell",
            "min_vol_cell", "cell_max_v", "cell_min_v", "battery_voltage_v", "current_a", "remaining_capacity_ah",
            "full_charge_capacity_ah", "max_temp_c", "min_temp_c", "mos_temp_c", "heat_current_a")
    }
}
