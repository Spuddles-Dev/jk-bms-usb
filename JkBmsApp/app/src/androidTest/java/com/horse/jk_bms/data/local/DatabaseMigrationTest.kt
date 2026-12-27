package com.horse.jk_bms.data.local

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DatabaseMigrationTest {
    @Test
    fun testDirectUpgradeFromLegacy() {
        val name = "migration-to-three"
        helper.createDatabase(name, 1).close()
        helper.runMigrationsAndValidate(name, 3, true,
            DatabaseMigrations.MIGRATION_1_2, DatabaseMigrations.MIGRATION_2_3).close()
    }

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), JkBmsDatabase::class.java)

    @Test
    fun testMigrationPreservesEveryLegacyColumnAndDuplicateFaults() = runBlocking {
        val name = "migration-preserves-v1"
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.targetContext.deleteDatabase(name)
        val json = instrumentation.context.assets.open("com.horse.jk_bms.data.local.JkBmsDatabase/1.json")
            .bufferedReader().use { JSONObject(it.readText()) }
        val tables = json.getJSONObject("database").getJSONArray("entities")
        val expected = mutableMapOf<String, Map<String, String>>()
        helper.createDatabase(name, 1).use { old ->
            for (index in 0 until tables.length()) {
                val table = tables.getJSONObject(index)
                val tableName = table.getString("tableName")
                val fields = table.getJSONArray("fields")
                val values = (0 until fields.length()).associate { fieldIndex ->
                    val field = fields.getJSONObject(fieldIndex)
                    val column = field.getString("columnName")
                    column to when {
                        column == "id" -> "1"
                        column == "timestamp" -> "123456"
                        column == "enableFlags" -> "AAECA/7/"
                        field.getString("affinity") == "INTEGER" -> "42"
                        field.getString("affinity") == "REAL" -> "1.25"
                        else -> "legacy-$column"
                    }
                }
                expected[tableName] = values
                val columns = values.keys.joinToString(",") { "`$it`" }
                val placeholders = values.keys.joinToString(",") { "?" }
                old.execSQL("INSERT INTO `$tableName` ($columns) VALUES ($placeholders)", values.values.toTypedArray())
                if (tableName == "fault_record") {
                    old.execSQL("INSERT INTO `$tableName` ($columns) VALUES ($placeholders)",
                        (values + ("id" to "2")).values.toTypedArray())
                }
            }
        }
        helper.runMigrationsAndValidate(name, 2, true, DatabaseMigrations.MIGRATION_1_2).use { migrated ->
            for ((table, values) in expected) {
                migrated.query("SELECT * FROM `$table` ORDER BY id").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    for ((column, value) in values) assertEquals("$table.$column", value,
                        cursor.getString(cursor.getColumnIndexOrThrow(column)))
                    assertEquals("legacy", cursor.getString(cursor.getColumnIndexOrThrow("sessionId")))
                    assertEquals("unknown", cursor.getString(cursor.getColumnIndexOrThrow("deviceId")))
                    assertEquals(if (table == "fault_record") 2 else 1, cursor.count)
                }
                migrated.query("EXPLAIN QUERY PLAN SELECT * FROM `$table` WHERE timestamp < 123456").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertTrue(cursor.getString(3).contains("index_${table}_timestamp"))
                }
            }
        }
        val db = Room.databaseBuilder(instrumentation.targetContext, JkBmsDatabase::class.java, name)
            .addMigrations(DatabaseMigrations.MIGRATION_1_2, DatabaseMigrations.MIGRATION_2_3).build()
        try {
            assertEquals(1, db.runtimeDataDao().count())
            assertEquals(null, db.runtimeDataDao().getLatest()?.enableFlags)
            assertEquals(null, db.runtimeDataDao().getLatest()?.cellWireResStat)
            assertEquals("", db.deviceInfoDao().getLatest()?.bluetoothPwd)
            assertEquals("", db.deviceInfoDao().getLatest()?.settingPassword)
        } finally {
            db.close()
            instrumentation.targetContext.deleteDatabase(name)
        }
    }
}
