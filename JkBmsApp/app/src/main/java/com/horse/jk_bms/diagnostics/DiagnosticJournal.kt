package com.horse.jk_bms.diagnostics

import org.json.JSONObject
import java.io.File
import java.util.UUID

class DiagnosticJournal(
    private val directory: File,
    private val maxEvents: Int = 256,
    private val now: () -> Long = System::currentTimeMillis,
) {
    init { require(maxEvents > 0) }

    @Synchronized
    fun append(event: JSONObject) {
        require(UUID.fromString(event.getString("id")).toString() == event.getString("id"))
        val bytes = event.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= 4096)
        directory.mkdirs()
        val target = File(directory, "${event.getString("id")}.json")
        val temporary = File(directory, "${event.getString("id")}.tmp")
        temporary.writeBytes(bytes)
        check(temporary.renameTo(target))
        target.setLastModified(now())
        prune()
    }

    @Synchronized
    fun batch(): List<JSONObject> {
        prune()
        val batch = mutableListOf<JSONObject>()
        var bytes = 0
        for (file in files().take(16)) {
            val event = runCatching { JSONObject(file.readText()) }.getOrNull()
            if (event == null) { file.delete(); continue }
            val size = event.toString().toByteArray(Charsets.UTF_8).size
            if (bytes + size > 60000) break
            batch += event
            bytes += size
        }
        return batch
    }

    @Synchronized
    fun acknowledge(ids: Set<String>) {
        ids.forEach { id ->
            if (runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)) File(directory, "$id.json").delete()
        }
    }

    @Synchronized
    fun clear() { files().forEach { it.delete() } }

    private fun files(): List<File> = directory.listFiles()?.filter { it.extension == "json" }
        ?.sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name }).orEmpty()

    private fun prune() {
        files().filter { it.lastModified() < now() - 7 * 24 * 60 * 60 * 1000L }.forEach { it.delete() }
        val retained = files()
        retained.take((retained.size - maxEvents).coerceAtLeast(0)).forEach { it.delete() }
        directory.listFiles()?.filter { it.extension == "tmp" }?.forEach { it.delete() }
    }
}
