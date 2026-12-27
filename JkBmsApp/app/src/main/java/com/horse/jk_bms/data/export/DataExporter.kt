package com.horse.jk_bms.data.export

import com.horse.jk_bms.data.local.JkBmsDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class ExportFormat(val mime: String) { CSV("text/csv"), JSON("application/json") }

@Singleton
class DataExporter @Inject constructor(private val db: JkBmsDatabase) {
    suspend fun exportRuntimeData(fromTimestamp: Long, format: ExportFormat, outputDir: File): File {
        val dao = db.runtimeDataDao()
        return export(outputDir, "runtime", format, ExportRows.runtimeHeader, dao::lastId,
            { dao.exportCount(fromTimestamp, it) }, { after, end -> dao.page(fromTimestamp, after, end) },
            { it.id }, ExportRows::runtime)
    }

    suspend fun exportFaults(outputDir: File, format: ExportFormat): File {
        val dao = db.faultDao()
        return export(outputDir, "faults", format, ExportRows.faultHeader, dao::lastId,
            dao::exportCount, dao::page, { it.id }, ExportRows::fault)
    }

    private suspend fun <T> export(
        directory: File,
        kind: String,
        format: ExportFormat,
        header: List<String>,
        lastId: suspend () -> Long?,
        count: suspend (Long) -> Int,
        page: suspend (Long, Long) -> List<T>,
        id: (T) -> Long,
        values: ExportRows.(T) -> List<Any?>,
    ): File = withContext(Dispatchers.IO) {
        val (end, expected) = db.withTransaction {
            val last = lastId() ?: 0L
            last to count(last)
        }
        directory.mkdirs()
        val cutoff = System.currentTimeMillis() - 86_400_000L
        directory.listFiles()?.filter { it.name.startsWith("jk-bms-") && it.lastModified() < cutoff }
            ?.forEach { it.delete() }
        val name = "jk-bms-$kind-" + UUID.randomUUID()
        val temp = File(directory, "$name.part")
        val file = File(directory, "$name." + format.name.lowercase())
        try {
            temp.bufferedWriter().use { writer ->
                val rows = ExportRows(writer, header, format)
                var after = 0L
                var written = 0
                while (after < end) {
                    currentCoroutineContext().ensureActive()
                    val items = page(after, end)
                    if (items.isEmpty()) break
                    for (item in items) {
                        rows.write(rows.values(item))
                        after = id(item)
                        written++
                    }
                }
                if (written != expected) throw IOException("History changed during export. Please retry.")
                rows.finish()
            }
            currentCoroutineContext().ensureActive()
            if (!temp.renameTo(file)) throw IOException("Could not save export")
            file
        } finally {
            temp.delete()
        }
    }
}
