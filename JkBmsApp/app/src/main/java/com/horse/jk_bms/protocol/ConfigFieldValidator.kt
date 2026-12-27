package com.horse.jk_bms.protocol

import com.horse.jk_bms.model.BmsConfig

object ConfigFieldValidator {
    fun validateAll(config: BmsConfig): Map<String, Boolean> = buildMap {
        put("cellConWireRes", config.cellConWireRes.size == 32)
        put("switchStatus", config.switchStatus.size == 16)
        put("enableFlags", config.enableFlags.size == 9)
        ConfigSchema.fields.forEach { field -> put(field.name, field.isValid(config)) }
        fun ordered(lower: String, upper: String) {
            val valid = runCatching {
                ConfigSchema.byName.getValue(lower).raw(config) <= ConfigSchema.byName.getValue(upper).raw(config)
            }.getOrDefault(false)
            if (!valid) {
                put(lower, false)
                put(upper, false)
            }
        }
        ordered("volCellUV", "volCellUVPR")
        ordered("volCellUVPR", "volCellOVPR")
        ordered("volCellOVPR", "volCellOV")
        ordered("volSOCP0", "volSOCP100")
        ordered("volCellRFV", "volCellRCV")
        ordered("tmpBatCOTPR", "tmpBatCOT")
        ordered("tmpBatDcOTPR", "tmpBatDcOT")
        ordered("tmpBatCUT", "tmpBatCUTPR")
        ordered("tmpMosOTPR", "tmpMosOT")
        ordered("tmpStartHeating", "tmpStopHeating")
        ordered("tmpBatDCHUT", "tmpBatDCHUTPR")
    }

    fun requireValid(config: BmsConfig) {
        val invalid = validateAll(config).filterValues { !it }.keys
        require(invalid.isEmpty()) { "Invalid configuration: ${invalid.joinToString()}" }
    }
}
