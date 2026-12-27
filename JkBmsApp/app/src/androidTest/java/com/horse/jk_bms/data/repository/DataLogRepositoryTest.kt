package com.horse.jk_bms.data.repository

import androidx.room.Room
import android.content.Intent
import android.content.ContextWrapper
import android.content.Context
import com.horse.jk_bms.viewmodel.ExportViewModel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import com.horse.jk_bms.data.export.DataExporter
import com.horse.jk_bms.data.export.ExportFormat
import com.horse.jk_bms.protocol.RuntimeDataParser
import java.io.File
import org.json.JSONArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import androidx.test.platform.app.InstrumentationRegistry
import com.horse.jk_bms.data.local.JkBmsDatabase
import com.horse.jk_bms.data.local.entity.toEntity
import com.horse.jk_bms.model.BmsConfig
import com.horse.jk_bms.model.BmsDeviceInfo
import com.horse.jk_bms.model.BmsFaultInfo
import com.horse.jk_bms.model.BmsRuntimeData
import com.horse.jk_bms.model.BmsSystemLog
import com.horse.jk_bms.model.FaultRecord
import com.horse.jk_bms.protocol.ConfigSchema
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DataLogRepositoryTest {
    private lateinit var db: JkBmsDatabase
    private lateinit var repository: DataLogRepository
    private val tables = listOf("runtime_data", "config", "device_info", "fault_record", "system_log")

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, JkBmsDatabase::class.java,
        ).build()
        repository = DataLogRepository(
            db.runtimeDataDao(), db.configDao(), db.deviceInfoDao(), db.faultDao(), db.systemLogDao(), db.maintenanceDao(),
        )
    }

    @After
    fun tearDown() { db.close() }

    private val output get() = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "exports")

    @Test
    fun testExportsPagesEscapingFlagsAndRetry() = runBlocking {
        val exporter = DataExporter(db)
        assertEquals("[]", exporter.exportFaults(output, ExportFormat.JSON).readText())
        val bytes = ByteArray(293).apply { this[140] = 1; this[292] = -1 }
        val reading = RuntimeDataParser.parse(bytes).copy(cellVoltages = FloatArray(16) { 3f }, celMaxVol = 3)
        val row = reading.toEntity().copy(timestamp = 123, sessionId = "s,\"x")
        repeat(260) { db.runtimeDataDao().insert(row) }
        val invalid = File(output, "unwritable").apply { writeText("file") }
        assertTrue(runCatching { exporter.exportRuntimeData(0, ExportFormat.CSV, invalid) }.isFailure)
        invalid.delete()
        val csv = exporter.exportRuntimeData(0, ExportFormat.CSV, output)
        val lines = csv.readLines()
        assertEquals(261, lines.size)
        assertTrue(lines[1].contains("\"s,\"\"x\""))
        val fields = lines[1].replace("\"s,\"\"x\"", "session").split(",")
        assertEquals("16", fields[lines[0].split(",").indexOf("active_cells")])
        val json = JSONArray(exporter.exportRuntimeData(0, ExportFormat.JSON, output).readText())
        assertEquals(260, json.length())
        val last = json.getJSONObject(259)
        assertEquals(260, last.getInt("id"))
        assertEquals(16, last.getInt("active_cells"))
        assertEquals(3, last.getInt("max_volt_cell"))
        assertEquals("1970-01-01T00:00:00.123Z", last.getString("timestamp_utc"))
        assertTrue(last.getString("wire_status_bits").startsWith("1"))
        assertTrue(last.getString("enable_flags_base64").endsWith("/"))
        assertFalse(csv == exporter.exportRuntimeData(0, ExportFormat.CSV, output))
        repository.logFaultInfo(window(9), LoggingSession("s"), 100)
        val faults = JSONArray(exporter.exportFaults(output, ExportFormat.JSON).readText())
        assertEquals(9, faults.getJSONObject(0).getInt("source_index"))
        assertEquals(13, exporter.exportFaults(output, ExportFormat.CSV).readLines().size)
        assertFalse(output.listFiles().orEmpty().any { it.extension == "part" })
    }

    @Test
    fun testRepeatedSharingCancellationAndRetry() = runBlocking {
        val vm = ExportViewModel(DataExporter(db))
        var shares = 0
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun startActivity(intent: Intent) {
                val send = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
                assertEquals(Intent.ACTION_SEND, send.action)
                assertEquals("application/json", send.type)
                assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                val uri = send.clipData!!.getItemAt(0).uri
                assertEquals("[]", contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
                shares++
            }
        }
        withContext(Dispatchers.Main) {
            val invalid = File(context.cacheDir, "blocked").apply { writeText("blocked") }
            vm.export(invalid, ExportFormat.CSV, null)
            withTimeout(5000) { while (vm.state.value.isExporting) delay(10) }
            assertTrue(vm.state.value.error != null)
            invalid.delete()
            vm.export(output, ExportFormat.JSON, null)
            vm.resetState()
            repeat(2) {
                vm.export(output, ExportFormat.JSON, null)
                vm.export(output, ExportFormat.CSV, null)
                withTimeout(5000) { while (vm.state.value.isExporting) delay(10) }
                assertTrue(vm.state.value.exportComplete)
                vm.share(context)
                vm.share(context)
            }
            assertEquals(2, shares)
        }
    }

    @Test
    fun testInterruptedExportDeletesPartialFileAndAllowsRetry() = runBlocking {
        val row = BmsRuntimeData().toEntity()
        db.runtimeDataDao().insert(row.copy(cellVoltages = "broken"))
        val exporter = DataExporter(db)
        assertTrue(runCatching { exporter.exportRuntimeData(0, ExportFormat.CSV, output) }.isFailure)
        assertFalse(output.listFiles().orEmpty().any { it.extension == "part" })
        db.runtimeDataDao().deleteOlderThan(Long.MAX_VALUE)
        db.runtimeDataDao().insert(row)
        assertEquals(2, exporter.exportRuntimeData(0, ExportFormat.CSV, output).readLines().size)
    }

    @Test
    fun testSyntheticHistory() = runBlocking {
        val total = InstrumentationRegistry.getArguments().getString("historyRows")?.toInt() ?: 1024
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "synthetic-history"
        context.deleteDatabase(name)
        val disk = Room.databaseBuilder(context, JkBmsDatabase::class.java, name).build()
        try {
            val sql = disk.openHelper.writableDatabase
            val row = BmsRuntimeData(cellVoltages = FloatArray(16) { 3.2f }).toEntity().copy(timestamp = 0)
            disk.runtimeDataDao().insert(row)
            val columns = sql.query("SELECT * FROM runtime_data LIMIT 0").use { it.columnNames.drop(1) }
            val names = columns.joinToString(",") { "`$it`" }
            var size = 1
            while (size < total) {
                val step = minOf(size, total - size, 10000)
                val values = columns.joinToString(",") { if (it == "timestamp") "(id+$size-1)*400" else "`$it`" }
                sql.execSQL("INSERT INTO runtime_data ($names) SELECT $values FROM runtime_data ORDER BY id LIMIT $step")
                size += step
            }
            val faultCount = minOf(total, 50000)
            val fault = FaultRecord().toEntity()
            for (offset in 0 until faultCount step 250) {
                disk.faultDao().insertAll((offset until minOf(faultCount, offset + 250)).map {
                    fault.copy(timestamp = it * 5184L, sourceIndex = it)
                })
            }
            for (format in ExportFormat.entries) {
                val file = DataExporter(disk).exportFaults(output, format)
                if (format == ExportFormat.CSV) {
                    assertEquals(faultCount + 1, file.useLines { it.count() })
                } else {
                    android.util.JsonReader(file.bufferedReader()).use { reader ->
                        reader.beginArray()
                        var count = 0
                        while (reader.hasNext()) {
                            reader.skipValue()
                            count++
                        }
                        reader.endArray()
                        assertEquals(faultCount, count)
                    }
                }
                file.delete()
            }
            for (format in ExportFormat.entries) {
                sql.execSQL("DELETE FROM runtime_data WHERE id > $total")
                val start = android.os.SystemClock.elapsedRealtime()
                val runtime = Runtime.getRuntime()
                var peak = 0L
                var gap = 0L
                var inserts = 0
                val poll = launch(Dispatchers.IO) {
                    var previous = start
                    while (isActive && output.listFiles().orEmpty().none { it.extension == "part" }) delay(1)
                    while (isActive) {
                        delay(100)
                        disk.runtimeDataDao().insert(row.copy(timestamp = 1))
                        inserts++
                        val now = android.os.SystemClock.elapsedRealtime()
                        gap = maxOf(gap, now - previous)
                        previous = now
                        peak = maxOf(peak, runtime.totalMemory() - runtime.freeMemory())
                    }
                }
                val file = try { DataExporter(disk).exportRuntimeData(0, format, output) }
                    finally { poll.cancelAndJoin() }
                val ms = android.os.SystemClock.elapsedRealtime() - start
                android.util.Log.i("HistoryTest", "$total $format ms=$ms peak=$peak bytes=${file.length()} gap=$gap writes=$inserts")
                if (total >= 10000) assertTrue(inserts > 0)
                if (format == ExportFormat.CSV) {
                    file.useLines { lines ->
                        var id = 0
                        lines.drop(1).forEach { check(it.substringBefore(',').toInt() == ++id) }
                        assertEquals(total, id)
                    }
                } else {
                    android.util.JsonReader(file.bufferedReader()).use { reader ->
                        reader.beginArray()
                        var id = 0
                        while (reader.hasNext()) {
                            reader.beginObject()
                            while (reader.hasNext()) {
                                if (reader.nextName() == "id") check(reader.nextInt() == ++id) else reader.skipValue()
                            }
                            reader.endObject()
                        }
                        reader.endArray()
                        assertEquals(total, id)
                    }
                }
                file.delete()
            }
        } finally {
            disk.close()
            context.deleteDatabase(name)
        }
    }

    private fun window(begin: Int = 0, count: Int = 12): BmsFaultInfo = BmsFaultInfo(
        beginIndex = begin, count = count, records = List(count) { FaultRecord(rtcCount = 100, logCode = 1) },
    )

    private fun count(table: String): Int = db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use {
        it.moveToFirst()
        it.getInt(0)
    }

    @Test
    fun testHundredRepeatedWindowsAndConcurrentWritesPreserveTwelveEventsPerSession() = runBlocking {
        val one = LoggingSession("one")
        List(100) { async { repository.logFaultInfo(window(), one, 1000) } }.awaitAll()
        assertEquals(12, repository.getAllFaults().size)
        repository.logFaultInfo(window(1), one, 1001)
        assertEquals(13, repository.getAllFaults().size)
        repository.logFaultInfo(window(), LoggingSession("two"), 1002)
        assertEquals(25, repository.getAllFaults().size)
        assertEquals(setOf("one", "two"), repository.getAllFaults().map { it.sessionId }.toSet())
    }

    @Test
    fun testIdentityBackfillsEarlyRowsWithoutDuplicatingFaults() = runBlocking {
        val session = LoggingSession("identity")
        repository.logRuntimeData(BmsRuntimeData(), session, 1)
        repository.logConfig(BmsConfig(), session, 2)
        repository.logFaultInfo(window(), session, 3)
        repository.logSystemLog(BmsSystemLog(), session, 4)
        repository.logDeviceInfo(BmsDeviceInfo(deviceSN = "JK-12345"), session, 5)
        repository.logFaultInfo(window(), session, 6)
        assertEquals(12, repository.getAllFaults().size)
        val identity = repository.getLatestDeviceInfo()!!.deviceId
        assertTrue(identity.startsWith("reported:"))
        for (table in tables) {
            db.openHelper.readableDatabase.query("SELECT DISTINCT deviceId FROM $table").use {
                assertTrue(it.moveToFirst())
                assertEquals(identity, it.getString(0))
                assertFalse(it.moveToNext())
            }
        }
    }

    @Test
    fun testClockResetWrapAndNewReportedDeviceKeepDistinctOccurrences() = runBlocking {
        val session = LoggingSession("clock")
        repository.logRuntimeData(BmsRuntimeData(rtcCounter = 0xFFFF_FFFFL), session, 1)
        repository.logFaultInfo(window(65535, 2), session, 2)
        repository.logRuntimeData(BmsRuntimeData(rtcCounter = 0), session, 3)
        repository.logFaultInfo(window(65535, 2), session, 4)
        assertEquals(4, repository.getAllFaults().size)
        assertEquals(setOf(0L, 1L), repository.getAllFaults().map { it.rtcEpoch }.toSet())
        assertEquals(setOf(65535, 0), repository.getAllFaults().map { it.sourceIndex }.toSet())
        repository.logDeviceInfo(BmsDeviceInfo(deviceSN = "BMS-one"), session, 5)
        repository.logDeviceInfo(BmsDeviceInfo(deviceSN = "BMS-two"), session, 6)
        repository.logFaultInfo(window(65535, 2), session, 7)
        assertEquals(6, repository.getAllFaults().size)
    }

    @Test
    fun testSnapshotsIgnorePollingIdentityAndDeviceUptimeButRetainChanges() = runBlocking {
        val session = LoggingSession("snapshots")
        repeat(100) {
            repository.logConfig(BmsConfig(), session, it.toLong())
            repository.logDeviceInfo(BmsDeviceInfo(deviceSN = "BMS-one", oddRunTime = it.toLong()), session, it.toLong())
            repository.logSystemLog(BmsSystemLog(alarmLog = byteArrayOf(1, 2)), session, it.toLong())
        }
        assertEquals(1, repository.getAllConfigs().size)
        assertEquals(1, repository.getAllDeviceInfo().size)
        assertEquals(1, repository.getAllSystemLogs().size)
        repository.logConfig(BmsConfig(volSmartSleep = 3.3f), session, 200)
        repository.logDeviceInfo(BmsDeviceInfo(deviceSN = "BMS-one", pwrOnTimes = 2), session, 200)
        repository.logSystemLog(BmsSystemLog(alarmLog = byteArrayOf(1, 3)), session, 200)
        assertEquals(2, repository.getAllConfigs().size)
        assertEquals(2, repository.getAllDeviceInfo().size)
        assertEquals(2, repository.getAllSystemLogs().size)
    }

    @Test
    fun testExactConfigWireUnitsParticipateInSnapshotComparison() = runBlocking {
        val session = LoggingSession("precision")
        val field = ConfigSchema.byName.getValue("capBatCell")
        repository.logConfig(field.withRaw(BmsConfig(), 19_999_999), session, 1)
        repository.logConfig(field.withRaw(BmsConfig(), 20_000_000), session, 2)
        val rows = repository.getAllConfigs()
        assertEquals(2, rows.size)
        assertEquals(rows[0].capBatCell, rows[1].capBatCell, 0f)
        assertTrue(rows[0].wireValues.contains("capBatCell=20000000"))
    }

    private suspend fun insertEveryTable(time: Long) {
        db.runtimeDataDao().insert(BmsRuntimeData().toEntity().copy(timestamp = time))
        db.configDao().insert(BmsConfig().toEntity().copy(timestamp = time))
        db.deviceInfoDao().insert(BmsDeviceInfo().toEntity().copy(timestamp = time))
        db.faultDao().insert(FaultRecord().toEntity().copy(timestamp = time))
        db.systemLogDao().insert(BmsSystemLog().toEntity().copy(timestamp = time))
    }

    @Test
    fun testRetentionPrunesEveryTableByAgeAndCountWithExactCutoff() = runBlocking {
        listOf(899L, 900L, 901L).forEach { insertEveryTable(it) }
        val policy = RetentionPolicy(100, 10, 10, 10, 10)
        repository.cleanup(1000, policy)
        for (table in tables) assertEquals(table, 2, count(table))
        insertEveryTable(902)
        insertEveryTable(903)
        repository.cleanup(1000, RetentionPolicy(100, 2, 2, 2, 2))
        for (table in tables) {
            assertEquals(table, 2, count(table))
            db.openHelper.readableDatabase.query("SELECT MIN(timestamp) FROM $table").use {
                it.moveToFirst()
                assertEquals(902, it.getLong(0))
            }
        }
    }

    @Test
    fun testRetentionRollsBackAllTablesOnFailureAndCanRetry() = runBlocking {
        insertEveryTable(1)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_cleanup BEFORE DELETE ON system_log BEGIN SELECT RAISE(ABORT, 'disk failure'); END",
        )
        var failed = false
        try { repository.cleanup(1000, RetentionPolicy(ageMillis = 100)) } catch (_: Exception) { failed = true }
        assertTrue(failed)
        for (table in tables) assertEquals(table, 1, count(table))
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_cleanup")
        repository.cleanup(1000, RetentionPolicy(ageMillis = 100))
        for (table in tables) assertEquals(table, 0, count(table))
    }

    @Test
    fun testFailedSnapshotInsertDoesNotSuppressRetry() = runBlocking {
        val session = LoggingSession("retry")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_config BEFORE INSERT ON config BEGIN SELECT RAISE(ABORT, 'disk full'); END",
        )
        var failed = false
        try { repository.logConfig(BmsConfig(), session, 1) } catch (_: Exception) { failed = true }
        assertTrue(failed)
        assertEquals(0, repository.getAllConfigs().size)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_config")
        repository.logConfig(BmsConfig(), session, 2)
        assertEquals(1, repository.getAllConfigs().size)
    }

    @Test
    fun testCountCapBoundsRowsWhenWallClockMovesBackwards() = runBlocking {
        listOf(10000L, 100L, 99L, 98L).forEach { insertEveryTable(it) }
        repository.cleanup(100, RetentionPolicy(1000, 2, 2, 2, 2))
        for (table in tables) assertEquals(table, 2, count(table))
    }
}
