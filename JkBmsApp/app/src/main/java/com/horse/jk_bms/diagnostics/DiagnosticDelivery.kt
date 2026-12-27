package com.horse.jk_bms.diagnostics

import org.json.JSONArray
import org.json.JSONObject

data class DiagnosticResponse(val status: Int, val body: String)

class DiagnosticDelivery(
    private val journal: DiagnosticJournal,
    private val send: (String) -> DiagnosticResponse,
) {
    fun uploadBatch(): Boolean {
        val events = journal.batch()
        if (events.isEmpty()) return true
        val body = JSONObject().put("events", JSONArray(events)).toString()
        require(body.toByteArray(Charsets.UTF_8).size <= 65536)
        val response = send(body)
        if (response.status != 202 || response.body.toByteArray(Charsets.UTF_8).size > 8192) return false
        val ids = runCatching {
            val accepted = JSONObject(response.body).getJSONArray("accepted")
            (0 until accepted.length()).map { accepted.getString(it) }.toSet()
        }.getOrNull() ?: return false
        if (ids != events.map { it.getString("id") }.toSet()) return false
        journal.acknowledge(ids)
        return true
    }
}
