package com.pixelpods.app.protocol

import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HeadphoneModel
import com.pixelpods.app.model.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BleContinuityParserTest {

    private fun buildProximityFrame(
        modelHi: Int = 0x27,
        modelLo: Int = 0x20,
        status: Int = 0x20,
        budsByte: Int = 0x89,
        caseByte: Int = 0x47,
        lidByte: Int = 0x01,
        size: Int = 27,
    ): ByteArray {
        val frame = ByteArray(size)
        frame[0] = 0x07
        frame[1] = 0x19
        frame[2] = 0x01
        frame[3] = modelHi.toByte()
        frame[4] = modelLo.toByte()
        frame[5] = status.toByte()
        frame[6] = budsByte.toByte()
        frame[7] = caseByte.toByte()
        frame[8] = lidByte.toByte()
        return frame
    }

    @Test
    fun parsesAirPodsPro3NormalOrientationWithOpenLid() {
        // status=0x2A -> bit 5 set (not flipped), primary in-ear (0x02) + secondary in-ear (0x08)
        // budsByte=0x89 -> primary=8 (80%), secondary=9 (90%)
        // caseByte=0x47 -> case charging (0x04), case=7 (70%)
        // lidByte=0x03 -> bit 3 clear -> lid open
        val frame = buildProximityFrame(
            modelHi = 0x27,
            modelLo = 0x20,
            status = 0x2A,
            budsByte = 0x89,
            caseByte = 0x47,
            lidByte = 0x03,
        )

        val snapshot = BleContinuityParser.parse(frame, rssi = -52)
        assertNotNull(snapshot)
        snapshot!!

        assertEquals(HeadphoneModel.AIRPODS_PRO_3, snapshot.model)
        assertEquals("0x2720", snapshot.modelIdHex)
        assertFalse(snapshot.isFlipped)
        assertEquals(80, snapshot.leftBattery.level)
        assertEquals(90, snapshot.rightBattery.level)
        assertEquals(70, snapshot.caseBattery.level)
        assertFalse(snapshot.leftBattery.isCharging)
        assertFalse(snapshot.rightBattery.isCharging)
        assertTrue(snapshot.caseBattery.isCharging)
        assertEquals(TelemetrySource.BLE_COARSE, snapshot.leftBattery.source)
        assertEquals(EarPlacement.IN_EAR, snapshot.leftPlacement)
        assertEquals(EarPlacement.IN_EAR, snapshot.rightPlacement)
        assertTrue(snapshot.isLidOpen)
        assertEquals(3, snapshot.lidCounter)
        assertEquals(-52, snapshot.rssi)
        assertEquals("2A 89 47 03", snapshot.rawStatusBytesHex)
    }

    @Test
    fun closedCaseWithBudsInEarsReportsLidClosed() {
        // Buds are in ears (not in case), while case lid bit 3 (0x08) is set -> lid MUST be false.
        val frame = buildProximityFrame(
            status = 0x2A,
            budsByte = 0x89,
            caseByte = 0x07,
            lidByte = 0x08,
        )

        val snapshot = BleContinuityParser.parse(frame)!!
        assertEquals(EarPlacement.IN_EAR, snapshot.leftPlacement)
        assertEquals(EarPlacement.IN_EAR, snapshot.rightPlacement)
        assertFalse(snapshot.isLidOpen)
    }

    @Test
    fun parsesFlippedOrientationOutOfEarAndMissingNibble() {
        // status=0x00 -> bit 5 clear (flipped), neither bud in ear
        // budsByte=0xF0 -> primary=15 (null), secondary=0 (0%)
        // caseByte=0x2B -> secondary charging (0x02), case=11 (out of 0..10 -> null)
        val frame = buildProximityFrame(
            status = 0x00,
            budsByte = 0xF0,
            caseByte = 0x2B,
            lidByte = 0x08,
        )

        val snapshot = BleContinuityParser.parse(frame)!!
        assertTrue(snapshot.isFlipped)
        assertEquals(0, snapshot.leftBattery.level)
        assertTrue(snapshot.leftBattery.isCharging)
        assertEquals(EarPlacement.IN_CASE, snapshot.leftPlacement)

        assertNull(snapshot.rightBattery.level)
        assertEquals(EarPlacement.UNKNOWN, snapshot.rightPlacement)
        assertNull(snapshot.caseBattery.level)
    }

    @Test
    fun parsesOutOfEarNotChargingPlacement() {
        val frame = buildProximityFrame(
            status = 0x20,
            budsByte = 0x55,
            caseByte = 0x05,
            lidByte = 0x09,
        )
        val snapshot = BleContinuityParser.parse(frame)!!
        assertEquals(EarPlacement.OUT_OF_EAR, snapshot.leftPlacement)
        assertEquals(EarPlacement.OUT_OF_EAR, snapshot.rightPlacement)
        assertEquals(50, snapshot.leftBattery.level)
    }

    @Test
    fun rejectsTruncatedOrNonProximityFrames() {
        assertNull(BleContinuityParser.parse(ByteArray(0)))
        assertNull(BleContinuityParser.parse(ByteArray(26)))

        val wrongType = buildProximityFrame()
        wrongType[0] = 0x10
        assertNull(BleContinuityParser.parse(wrongType))
    }
}
