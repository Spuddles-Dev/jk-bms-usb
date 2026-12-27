package com.horse.jk_bms.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE runtime_data ADD COLUMN cellWireResStat TEXT")
            db.execSQL("ALTER TABLE runtime_data ADD COLUMN enableFlags TEXT")
            db.execSQL("UPDATE device_info SET bluetoothPwd = '', settingPassword = ''")
        }
    }

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            for (table in listOf("runtime_data", "config", "device_info", "fault_record", "system_log")) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN sessionId TEXT NOT NULL DEFAULT 'legacy'")
                db.execSQL("ALTER TABLE `$table` ADD COLUMN deviceId TEXT NOT NULL DEFAULT 'unknown'")
                db.execSQL("CREATE INDEX `index_${table}_timestamp` ON `$table` (`timestamp`)")
                db.execSQL("CREATE INDEX `index_${table}_sessionId_deviceId_id` ON `$table` (`sessionId`, `deviceId`, `id`)")
            }
            db.execSQL("ALTER TABLE config ADD COLUMN wireValues TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE fault_record ADD COLUMN eventKey TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE fault_record ADD COLUMN sourceIndex INTEGER DEFAULT NULL")
            db.execSQL("ALTER TABLE fault_record ADD COLUMN rtcEpoch INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE UNIQUE INDEX index_fault_record_sessionId_eventKey ON fault_record (sessionId, eventKey)")
        }
    }
}
