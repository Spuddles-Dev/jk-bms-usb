package com.horse.jk_bms.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigSchemaTest {
    private fun fixture(name: String): ByteArray = javaClass.getResource("/protocol/$name.hex")!!.readText()
        .trim().chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun testIndependentGoldenWriteUsesSeparateTailAndExactIntegers() {
        val config = ConfigParser.parse(fixture("config-read"))
        assertArrayEquals(fixture("config-write"), FrameEncoder.buildConfigWrite(config, 127))
        assertEquals(-17, config.tmpBatDCHUT)
        assertArrayEquals(ByteArray(9) { (it + 1).toByte() }, config.enableFlags)
    }

    @Test
    fun testEditingOneFieldPreservesAllOtherWireUnits() {
        val original = ConfigParser.parse(fixture("config-read"))
        val actual = FrameEncoder.buildConfigWrite(original.copy(volSmartSleep = 2f), 127)
        val expected = fixture("config-write")
        expected[6] = 0xD0.toByte()
        expected[7] = 0x07
        expected[299] = expected.take(299).sumOf { it.toInt() and 255 }.toByte()
        assertArrayEquals(expected, actual)
        assertEquals(19_999_999L, FieldDecoder.readU32(actual, 130))
    }

    @Test
    fun testCommonFloatValuesEncodeWithoutTruncation() {
        for (value in listOf(2f, 3.3f, 4.4f)) {
            val frame = FrameEncoder.buildConfigWrite(validConfig().copy(volSmartSleep = value), 0)
            assertEquals(kotlin.math.round(value.toDouble() * 1000).toLong(), FieldDecoder.readU32(frame, 6))
        }
    }

    @Test
    fun testEveryNumericFieldChecksBothBoundsAndOneUnitOutside() {
        for (field in ConfigSchema.fields) {
            for (bound in listOf(field.min, field.max)) {
                val units = java.math.BigDecimal.valueOf(bound).multiply(java.math.BigDecimal(field.factor)).toLong()
                assertTrue(field.name, field.isValid(field.withRaw(validConfig(), units)))
                val outside = units + if (bound == field.min) -1 else 1
                assertFalse(field.name, field.isValid(field.withRaw(validConfig(), outside)))
            }
        }
    }

    @Test
    fun testInputRequiresFiniteExactUnitsAndAcceptsDecimalComma() {
        val voltage = ConfigSchema.byName.getValue("volSmartSleep")
        assertEquals(3300L, voltage.parse("3,300"))
        assertEquals(3300L, voltage.parse("3.300"))
        listOf("", "-", "NaN", "Infinity", "3.3001", "1e0", "3,3.0", " 3.3 ").forEach {
            assertNull(it, voltage.parse(it))
        }
        assertNull(ConfigSchema.byName.getValue("cellCount").parse("16.5"))
    }

    @Test
    fun testInvalidValuesCannotReachEncoder() {
        val invalid = listOf(
            validConfig().copy(timBatCOCPDly = -1), validConfig().copy(devAddr = Long.MAX_VALUE),
            validConfig().copy(volSmartSleep = Float.NaN), validConfig().copy(tmpBatCOTPR = Float.POSITIVE_INFINITY),
            validConfig().copy(volSmartSleep = 3.3001f), validConfig().copy(timeSmartSleep = 256),
            validConfig().copy(tmpBatDCHUT = -129), validConfig().copy(batChargeEn = 2),
            validConfig().copy(cellConWireRes = FloatArray(31)), validConfig().copy(cellConWireRes = FloatArray(33)),
            validConfig().copy(cellConWireRes = FloatArray(32) { Float.NaN }),
            validConfig().copy(switchStatus = BooleanArray(17)), validConfig().copy(enableFlags = ByteArray(8)),
            validConfig().copy(tmpBatCOTPR = 60f), validConfig().copy(volCellUV = 3f),
        )
        invalid.forEach { config ->
            assertThrows(IllegalArgumentException::class.java) { FrameEncoder.buildConfigWrite(config, 0) }
        }
    }

    @Test
    fun testExactLargeCapacityInputSurvivesFloatModel() {
        val field = ConfigSchema.byName.getValue("capBatCell")
        val draft = field.withRaw(validConfig(), field.parse("19999.999")!!)
        assertEquals("19999.999", field.text(draft))
        assertEquals(19_999_999L, FieldDecoder.readU32(FrameEncoder.buildConfigWrite(draft, 0), 130))
    }

    @Test
    fun testModelEqualityIncludesArrayContentAndSnapshotIsDetached() {
        val config = validConfig()
        val snapshot = ConfigSchema.snapshot(config)
        assertEquals(config, snapshot)
        assertEquals(config.hashCode(), snapshot.hashCode())
        config.cellConWireRes[0] = 1f
        assertFalse(config == snapshot)
        assertEquals(0f, snapshot.cellConWireRes[0], 0f)
    }
}
