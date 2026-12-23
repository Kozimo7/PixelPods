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
        assertEquals(HeadphoneModel.AIRPODS_4_ANC, HeadphoneModel.fromBleModelId(0x1B20))
        assertEquals(HeadphoneModel.AIRPODS_4_ANC, HeadphoneModel.fromBleModelId(0x201B))
        assertEquals(HeadphoneModel.AIRPODS_4, HeadphoneModel.fromBleModelId(0x1920))
        assertEquals(HeadphoneModel.AIRPODS_4, HeadphoneModel.fromBleModelId(0x2019))
        assertEquals(HeadphoneModel.AIRPODS_3, HeadphoneModel.fromBleModelId(0x1320))
        assertEquals(HeadphoneModel.AIRPODS_3, HeadphoneModel.fromBleModelId(0x2013))
        assertEquals(HeadphoneModel.UNKNOWN, HeadphoneModel.fromBleModelId(0xFFFF))
    }

    @Test
    fun resolvesAppleModelNumbersAndMetadataStrings() {
        assertEquals(HeadphoneModel.AIRPODS_PRO_3, HeadphoneModel.fromModelNumber("A3064"))
        assertEquals(HeadphoneModel.AIRPODS_PRO_3, HeadphoneModel.fromModelNumber(" a3064 "))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_USBC, HeadphoneModel.fromModelNumber("A2968"))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_USBC, HeadphoneModel.fromModelNumber("A3048"))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_USBC, HeadphoneModel.fromModelNumber("A3047"))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_LIGHTNING, HeadphoneModel.fromModelNumber("A2698"))
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_LIGHTNING, HeadphoneModel.fromModelNumber("A2699"))
        assertEquals(HeadphoneModel.AIRPODS_PRO_1, HeadphoneModel.fromModelNumber("A2084"))
        assertEquals(HeadphoneModel.AIRPODS_PRO_1, HeadphoneModel.fromModelNumber("A2083"))
        assertEquals(HeadphoneModel.AIRPODS_4_ANC, HeadphoneModel.fromModelNumber("A3056"))
        assertEquals(HeadphoneModel.AIRPODS_4_ANC, HeadphoneModel.fromModelNumber("A3055"))
        assertEquals(HeadphoneModel.AIRPODS_4, HeadphoneModel.fromModelNumber("A3053"))
        assertEquals(HeadphoneModel.AIRPODS_4, HeadphoneModel.fromModelNumber("A3050"))
        assertEquals(HeadphoneModel.AIRPODS_3, HeadphoneModel.fromModelNumber("A2564"))
        assertEquals(HeadphoneModel.AIRPODS_3, HeadphoneModel.fromModelNumber("A2565"))
        assertNull(HeadphoneModel.fromModelNumber("A9999"))
        assertNull(HeadphoneModel.fromModelNumber("   "))

        assertEquals(
            HeadphoneModel.AIRPODS_PRO_3,
            HeadphoneModel.fromMetadataStrings(listOf("Cosmin's AirPods", "A3064", "Apple Inc.")),
        )
        assertEquals(
            HeadphoneModel.AIRPODS_4_ANC,
            HeadphoneModel.fromMetadataStrings(listOf("Model A3056 rev1")),
        )
        assertNull(HeadphoneModel.fromMetadataStrings(listOf("My Headphones", "1.2.3")))
    }

    @Test
    fun capabilitiesMatchAirPods4AndAirPods3Hardware() {
        assertTrue(HeadphoneModel.AIRPODS_4_ANC.capabilities.supportsAnc)
        assertTrue(HeadphoneModel.AIRPODS_4_ANC.capabilities.supportsAdaptiveAudio)
        assertTrue(HeadphoneModel.AIRPODS_4_ANC.capabilities.supportsCaseSounds)
        assertFalse(HeadphoneModel.AIRPODS_4_ANC.capabilities.supportsStemSwipeVolume)

        assertFalse(HeadphoneModel.AIRPODS_4.capabilities.supportsAnc)
        assertFalse(HeadphoneModel.AIRPODS_4.capabilities.supportsTransparency)
        assertFalse(HeadphoneModel.AIRPODS_4.capabilities.supportsCaseSounds)
        assertTrue(HeadphoneModel.AIRPODS_4.capabilities.supportsEarDetection)

        assertFalse(HeadphoneModel.AIRPODS_3.capabilities.supportsAnc)
        assertFalse(HeadphoneModel.AIRPODS_3.capabilities.supportsStemSwipeVolume)
        assertTrue(HeadphoneModel.AIRPODS_3.capabilities.supportsEarDetection)
    }

    @Test
    fun activeTelemetrySourcePrioritizesAapOverBleExactOverBleCoarse() {
        val none = PodsTelemetry()
        assertEquals(TelemetrySource.NONE, none.activeTelemetrySource)
        assertFalse(none.isLidOpen)

        val coarse = none.copy(
            leftBattery = BatteryReading(80, false, TelemetrySource.BLE_COARSE),
        )
        assertEquals(TelemetrySource.BLE_COARSE, coarse.activeTelemetrySource)

        val bleExact = coarse.copy(
            caseBattery = BatteryReading(74, false, TelemetrySource.BLE_EXACT),
        )
        assertEquals(TelemetrySource.BLE_EXACT, bleExact.activeTelemetrySource)

        val aapExact = bleExact.copy(
            rightBattery = BatteryReading(83, false, TelemetrySource.AAP_EXACT),
        )
        assertEquals(TelemetrySource.AAP_EXACT, aapExact.activeTelemetrySource)

        assertTrue(none.copy(lidState = CaseLidState.OPEN).isLidOpen)
        assertFalse(none.copy(lidState = CaseLidState.CLOSED).isLidOpen)
        assertFalse(none.copy(lidState = CaseLidState.NOT_IN_CASE).isLidOpen)
        assertFalse(none.copy(lidState = CaseLidState.UNKNOWN).isLidOpen)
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
