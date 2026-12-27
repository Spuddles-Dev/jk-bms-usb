package com.horse.jk_bms.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {
    val FROM_1_TO_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            listOf("runtime_data", "config", "device_info", "fault_record", "system_log").forEach { table ->
                db.execSQL("ALTER TABLE $table ADD COLUMN sessionId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE $table ADD COLUMN deviceId TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX index_${table}_timestamp ON $table(timestamp)")
                db.execSQL("CREATE INDEX index_${table}_sessionId_timestamp ON $table(sessionId, timestamp)")
            }
            db.execSQL("ALTER TABLE runtime_data ADD COLUMN cellWireResStat TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE runtime_data ADD COLUMN enableFlags TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE fault_record ADD COLUMN eventKey TEXT NOT NULL DEFAULT ''")
            createSessions(db)
            db.execSQL("INSERT INTO sessions SELECT '', '', 'Imported history', startedAt, endedAt, '' FROM (SELECT MIN(timestamp) AS startedAt, MAX(timestamp) AS endedAt, COUNT(*) AS count FROM runtime_data) WHERE count > 0")
            db.execSQL("UPDATE device_info SET bluetoothPwd = '', settingPassword = ''")
        }
    }

    private fun createSessions(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE sessions (id TEXT NOT NULL PRIMARY KEY, deviceId TEXT NOT NULL, name TEXT NOT NULL, startedAt INTEGER NOT NULL, endedAt INTEGER, firmware TEXT NOT NULL)")
        db.execSQL("CREATE INDEX index_sessions_startedAt ON sessions(startedAt)")
        db.execSQL("CREATE TABLE write_audit (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, timestamp INTEGER NOT NULL, sessionId TEXT NOT NULL, deviceId TEXT NOT NULL, beforeJson TEXT NOT NULL, afterJson TEXT NOT NULL, outcome TEXT NOT NULL)")
        db.execSQL("CREATE INDEX index_write_audit_timestamp ON write_audit(timestamp)")
    }

    val FROM_2_TO_4 = upgrade(2)
    val FROM_3_TO_4 = upgrade(3)

    private fun upgrade(version: Int) = object : Migration(version, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val hasSessions = db.query("SELECT 1 FROM sqlite_master WHERE type='table' AND name='sessions'")
                .use { it.moveToFirst() }
            if (hasSessions) {
                db.execSQL("ALTER TABLE config ADD COLUMN wireValues TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE fault_record ADD COLUMN sourceIndex INTEGER")
                db.execSQL("ALTER TABLE fault_record ADD COLUMN rtcEpoch INTEGER NOT NULL DEFAULT 0")
            } else {
                if (version == 2) {
                    db.execSQL("ALTER TABLE runtime_data ADD COLUMN cellWireResStat TEXT")
                    db.execSQL("ALTER TABLE runtime_data ADD COLUMN enableFlags TEXT")
                }
                val tables = listOf("runtime_data", "config", "device_info", "fault_record", "system_log")
                tables.forEach { rebuildPreviewTable(db, it) }
                createSessions(db)
                val history = tables.joinToString(" UNION ALL ") { "SELECT sessionId, deviceId, timestamp FROM $it" }
                db.execSQL("INSERT INTO sessions SELECT sessionId, MAX(deviceId), 'Imported history', " +
                    "MIN(timestamp), MAX(timestamp), '' FROM ($history) GROUP BY sessionId")
            }
            db.execSQL("UPDATE device_info SET bluetoothPwd = '', settingPassword = ''")
        }
    }

    private fun rebuildPreviewTable(db: SupportSQLiteDatabase, table: String) {
        val defaults = mutableMapOf("sessionId" to "''", "deviceId" to "''")
        when (table) {
            "runtime_data" -> defaults.putAll(mapOf("cellWireResStat" to "'[]'", "enableFlags" to "''"))
            "fault_record" -> defaults.putAll(mapOf("eventKey" to "''", "rtcEpoch" to "0"))
            "config" -> defaults["wireValues"] = "''"
        }
        val definitions = mutableListOf<String>()
        val values = mutableListOf<String>()
        db.query("PRAGMA table_info($table)").use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1)
                require(name.matches(Regex("[A-Za-z0-9_]+")))
                val type = cursor.getString(2)
                require(type in setOf("TEXT", "INTEGER", "REAL"))
                val default = defaults[name]
                val constraints = when {
                    name == "id" -> " PRIMARY KEY AUTOINCREMENT NOT NULL"
                    default != null -> " NOT NULL DEFAULT $default"
                    cursor.getInt(3) == 1 -> " NOT NULL"
                    else -> ""
                }
                val column = "`$name`"
                definitions += "$column $type$constraints"
                values += if (default == null) column else "COALESCE($column, $default)"
            }
        }
        db.execSQL("CREATE TABLE new_$table (" + definitions.joinToString() + ")")
        db.execSQL("INSERT INTO new_$table SELECT " + values.joinToString() + " FROM $table")
        db.execSQL("DROP TABLE $table")
        db.execSQL("ALTER TABLE new_$table RENAME TO $table")
        db.execSQL("CREATE INDEX index_${table}_timestamp ON $table(timestamp)")
        db.execSQL("CREATE INDEX index_${table}_sessionId_timestamp ON $table(sessionId, timestamp)")
    }
}
