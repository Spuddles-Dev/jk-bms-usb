package com.horse.jk_bms.model

data class BmsConfig(
    val volSmartSleep: Float = 0f,
    val volCellUV: Float = 0f,
    val volCellUVPR: Float = 0f,
    val volCellOV: Float = 0f,
    val volCellOVPR: Float = 0f,
    val volBalanTrig: Float = 0f,
    val volSOCP100: Float = 0f,
    val volSOCP0: Float = 0f,
    val volCellRCV: Float = 0f,
    val volCellRFV: Float = 0f,
    val volSysPwrOff: Float = 0f,
    val timBatCOC: Float = 0f,
    val timBatCOCPDly: Long = 0,
    val timBatCOCPRDly: Long = 0,
    val timBatDcOC: Float = 0f,
    val timBatDcOCPDly: Long = 0,
    val timBatDcOCPRDly: Long = 0,
    val timBatSCPRDly: Long = 0,
    val curBalanMax: Float = 0f,
    val tmpBatCOT: Float = 0f,
    val tmpBatCOTPR: Float = 0f,
    val tmpBatDcOT: Float = 0f,
    val tmpBatDcOTPR: Float = 0f,
    val tmpBatCUT: Float = 0f,
    val tmpBatCUTPR: Float = 0f,
    val tmpMosOT: Float = 0f,
    val tmpMosOTPR: Float = 0f,
    val cellCount: Long = 0,
    val batChargeEn: Long = 0,
    val batDischargeEn: Long = 0,
    val balanEn: Long = 0,
    val capBatCell: Float = 0f,
    val scpDelay: Long = 0,
    val volStartBalan: Float = 0f,
    val cellConWireRes: FloatArray = FloatArray(32),
    val devAddr: Long = 0,
    val dischrgPreChrgT: Long = 0,
    val currentRange: Float = 0f,
    val switchStatus: BooleanArray = BooleanArray(16),
    val tmpStartHeating: Int = 0,
    val tmpStopHeating: Int = 0,
    val timeSmartSleep: Int = 0,
    val enableFlags: ByteArray = ByteArray(9),
    val tmpBatDCHUT: Int = 0,
    val tmpBatDCHUTPR: Int = 0,
    internal val rawValues: Map<String, Long> = emptyMap(),
) {
    override fun equals(other: Any?): Boolean = this === other || (other is BmsConfig
        && volSmartSleep.toBits() == other.volSmartSleep.toBits()
        && volCellUV.toBits() == other.volCellUV.toBits()
        && volCellUVPR.toBits() == other.volCellUVPR.toBits()
        && volCellOV.toBits() == other.volCellOV.toBits()
        && volCellOVPR.toBits() == other.volCellOVPR.toBits()
        && volBalanTrig.toBits() == other.volBalanTrig.toBits()
        && volSOCP100.toBits() == other.volSOCP100.toBits()
        && volSOCP0.toBits() == other.volSOCP0.toBits()
        && volCellRCV.toBits() == other.volCellRCV.toBits()
        && volCellRFV.toBits() == other.volCellRFV.toBits()
        && volSysPwrOff.toBits() == other.volSysPwrOff.toBits()
        && timBatCOC.toBits() == other.timBatCOC.toBits()
        && timBatCOCPDly == other.timBatCOCPDly
        && timBatCOCPRDly == other.timBatCOCPRDly
        && timBatDcOC.toBits() == other.timBatDcOC.toBits()
        && timBatDcOCPDly == other.timBatDcOCPDly
        && timBatDcOCPRDly == other.timBatDcOCPRDly
        && timBatSCPRDly == other.timBatSCPRDly
        && curBalanMax.toBits() == other.curBalanMax.toBits()
        && tmpBatCOT.toBits() == other.tmpBatCOT.toBits()
        && tmpBatCOTPR.toBits() == other.tmpBatCOTPR.toBits()
        && tmpBatDcOT.toBits() == other.tmpBatDcOT.toBits()
        && tmpBatDcOTPR.toBits() == other.tmpBatDcOTPR.toBits()
        && tmpBatCUT.toBits() == other.tmpBatCUT.toBits()
        && tmpBatCUTPR.toBits() == other.tmpBatCUTPR.toBits()
        && tmpMosOT.toBits() == other.tmpMosOT.toBits()
        && tmpMosOTPR.toBits() == other.tmpMosOTPR.toBits()
        && cellCount == other.cellCount
        && batChargeEn == other.batChargeEn
        && batDischargeEn == other.batDischargeEn
        && balanEn == other.balanEn
        && capBatCell.toBits() == other.capBatCell.toBits()
        && scpDelay == other.scpDelay
        && volStartBalan.toBits() == other.volStartBalan.toBits()
        && cellConWireRes.contentEquals(other.cellConWireRes)
        && devAddr == other.devAddr
        && dischrgPreChrgT == other.dischrgPreChrgT
        && currentRange.toBits() == other.currentRange.toBits()
        && switchStatus.contentEquals(other.switchStatus)
        && tmpStartHeating == other.tmpStartHeating
        && tmpStopHeating == other.tmpStopHeating
        && timeSmartSleep == other.timeSmartSleep
        && enableFlags.contentEquals(other.enableFlags)
        && tmpBatDCHUT == other.tmpBatDCHUT
        && tmpBatDCHUTPR == other.tmpBatDCHUTPR
        && rawValues == other.rawValues)

    override fun hashCode(): Int {
        var result = 1
        result = 31 * result + volSmartSleep.hashCode()
        result = 31 * result + volCellUV.hashCode()
        result = 31 * result + volCellUVPR.hashCode()
        result = 31 * result + volCellOV.hashCode()
        result = 31 * result + volCellOVPR.hashCode()
        result = 31 * result + volBalanTrig.hashCode()
        result = 31 * result + volSOCP100.hashCode()
        result = 31 * result + volSOCP0.hashCode()
        result = 31 * result + volCellRCV.hashCode()
        result = 31 * result + volCellRFV.hashCode()
        result = 31 * result + volSysPwrOff.hashCode()
        result = 31 * result + timBatCOC.hashCode()
        result = 31 * result + timBatCOCPDly.hashCode()
        result = 31 * result + timBatCOCPRDly.hashCode()
        result = 31 * result + timBatDcOC.hashCode()
        result = 31 * result + timBatDcOCPDly.hashCode()
        result = 31 * result + timBatDcOCPRDly.hashCode()
        result = 31 * result + timBatSCPRDly.hashCode()
        result = 31 * result + curBalanMax.hashCode()
        result = 31 * result + tmpBatCOT.hashCode()
        result = 31 * result + tmpBatCOTPR.hashCode()
        result = 31 * result + tmpBatDcOT.hashCode()
        result = 31 * result + tmpBatDcOTPR.hashCode()
        result = 31 * result + tmpBatCUT.hashCode()
        result = 31 * result + tmpBatCUTPR.hashCode()
        result = 31 * result + tmpMosOT.hashCode()
        result = 31 * result + tmpMosOTPR.hashCode()
        result = 31 * result + cellCount.hashCode()
        result = 31 * result + batChargeEn.hashCode()
        result = 31 * result + batDischargeEn.hashCode()
        result = 31 * result + balanEn.hashCode()
        result = 31 * result + capBatCell.hashCode()
        result = 31 * result + scpDelay.hashCode()
        result = 31 * result + volStartBalan.hashCode()
        result = 31 * result + cellConWireRes.contentHashCode()
        result = 31 * result + devAddr.hashCode()
        result = 31 * result + dischrgPreChrgT.hashCode()
        result = 31 * result + currentRange.hashCode()
        result = 31 * result + switchStatus.contentHashCode()
        result = 31 * result + tmpStartHeating.hashCode()
        result = 31 * result + tmpStopHeating.hashCode()
        result = 31 * result + timeSmartSleep.hashCode()
        result = 31 * result + enableFlags.contentHashCode()
        result = 31 * result + tmpBatDCHUT.hashCode()
        result = 31 * result + tmpBatDCHUTPR.hashCode()
        return 31 * result + rawValues.hashCode()
    }
}
