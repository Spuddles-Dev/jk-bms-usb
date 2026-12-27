package com.horse.jk_bms.protocol

import com.horse.jk_bms.model.BmsConfig
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToLong

data class ConfigField(
    val name: String,
    val label: String,
    val unit: String,
    val writeOffset: Int,
    val readOffset: Int,
    val size: Int,
    val signed: Boolean,
    val factor: Int,
    val min: Double,
    val max: Double,
    val value: (BmsConfig) -> Double,
    private val replace: (BmsConfig, Double) -> BmsConfig,
) {
    private fun decoded(raw: Long): Double = if (factor == 1) raw.toDouble()
        else (raw.toFloat() * (1f / factor)).toDouble()

    fun raw(config: BmsConfig): Long {
        val number = value(config)
        require(number.isFinite()) { "$label must be finite" }
        val saved = config.rawValues[name]
        if (saved != null && decoded(saved) == number) return saved
        return (number * factor).roundToLong()
    }

    fun isValid(config: BmsConfig): Boolean = runCatching {
        val number = value(config)
        val units = raw(config)
        val inRange = units.toDouble() / factor in min..max
        val tolerance = if (factor == 1) 0.0 else Math.ulp(number.toFloat()).toDouble() * factor / 2 + 0.00001
        inRange && (config.rawValues[name]?.let { decoded(it) == number } == true ||
            abs(number * factor - units) <= tolerance)
    }.getOrDefault(false)

    fun parse(text: String): Long? = runCatching {
        require(text.matches(Regex("[+-]?[0-9]+([.,][0-9]+)?")))
        val number = BigDecimal(text.replace(',', '.'))
        require(number >= BigDecimal.valueOf(min) && number <= BigDecimal.valueOf(max))
        number.multiply(BigDecimal.valueOf(factor.toLong())).longValueExact()
    }.getOrNull()

    fun text(config: BmsConfig): String = BigDecimal.valueOf(raw(config))
        .divide(BigDecimal.valueOf(factor.toLong()), 3, RoundingMode.UNNECESSARY)
        .stripTrailingZeros().toPlainString()

    fun withRaw(config: BmsConfig, units: Long): BmsConfig =
        replace(config, decoded(units)).copy(rawValues = config.rawValues + (name to units))

    fun readRaw(data: ByteArray): Long = when {
        size == 1 && signed -> FieldDecoder.readI8(data, readOffset).toLong()
        size == 1 -> FieldDecoder.readU8(data, readOffset).toLong()
        signed -> FieldDecoder.readI32(data, readOffset).toLong()
        else -> FieldDecoder.readU32(data, readOffset)
    }

    fun write(data: ByteArray, config: BmsConfig) {
        val units = raw(config)
        when {
            size == 1 && signed -> FieldEncoder.writeI8(data, writeOffset, units.toInt())
            size == 1 -> FieldEncoder.writeU8(data, writeOffset, units.toInt())
            signed -> FieldEncoder.writeI32(data, writeOffset, units.toInt())
            else -> FieldEncoder.writeU32(data, writeOffset, units)
        }
    }
}

object ConfigSchema {
    val fields: List<ConfigField> = listOf(
        ConfigField("volSmartSleep", "Vol. Smart Sleep", "V", 0, 0,
            4, false, 1000, 1.2, 4.4,
            { it.volSmartSleep.toDouble() }, { c, v -> c.copy(volSmartSleep = v.toFloat()) }),
        ConfigField("volCellUV", "Cell UVP", "V", 4, 4,
            4, false, 1000, 1.2, 4.4,
            { it.volCellUV.toDouble() }, { c, v -> c.copy(volCellUV = v.toFloat()) }),
        ConfigField("volCellUVPR", "Cell UVPR", "V", 8, 8,
            4, false, 1000, 1.2, 4.4,
            { it.volCellUVPR.toDouble() }, { c, v -> c.copy(volCellUVPR = v.toFloat()) }),
        ConfigField("volCellOV", "Cell OVP", "V", 12, 12,
            4, false, 1000, 1.2, 4.4,
            { it.volCellOV.toDouble() }, { c, v -> c.copy(volCellOV = v.toFloat()) }),
        ConfigField("volCellOVPR", "Cell OVPR", "V", 16, 16,
            4, false, 1000, 1.2, 4.4,
            { it.volCellOVPR.toDouble() }, { c, v -> c.copy(volCellOVPR = v.toFloat()) }),
        ConfigField("volBalanTrig", "Balance Trig. Volt.", "V", 20, 20,
            4, false, 1000, 0.003, 1.0,
            { it.volBalanTrig.toDouble() }, { c, v -> c.copy(volBalanTrig = v.toFloat()) }),
        ConfigField("volSOCP100", "SOC-100% Volt.", "V", 24, 24,
            4, false, 1000, 1.2, 4.4,
            { it.volSOCP100.toDouble() }, { c, v -> c.copy(volSOCP100 = v.toFloat()) }),
        ConfigField("volSOCP0", "SOC-0% Volt.", "V", 28, 28,
            4, false, 1000, 1.2, 4.4,
            { it.volSOCP0.toDouble() }, { c, v -> c.copy(volSOCP0 = v.toFloat()) }),
        ConfigField("volCellRCV", "Vol. Cell RCV", "V", 32, 32,
            4, false, 1000, 1.2, 4.4,
            { it.volCellRCV.toDouble() }, { c, v -> c.copy(volCellRCV = v.toFloat()) }),
        ConfigField("volCellRFV", "Vol. Cell RFV", "V", 36, 36,
            4, false, 1000, 1.2, 4.4,
            { it.volCellRFV.toDouble() }, { c, v -> c.copy(volCellRFV = v.toFloat()) }),
        ConfigField("volSysPwrOff", "Power Off Vol.", "V", 40, 40,
            4, false, 1000, 1.2, 4.4,
            { it.volSysPwrOff.toDouble() }, { c, v -> c.copy(volSysPwrOff = v.toFloat()) }),
        ConfigField("timBatCOC", "Continued Charge Curr.", "A", 44, 44,
            4, false, 1000, 1.0, 600.0,
            { it.timBatCOC.toDouble() }, { c, v -> c.copy(timBatCOC = v.toFloat()) }),
        ConfigField("timBatCOCPDly", "Charge OCP Delay", "s", 48, 48,
            4, false, 1, 2.0, 600.0,
            { it.timBatCOCPDly.toDouble() }, { c, v -> c.copy(timBatCOCPDly = v.toLong()) }),
        ConfigField("timBatCOCPRDly", "Charge OCPR Time", "s", 52, 52,
            4, false, 1, 2.0, 600.0,
            { it.timBatCOCPRDly.toDouble() }, { c, v -> c.copy(timBatCOCPRDly = v.toLong()) }),
        ConfigField("timBatDcOC", "Continued Discharge Curr.", "A", 56, 56,
            4, false, 1000, 1.0, 1200.0,
            { it.timBatDcOC.toDouble() }, { c, v -> c.copy(timBatDcOC = v.toFloat()) }),
        ConfigField("timBatDcOCPDly", "Discharge OCP Delay", "s", 60, 60,
            4, false, 1, 2.0, 600.0,
            { it.timBatDcOCPDly.toDouble() }, { c, v -> c.copy(timBatDcOCPDly = v.toLong()) }),
        ConfigField("timBatDcOCPRDly", "Discharge OCPR Time", "s", 64, 64,
            4, false, 1, 2.0, 600.0,
            { it.timBatDcOCPRDly.toDouble() }, { c, v -> c.copy(timBatDcOCPRDly = v.toLong()) }),
        ConfigField("timBatSCPRDly", "SCPR Time", "s", 68, 68,
            4, false, 1, 2.0, 600.0,
            { it.timBatSCPRDly.toDouble() }, { c, v -> c.copy(timBatSCPRDly = v.toLong()) }),
        ConfigField("curBalanMax", "Max Balance Cur.", "A", 72, 72,
            4, false, 1000, 0.3, 15.0,
            { it.curBalanMax.toDouble() }, { c, v -> c.copy(curBalanMax = v.toFloat()) }),
        ConfigField("tmpBatCOT", "Charge OTP", "℃", 76, 76,
            4, true, 10, 30.0, 80.0,
            { it.tmpBatCOT.toDouble() }, { c, v -> c.copy(tmpBatCOT = v.toFloat()) }),
        ConfigField("tmpBatCOTPR", "Charge OTPR", "℃", 80, 80,
            4, true, 10, 30.0, 80.0,
            { it.tmpBatCOTPR.toDouble() }, { c, v -> c.copy(tmpBatCOTPR = v.toFloat()) }),
        ConfigField("tmpBatDcOT", "Discharge OTP", "℃", 84, 84,
            4, true, 10, 30.0, 80.0,
            { it.tmpBatDcOT.toDouble() }, { c, v -> c.copy(tmpBatDcOT = v.toFloat()) }),
        ConfigField("tmpBatDcOTPR", "Discharge OTPR", "℃", 88, 88,
            4, true, 10, 30.0, 80.0,
            { it.tmpBatDcOTPR.toDouble() }, { c, v -> c.copy(tmpBatDcOTPR = v.toFloat()) }),
        ConfigField("tmpBatCUT", "Charge UTP", "℃", 92, 92,
            4, true, 10, -45.0, 20.0,
            { it.tmpBatCUT.toDouble() }, { c, v -> c.copy(tmpBatCUT = v.toFloat()) }),
        ConfigField("tmpBatCUTPR", "Charge UTPR", "℃", 96, 96,
            4, true, 10, -45.0, 20.0,
            { it.tmpBatCUTPR.toDouble() }, { c, v -> c.copy(tmpBatCUTPR = v.toFloat()) }),
        ConfigField("tmpMosOT", "MOS OTP", "℃", 100, 100,
            4, true, 10, 50.0, 110.0,
            { it.tmpMosOT.toDouble() }, { c, v -> c.copy(tmpMosOT = v.toFloat()) }),
        ConfigField("tmpMosOTPR", "MOS OTPR", "℃", 104, 104,
            4, true, 10, 50.0, 110.0,
            { it.tmpMosOTPR.toDouble() }, { c, v -> c.copy(tmpMosOTPR = v.toFloat()) }),
        ConfigField("cellCount", "Cell Count", "", 108, 108,
            4, false, 1, 2.0, 32.0,
            { it.cellCount.toDouble() }, { c, v -> c.copy(cellCount = v.toLong()) }),
        ConfigField("batChargeEn", "Charge Enabled", "", 112, 112,
            4, false, 1, 0.0, 1.0,
            { it.batChargeEn.toDouble() }, { c, v -> c.copy(batChargeEn = v.toLong()) }),
        ConfigField("batDischargeEn", "Discharge Enabled", "", 116, 116,
            4, false, 1, 0.0, 1.0,
            { it.batDischargeEn.toDouble() }, { c, v -> c.copy(batDischargeEn = v.toLong()) }),
        ConfigField("balanEn", "Balance Enabled", "", 120, 120,
            4, false, 1, 0.0, 1.0,
            { it.balanEn.toDouble() }, { c, v -> c.copy(balanEn = v.toLong()) }),
        ConfigField("capBatCell", "Battery Capacity", "Ah", 124, 124,
            4, false, 1000, 2.0, 20000.0,
            { it.capBatCell.toDouble() }, { c, v -> c.copy(capBatCell = v.toFloat()) }),
        ConfigField("scpDelay", "SCP Delay", "μs", 128, 128,
            4, false, 1, 0.0, 1000000.0,
            { it.scpDelay.toDouble() }, { c, v -> c.copy(scpDelay = v.toLong()) }),
        ConfigField("volStartBalan", "Start Balance Volt.", "V", 132, 132,
            4, false, 1000, 1.2, 4.25,
            { it.volStartBalan.toDouble() }, { c, v -> c.copy(volStartBalan = v.toFloat()) }),
        ConfigField("cellConWireRes[0]", "Wire resistance 1", "mΩ", 136, 136,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[0].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[0] = v.toFloat() }) }),
        ConfigField("cellConWireRes[1]", "Wire resistance 2", "mΩ", 140, 140,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[1].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[1] = v.toFloat() }) }),
        ConfigField("cellConWireRes[2]", "Wire resistance 3", "mΩ", 144, 144,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[2].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[2] = v.toFloat() }) }),
        ConfigField("cellConWireRes[3]", "Wire resistance 4", "mΩ", 148, 148,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[3].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[3] = v.toFloat() }) }),
        ConfigField("cellConWireRes[4]", "Wire resistance 5", "mΩ", 152, 152,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[4].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[4] = v.toFloat() }) }),
        ConfigField("cellConWireRes[5]", "Wire resistance 6", "mΩ", 156, 156,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[5].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[5] = v.toFloat() }) }),
        ConfigField("cellConWireRes[6]", "Wire resistance 7", "mΩ", 160, 160,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[6].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[6] = v.toFloat() }) }),
        ConfigField("cellConWireRes[7]", "Wire resistance 8", "mΩ", 164, 164,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[7].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[7] = v.toFloat() }) }),
        ConfigField("cellConWireRes[8]", "Wire resistance 9", "mΩ", 168, 168,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[8].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[8] = v.toFloat() }) }),
        ConfigField("cellConWireRes[9]", "Wire resistance 10", "mΩ", 172, 172,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[9].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[9] = v.toFloat() }) }),
        ConfigField("cellConWireRes[10]", "Wire resistance 11", "mΩ", 176, 176,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[10].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[10] = v.toFloat() }) }),
        ConfigField("cellConWireRes[11]", "Wire resistance 12", "mΩ", 180, 180,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[11].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[11] = v.toFloat() }) }),
        ConfigField("cellConWireRes[12]", "Wire resistance 13", "mΩ", 184, 184,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[12].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[12] = v.toFloat() }) }),
        ConfigField("cellConWireRes[13]", "Wire resistance 14", "mΩ", 188, 188,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[13].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[13] = v.toFloat() }) }),
        ConfigField("cellConWireRes[14]", "Wire resistance 15", "mΩ", 192, 192,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[14].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[14] = v.toFloat() }) }),
        ConfigField("cellConWireRes[15]", "Wire resistance 16", "mΩ", 196, 196,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[15].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[15] = v.toFloat() }) }),
        ConfigField("cellConWireRes[16]", "Wire resistance 17", "mΩ", 200, 200,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[16].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[16] = v.toFloat() }) }),
        ConfigField("cellConWireRes[17]", "Wire resistance 18", "mΩ", 204, 204,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[17].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[17] = v.toFloat() }) }),
        ConfigField("cellConWireRes[18]", "Wire resistance 19", "mΩ", 208, 208,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[18].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[18] = v.toFloat() }) }),
        ConfigField("cellConWireRes[19]", "Wire resistance 20", "mΩ", 212, 212,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[19].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[19] = v.toFloat() }) }),
        ConfigField("cellConWireRes[20]", "Wire resistance 21", "mΩ", 216, 216,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[20].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[20] = v.toFloat() }) }),
        ConfigField("cellConWireRes[21]", "Wire resistance 22", "mΩ", 220, 220,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[21].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[21] = v.toFloat() }) }),
        ConfigField("cellConWireRes[22]", "Wire resistance 23", "mΩ", 224, 224,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[22].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[22] = v.toFloat() }) }),
        ConfigField("cellConWireRes[23]", "Wire resistance 24", "mΩ", 228, 228,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[23].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[23] = v.toFloat() }) }),
        ConfigField("cellConWireRes[24]", "Wire resistance 25", "mΩ", 232, 232,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[24].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[24] = v.toFloat() }) }),
        ConfigField("cellConWireRes[25]", "Wire resistance 26", "mΩ", 236, 236,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[25].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[25] = v.toFloat() }) }),
        ConfigField("cellConWireRes[26]", "Wire resistance 27", "mΩ", 240, 240,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[26].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[26] = v.toFloat() }) }),
        ConfigField("cellConWireRes[27]", "Wire resistance 28", "mΩ", 244, 244,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[27].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[27] = v.toFloat() }) }),
        ConfigField("cellConWireRes[28]", "Wire resistance 29", "mΩ", 248, 248,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[28].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[28] = v.toFloat() }) }),
        ConfigField("cellConWireRes[29]", "Wire resistance 30", "mΩ", 252, 252,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[29].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[29] = v.toFloat() }) }),
        ConfigField("cellConWireRes[30]", "Wire resistance 31", "mΩ", 256, 256,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[30].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[30] = v.toFloat() }) }),
        ConfigField("cellConWireRes[31]", "Wire resistance 32", "mΩ", 260, 260,
            4, false, 1000, 0.0, 2000.0,
            { it.cellConWireRes[31].toDouble() }, { c, v -> c.copy(cellConWireRes = c.cellConWireRes.copyOf().also { it[31] = v.toFloat() }) }),
        ConfigField("devAddr", "Device Addr.", "", 264, 264,
            4, false, 1, 0.0, 65535.0,
            { it.devAddr.toDouble() }, { c, v -> c.copy(devAddr = v.toLong()) }),
        ConfigField("dischrgPreChrgT", "Dischrg. Pre. Chrg. T", "s", 268, 268,
            4, false, 1, 0.0, 300.0,
            { it.dischrgPreChrgT.toDouble() }, { c, v -> c.copy(dischrgPreChrgT = v.toLong()) }),
        ConfigField("currentRange", "Current Range", "A", 272, 272,
            4, false, 1000, 100.0, 2000.0,
            { it.currentRange.toDouble() }, { c, v -> c.copy(currentRange = v.toFloat()) }),
        ConfigField("tmpStartHeating", "TMP Start Heating", "℃", 278, 278,
            1, true, 1, -40.0, 100.0,
            { it.tmpStartHeating.toDouble() }, { c, v -> c.copy(tmpStartHeating = v.toInt()) }),
        ConfigField("tmpStopHeating", "TMP Stop Heating", "℃", 279, 279,
            1, true, 1, -40.0, 100.0,
            { it.tmpStopHeating.toDouble() }, { c, v -> c.copy(tmpStopHeating = v.toInt()) }),
        ConfigField("timeSmartSleep", "Time Smart Sleep", "h", 280, 280,
            1, false, 1, 1.0, 100.0,
            { it.timeSmartSleep.toDouble() }, { c, v -> c.copy(timeSmartSleep = v.toInt()) }),
        ConfigField("tmpBatDCHUT", "Discharge UTP", "℃", 281, 290,
            1, true, 1, -40.0, 100.0,
            { it.tmpBatDCHUT.toDouble() }, { c, v -> c.copy(tmpBatDCHUT = v.toInt()) }),
        ConfigField("tmpBatDCHUTPR", "Discharge UTPR", "℃", 282, 291,
            1, true, 1, -40.0, 100.0,
            { it.tmpBatDCHUTPR.toDouble() }, { c, v -> c.copy(tmpBatDCHUTPR = v.toInt()) }),
    )
    val byName = fields.associateBy { it.name }

    fun differences(expected: BmsConfig, actual: BmsConfig): List<String> = buildList {
        fields.filter { it.raw(expected) != it.raw(actual) }.forEach { add(it.name) }
        if (!expected.switchStatus.contentEquals(actual.switchStatus)) add("switchStatus")
    }

    fun snapshot(config: BmsConfig): BmsConfig = config.copy(
        cellConWireRes = config.cellConWireRes.copyOf(),
        switchStatus = config.switchStatus.copyOf(),
        enableFlags = config.enableFlags.copyOf(),
        rawValues = config.rawValues.toMap(),
    )
}
