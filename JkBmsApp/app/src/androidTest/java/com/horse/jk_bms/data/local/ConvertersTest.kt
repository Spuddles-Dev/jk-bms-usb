package com.horse.jk_bms.data.local

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConvertersTest {

    @Test
    fun testByteArrayRoundTripAllByteValues() {
        val bytes = ByteArray(256) { it.toByte() }
        assertArrayEquals(bytes, Converters.toByteArray(Converters.fromByteArray(bytes)))
    }

    @Test
    fun testByteArrayLegacyPaddedValues() {
        val fixtures = listOf(
            "" to byteArrayOf(),
            "Zg==" to byteArrayOf(102),
            "Zm8=" to byteArrayOf(102, 111),
            "Zm9v" to byteArrayOf(102, 111, 111),
            "AAECA/7/" to byteArrayOf(0, 1, 2, 3, -2, -1),
            "+/8=" to byteArrayOf(-5, -1),
        )
        for ((encoded, bytes) in fixtures) {
            assertArrayEquals(bytes, Converters.toByteArray(encoded))
            assertEquals(encoded, Converters.fromByteArray(bytes))
        }
    }

    @Test
    fun testByteArrayEncodingDoesNotWrapLongValues() {
        assertEquals("/".repeat(160), Converters.fromByteArray(ByteArray(120) { -1 }))
    }

    @Test
    fun testByteArrayRoundTripPayloadAndPaddingLengths() {
        for (size in listOf(1, 2, 3, 76, 77, 293, 300)) {
            val bytes = ByteArray(size) { (it * 31).toByte() }
            assertArrayEquals(bytes, Converters.toByteArray(Converters.fromByteArray(bytes)))
        }
    }

    @Test
    fun testByteArrayReadsExistingStoredTextWithoutMigration() {
        SQLiteDatabase.create(null).use { database ->
            database.execSQL("CREATE TABLE legacy_config (enableFlags TEXT NOT NULL)")
            database.execSQL("INSERT INTO legacy_config VALUES ('AAECA/7/')")
            database.rawQuery("SELECT enableFlags FROM legacy_config", null).use { cursor ->
                check(cursor.moveToFirst())
                val storedValue = cursor.getString(0)
                val decoded = Converters.toByteArray(storedValue)
                assertArrayEquals(byteArrayOf(0, 1, 2, 3, -2, -1), decoded)
                assertEquals(storedValue, Converters.fromByteArray(decoded))
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun testByteArrayRejectsInvalidPadding() {
        Converters.toByteArray("A===")
    }
}
