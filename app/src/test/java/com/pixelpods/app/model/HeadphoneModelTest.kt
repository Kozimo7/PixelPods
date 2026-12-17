package com.pixelpods.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphoneModelTest {

    @Test
    fun resolvesNormalAndByteSwappedBleModelIds() {
        assertEquals(HeadphoneModel.AIRPODS_PRO_3, HeadphoneModel.fromBleModelId(0x2720))
        assertEquals(HeadphoneModel.AIRPODS_PRO_3, HeadphoneModel.fromBleModelId(0x2027))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_USBC, HeadphoneModel.fromBleModelId(0x2420))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_USBC, HeadphoneModel.fromBleModelId(0x2024))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_LIGHTNING, HeadphoneModel.fromBleModelId(0x1420))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_LIGHTNING, HeadphoneModel.fromBleModelId(0x2014))
        assertEquals(HeadphoneModel.AIRPODS_PRO_1, HeadphoneModel.fromBleModelId(0x0E20))
        assertEquals(HeadphoneModel.AIRPODS_PRO_1, HeadphoneModel.fromBleModelId(0x200E))
        assertEquals(HeadphoneModel.UNKNOWN, HeadphoneModel.fromBleModelId(0xFFFF))
    }

    @Test
    fun batteryReadingClampsAndComputesLowThresholdCorrectly() {
        assertEquals(100, BatteryReading(level = 140).clampedLevel)
        assertEquals(0, BatteryReading(level = -5).clampedLevel)
        assertNull(BatteryReading(level = null).clampedLevel)

        assertTrue(BatteryReading(level = 15, isCharging = false).isLow)
        assertFalse(BatteryReading(level = 15, isCharging = true).isLow)
        assertFalse(BatteryReading(level = 16, isCharging = false).isLow)
        assertFalse(BatteryReading(level = null, isCharging = false).isLow)
    }

    @Test
    fun autoResumeGraceMapsConfiguredSeconds() {
        assertEquals(AutoResumeGrace.OFF, AutoResumeGrace.fromSeconds(0))
        assertEquals(AutoResumeGrace.SEC_30, AutoResumeGrace.fromSeconds(30))
        assertEquals(AutoResumeGrace.SEC_60, AutoResumeGrace.fromSeconds(60))
        assertEquals(AutoResumeGrace.MIN_2, AutoResumeGrace.fromSeconds(120))
        assertEquals(AutoResumeGrace.ALWAYS, AutoResumeGrace.fromSeconds(-1))
        assertEquals(AutoResumeGrace.SEC_60, AutoResumeGrace.fromSeconds(999))
    }
}
