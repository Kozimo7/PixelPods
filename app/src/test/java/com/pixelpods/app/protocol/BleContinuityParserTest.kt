package com.pixelpods.app.protocol

import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HeadphoneModel
import com.pixelpods.app.model.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class BleContinuityParserTest {

    private fun buildProximityFrame(
        modelHi: Int = 0x27,
        modelLo: Int = 0x20,
        status: Int = 0x20,
        budsByte: Int = 0x89,
        caseByte: Int = 0x47,
        lidByte: Int = 0x01,
        size: Int = 27,
        encryptedTail: ByteArray? = null,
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
        if (encryptedTail != null && size >= 27) {
            encryptedTail.copyInto(frame, destinationOffset = 11)
        }
        return frame
    }

    private fun encryptTail(encKey: ByteArray, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(encKey, "AES"))
        return cipher.doFinal(plaintext)
    }

    @Test
    fun parsesNormalOrientationSwappedNibbleFixAndOpenLidWithBothInCase() {
        // status=0x24 -> bit 5 set (not flipped, Left primary), bit 2 set (both pods in case)
        // budsByte=0x89 -> !isFlipped: Left=lower nibble (9 -> 90%), Right=upper nibble (8 -> 80%)
        // caseByte=0x47 -> case charging (0x04), case=7 (70%)
        // lidByte=0x03 -> bit 3 clear -> lid OPEN (reliable because both pods in case)
        val frame = buildProximityFrame(
            modelHi = 0x27,
            modelLo = 0x20,
            status = 0x24,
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
        assertEquals(90, snapshot.leftBattery.level)
        assertEquals(80, snapshot.rightBattery.level)
        assertEquals(70, snapshot.caseBattery.level)
        assertFalse(snapshot.leftBattery.isCharging)
        assertFalse(snapshot.rightBattery.isCharging)
        assertTrue(snapshot.caseBattery.isCharging)
        assertEquals(TelemetrySource.BLE_COARSE, snapshot.leftBattery.source)
        assertEquals(EarPlacement.IN_CASE, snapshot.leftPlacement)
        assertEquals(EarPlacement.IN_CASE, snapshot.rightPlacement)
        assertEquals(CaseLidState.OPEN, snapshot.lidState)
        assertTrue(snapshot.isLidOpen)
        assertTrue(snapshot.hasCaseContext)
        assertFalse(snapshot.isDecrypted)
        assertEquals(3, snapshot.lidCounter)
        assertEquals(-52, snapshot.rssi)
        assertEquals("24 89 47 03", snapshot.rawStatusBytesHex)
    }

    @Test
    fun parsesClosedCaseWhenThisPodIsInCaseAndBit3Set() {
        // status=0x60 -> bit 6 (this pod in case) + bit 5 (Left primary)
        val frame = buildProximityFrame(
            status = 0x60,
            budsByte = 0x78,
            caseByte = 0x16,
            lidByte = 0x08,
        )

        val snapshot = BleContinuityParser.parse(frame)!!
        assertEquals(CaseLidState.CLOSED, snapshot.lidState)
        assertFalse(snapshot.isLidOpen)
        assertTrue(snapshot.hasCaseContext)
    }

    @Test
    fun outOfCaseBudWithNoCaseBitsReportsNotInCaseEvenWhenLidBitClear() {
        // status=0x2A -> bit 5 set (Left primary), both buds IN_EAR (0x02 | 0x08), NO case bits
        // lidByte=0x03 -> bit 3 clear, yet neither bud is in the case -> MUST report NOT_IN_CASE!
        val frame = buildProximityFrame(
            status = 0x2A,
            budsByte = 0x89,
            caseByte = 0x0F,
            lidByte = 0x03,
        )

        val snapshot = BleContinuityParser.parse(frame)!!
        assertEquals(EarPlacement.IN_EAR, snapshot.leftPlacement)
        assertEquals(EarPlacement.IN_EAR, snapshot.rightPlacement)
        assertEquals(CaseLidState.NOT_IN_CASE, snapshot.lidState)
        assertFalse(snapshot.isLidOpen)
        assertFalse(snapshot.hasCaseContext)
    }

    @Test
    fun bit4OnlyOutOfCaseFrameReportsUnknownLidToPreventPhantomOpen() {
        // status=0x32 -> bit 5 (Left primary), bit 4 (one pod in case), bit 1 (Left in ear),
        // bit 6 CLEAR (the broadcasting pod is NOT in the case) -> lid byte is stale!
        val frame = buildProximityFrame(
            status = 0x32,
            budsByte = 0x78,
            caseByte = 0x26,
            lidByte = 0x01, // bit 3 clear would falsely look OPEN without reliability gate
        )

        val snapshot = BleContinuityParser.parse(frame)!!
        assertEquals(CaseLidState.UNKNOWN, snapshot.lidState)
        assertFalse(snapshot.isLidOpen)
        assertTrue(snapshot.hasCaseContext)
        assertEquals(EarPlacement.IN_EAR, snapshot.leftPlacement)
        assertEquals(EarPlacement.IN_CASE, snapshot.rightPlacement)
    }

    @Test
    fun appliesBit6XorToInEarBitsWhenBroadcastingPodIsInCase() {
        // Left is primary (!isFlipped, bit 5 set), broadcasting pod is IN CASE (bit 6 set),
        // Right is in ear -> xorFactor = false xor true = true ->
        // leftInEar reads bit 3 (0x08), rightInEar reads bit 1 (0x02).
        // Set bit 1 (0x02) -> Right in ear, Left in case!
        val frame = buildProximityFrame(
            status = 0x62, // 0x40 | 0x20 | 0x02
            budsByte = 0x89,
            caseByte = 0x17, // primary (Left) charging
            lidByte = 0x09,
        )

        val snapshot = BleContinuityParser.parse(frame)!!
        assertFalse(snapshot.isFlipped)
        assertEquals(EarPlacement.IN_CASE, snapshot.leftPlacement)
        assertEquals(EarPlacement.IN_EAR, snapshot.rightPlacement)
        assertEquals(CaseLidState.CLOSED, snapshot.lidState)
    }

    @Test
    fun parsesFlippedOrientationAndMissingNibble() {
        // status=0x00 -> bit 5 clear (flipped, Right primary), neither bud in ear, no case bits
        // budsByte=0xF0 -> isFlipped: Left=upper nibble (0xF -> null), Right=lower nibble (0x0 -> 0%)
        // caseByte=0x1B -> primary (Right) charging (0x01), case=11 (out of 0..10 -> null)
        val frame = buildProximityFrame(
            status = 0x00,
            budsByte = 0xF0,
            caseByte = 0x1B,
            lidByte = 0x08,
        )

        val snapshot = BleContinuityParser.parse(frame)!!
        assertTrue(snapshot.isFlipped)
        assertNull(snapshot.leftBattery.level)
        assertEquals(EarPlacement.UNKNOWN, snapshot.leftPlacement)

        assertEquals(0, snapshot.rightBattery.level)
        assertTrue(snapshot.rightBattery.isCharging)
        assertEquals(EarPlacement.IN_CASE, snapshot.rightPlacement)
        assertNull(snapshot.caseBattery.level)
        assertEquals(CaseLidState.NOT_IN_CASE, snapshot.lidState)
    }

    @Test
    fun decryptsExactOnePercentBatteriesAndRespectsFlip() {
        val encKey = ProximityCrypto.hexToBytes("3A9C8157E6447FF2FB8E07636C99E129")!!
        // Plaintext bytes: [0]=header, [1]=primary, [2]=secondary, [3]=case
        val plaintext = ByteArray(16).apply {
            this[1] = (0x80 or 83).toByte() // primary: 83% charging
            this[2] = 91.toByte()           // secondary: 91% discharging
            this[3] = (0x80 or 64).toByte() // case: 64% charging
        }
        val tail = encryptTail(encKey, plaintext)

        // Normal (!isFlipped): Left=idx 1 (83% charging), Right=idx 2 (91%), Case=idx 3 (64% charging)
        val normalFrame = buildProximityFrame(
            status = 0x60,
            budsByte = 0x98,
            caseByte = 0x56, // primary (Left) + case charging, case=60%
            lidByte = 0x02,
            encryptedTail = tail,
        )
        val normalSnap = BleContinuityParser.parse(normalFrame, rssi = -48, encKey = encKey)!!
        assertTrue(normalSnap.isDecrypted)
        assertEquals(83, normalSnap.leftBattery.level)
        assertTrue(normalSnap.leftBattery.isCharging)
        assertEquals(TelemetrySource.BLE_EXACT, normalSnap.leftBattery.source)
        assertEquals(91, normalSnap.rightBattery.level)
        assertFalse(normalSnap.rightBattery.isCharging)
        assertEquals(TelemetrySource.BLE_EXACT, normalSnap.rightBattery.source)
        assertEquals(64, normalSnap.caseBattery.level)
        assertTrue(normalSnap.caseBattery.isCharging)
        assertEquals(TelemetrySource.BLE_EXACT, normalSnap.caseBattery.source)

        // Flipped (isFlipped): Left=idx 2 (91%), Right=idx 1 (83% charging)
        val flippedFrame = buildProximityFrame(
            status = 0x40,
            budsByte = 0x98,
            caseByte = 0x56, // primary (Right) + case charging, case=60%
            lidByte = 0x02,
            encryptedTail = tail,
        )
        val flippedSnap = BleContinuityParser.parse(flippedFrame, rssi = -48, encKey = encKey)!!
        assertTrue(flippedSnap.isDecrypted)
        assertEquals(91, flippedSnap.leftBattery.level)
        assertFalse(flippedSnap.leftBattery.isCharging)
        assertEquals(83, flippedSnap.rightBattery.level)
        assertTrue(flippedSnap.rightBattery.isCharging)
    }

    @Test
    fun fallsBackToCoarseWhenDecryptedBytesAreInvalidOrSentinel() {
        val encKey = ProximityCrypto.hexToBytes("3A9C8157E6447FF2FB8E07636C99E129")!!
        // All 3 decrypted slots unavailable (0xFF / 0x7F / 120) -> graceful fallback to BLE_COARSE
        val invalidPlaintext = ByteArray(16).apply {
            this[1] = 0xFF.toByte()
            this[2] = 0x7F.toByte()
            this[3] = 120.toByte()
        }
        val frame = buildProximityFrame(
            status = 0x24,
            budsByte = 0x78, // !isFlipped -> Left=80%, Right=70%
            caseByte = 0x06, // Case=60%
            lidByte = 0x01,
            encryptedTail = encryptTail(encKey, invalidPlaintext),
        )

        val snap = BleContinuityParser.parse(frame, encKey = encKey)!!
        assertFalse(snap.isDecrypted)
        assertEquals(80, snap.leftBattery.level)
        assertEquals(70, snap.rightBattery.level)
        assertEquals(60, snap.caseBattery.level)
        assertEquals(TelemetrySource.BLE_COARSE, snap.leftBattery.source)
    }

    @Test
    fun findsProximityPairingTlvPrecededByAnotherContinuityTlv() {
        val precedingTlv = byteArrayOf(0x10, 0x05, 0x01, 0x02, 0x03, 0x04, 0x05)
        val proximityFrame = buildProximityFrame(
            modelHi = 0x1B,
            modelLo = 0x20, // AirPods 4 (ANC)
            status = 0x24,
            budsByte = 0x67, // Left=70%, Right=60%
            caseByte = 0x08, // Case=80%
            lidByte = 0x01,
        )
        val combined = precedingTlv + proximityFrame

        val snap = BleContinuityParser.parse(combined, rssi = -55)
        assertNotNull(snap)
        snap!!
        assertEquals(HeadphoneModel.AIRPODS_4_ANC, snap.model)
        assertEquals(70, snap.leftBattery.level)
        assertEquals(60, snap.rightBattery.level)
        assertEquals(80, snap.caseBattery.level)
        assertEquals(CaseLidState.OPEN, snap.lidState)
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
        assertEquals(CaseLidState.NOT_IN_CASE, snapshot.lidState)
    }

    @Test
    fun rejectsTruncatedOrNonProximityFrames() {
        assertNull(BleContinuityParser.parse(ByteArray(0)))
        assertNull(BleContinuityParser.parse(ByteArray(26)))

        val wrongType = buildProximityFrame()
        wrongType[0] = 0x10
        assertNull(BleContinuityParser.parse(wrongType))
    }

    @Test
    fun rejectsWrongKeyPlaintextThatAccidentallyLandsIn0To100Range() {
        val encKey = ProximityCrypto.hexToBytes("3A9C8157E6447FF2FB8E07636C99E129")!!
        // Random-looking bytes in 0..100 that diverge from coarse nibbles (80/90/60) or charge flags
        val bogusPlaintext = ByteArray(16).apply {
            this[1] = 22.toByte() // diverges from 80% by 58%
            this[2] = 91.toByte()
            this[3] = 61.toByte()
        }
        val frame = buildProximityFrame(
            status = 0x24,
            budsByte = 0x98,
            caseByte = 0x06,
            lidByte = 0x01,
            encryptedTail = encryptTail(encKey, bogusPlaintext),
        )
        val snap = BleContinuityParser.parse(frame, encKey = encKey)!!
        assertFalse(snap.isDecrypted)
        assertEquals(TelemetrySource.BLE_COARSE, snap.leftBattery.source)
        assertEquals(80, snap.leftBattery.level)

        // Charge-flag mismatch also falls back to BLE_COARSE even when levels are close
        val mismatchChargePlaintext = ByteArray(16).apply {
            this[1] = (0x80 or 81).toByte() // claims charging, coarse says not charging
            this[2] = 91.toByte()
            this[3] = 62.toByte()
        }
        val frameChargeMismatch = buildProximityFrame(
            status = 0x24,
            budsByte = 0x98,
            caseByte = 0x06,
            lidByte = 0x01,
            encryptedTail = encryptTail(encKey, mismatchChargePlaintext),
        )
        val snapMismatch = BleContinuityParser.parse(frameChargeMismatch, encKey = encKey)!!
        assertFalse(snapMismatch.isDecrypted)
        assertEquals(TelemetrySource.BLE_COARSE, snapMismatch.caseBattery.source)
    }

    @Test
    fun deducesInCasePlacementFor100PercentNonChargingBud() {
        // Normal (!isFlipped): this pod (Left) in case at 100%, NOT charging (caseByte=0x08)
        val normalThisInCase = buildProximityFrame(
            status = 0x60, // bit 6 (this pod in case) + bit 5 (Left primary)
            budsByte = 0xAA, // both 100%
            caseByte = 0x08, // no charging flags, case=80%
            lidByte = 0x01,
        )
        val snap1 = BleContinuityParser.parse(normalThisInCase)!!
        assertEquals(EarPlacement.IN_CASE, snap1.leftPlacement)
        assertEquals(EarPlacement.OUT_OF_EAR, snap1.rightPlacement)

        // Normal (!isFlipped): other pod (Right) in case at 100%, NOT charging
        val normalOtherInCase = buildProximityFrame(
            status = 0x32, // bit 5 (Left primary), bit 4 (one pod in case), bit 1 (Left in ear)
            budsByte = 0xAA,
            caseByte = 0x08,
            lidByte = 0x01,
        )
        val snap2 = BleContinuityParser.parse(normalOtherInCase)!!
        assertEquals(EarPlacement.IN_EAR, snap2.leftPlacement)
        assertEquals(EarPlacement.IN_CASE, snap2.rightPlacement)

        // Flipped (isFlipped): this pod (Right) in case at 100%, NOT charging
        val flippedThisInCase = buildProximityFrame(
            status = 0x40, // bit 6 (this pod in case), bit 5 clear (Right primary)
            budsByte = 0xAA,
            caseByte = 0x08,
            lidByte = 0x01,
        )
        val snap3 = BleContinuityParser.parse(flippedThisInCase)!!
        assertEquals(EarPlacement.OUT_OF_EAR, snap3.leftPlacement)
        assertEquals(EarPlacement.IN_CASE, snap3.rightPlacement)

        // Flipped (isFlipped): other pod (Left) in case at 100%, NOT charging
        val flippedOtherInCase = buildProximityFrame(
            status = 0x12, // bit 4 (one pod in case), bit 1 (Right in ear), bit 5 clear (Right primary)
            budsByte = 0xAA,
            caseByte = 0x08,
            lidByte = 0x01,
        )
        val snap4 = BleContinuityParser.parse(flippedOtherInCase)!!
        assertEquals(EarPlacement.IN_CASE, snap4.leftPlacement)
        assertEquals(EarPlacement.IN_EAR, snap4.rightPlacement)
    }
}
