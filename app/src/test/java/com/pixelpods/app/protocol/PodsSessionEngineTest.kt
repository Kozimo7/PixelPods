package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.CallPressAction
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HeadphoneModel
import com.pixelpods.app.model.HoldDuration
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.MicMode
import com.pixelpods.app.model.PodsPreferences
import com.pixelpods.app.model.PodsTelemetry
import com.pixelpods.app.model.PressSpeed
import com.pixelpods.app.model.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodsSessionEngineTest {

    private fun sampleSnapshot(
        modelIdRaw: Int = 0x2720,
        model: HeadphoneModel = HeadphoneModel.AIRPODS_PRO_3,
        leftBattery: BatteryReading = BatteryReading(80, false, TelemetrySource.BLE_COARSE),
        rightBattery: BatteryReading = BatteryReading(90, false, TelemetrySource.BLE_COARSE),
        caseBattery: BatteryReading = BatteryReading(70, false, TelemetrySource.BLE_COARSE),
        leftPlacement: EarPlacement = EarPlacement.IN_CASE,
        rightPlacement: EarPlacement = EarPlacement.IN_CASE,
        isFlipped: Boolean = false,
        lidState: CaseLidState = CaseLidState.OPEN,
        hasCaseContext: Boolean = lidState != CaseLidState.NOT_IN_CASE,
        isDecrypted: Boolean = false,
        rssi: Int = -50,
    ) = BleContinuitySnapshot(
        modelIdRaw = modelIdRaw,
        model = model,
        leftBattery = leftBattery,
        rightBattery = rightBattery,
        caseBattery = caseBattery,
        leftPlacement = leftPlacement,
        rightPlacement = rightPlacement,
        isFlipped = isFlipped,
        lidState = lidState,
        hasCaseContext = hasCaseContext,
        isDecrypted = isDecrypted,
        lidCounter = 1,
        rssi = rssi,
        rawStatusBytesHex = "24 89 07 01",
    )

    @Test
    fun handshakeSequenceRequestsProximityKeysOnlyWhenNotYetLoaded() {
        val prefs = PodsPreferences(oneBudAncEnabled = false)
        val connected = PodsSessionEngine.reduce(
            current = PodsTelemetry(),
            prefs = prefs,
            input = SessionInput.TransportConnected("createInsecureL2capSocket(0x1001)"),
        )
        assertEquals(ConnectionStatus.CONNECTED_AAP, connected.telemetry.status)
        assertEquals(1, connected.effects.size)
        assertEquals("Handshake", (connected.effects[0] as SessionEffect.SendAapPacket).description)

        // First HandshakeAck without stored proximity keys requests them once
        val ackWithoutKeys = PodsSessionEngine.reduce(
            current = connected.telemetry,
            prefs = prefs,
            input = SessionInput.InboundAapEvent(AapEvent.HandshakeAck),
        )
        assertEquals(
            listOf(
                "Enable Features",
                "Request Notifications",
                "Allow Off Mode",
                "Sync One-Bud ANC (false)",
                "Request Proximity Keys",
            ),
            ackWithoutKeys.effects.map { (it as SessionEffect.SendAapPacket).description },
        )

        // After ProximityKeysLoaded(true) or ProximityKeysUpdate, HandshakeAck skips key request
        val withKeysLoaded = PodsSessionEngine.reduce(
            current = connected.telemetry,
            prefs = prefs,
            input = SessionInput.ProximityKeysLoaded(hasKeys = true),
        ).telemetry
        assertTrue(withKeysLoaded.hasProximityKeys)

        val ackWithKeys = PodsSessionEngine.reduce(
            current = withKeysLoaded,
            prefs = prefs,
            input = SessionInput.InboundAapEvent(AapEvent.HandshakeAck),
        )
        assertEquals(
            listOf(
                "Enable Features",
                "Request Notifications",
                "Allow Off Mode",
                "Sync One-Bud ANC (false)",
            ),
            ackWithKeys.effects.map { (it as SessionEffect.SendAapPacket).description },
        )

        // ProximityKeysUpdate sets hasProximityKeys=true
        val afterKeyEvent = PodsSessionEngine.reduce(
            current = connected.telemetry,
            prefs = prefs,
            input = SessionInput.InboundAapEvent(
                AapEvent.ProximityKeysUpdate(irk = ByteArray(16), encKey = null),
            ),
        ).telemetry
        assertTrue(afterKeyEvent.hasProximityKeys)
    }

    @Test
    fun earDetectionResolvesLeftRightAndClearsStaleClosedLidWhenBothBudsOutOfCase() {
        val afterPrimary = PodsSessionEngine.reduce(
            current = PodsTelemetry(
                status = ConnectionStatus.CONNECTED_AAP,
                lidState = CaseLidState.CLOSED,
            ),
            prefs = PodsPreferences(),
            input = SessionInput.InboundAapEvent(AapEvent.PrimaryPodUpdate(isLeftPrimary = false)),
        ).telemetry
        assertFalse(afterPrimary.isPrimaryLeft)

        val afterEar = PodsSessionEngine.reduce(
            current = afterPrimary,
            prefs = PodsPreferences(),
            input = SessionInput.InboundAapEvent(
                AapEvent.EarDetectionUpdate(
                    primary = EarPlacement.IN_EAR,
                    secondary = EarPlacement.OUT_OF_EAR,
                ),
            ),
        ).telemetry

        assertEquals(EarPlacement.OUT_OF_EAR, afterEar.leftPlacement)
        assertEquals(EarPlacement.IN_EAR, afterEar.rightPlacement)
        assertEquals(CaseLidState.NOT_IN_CASE, afterEar.lidState)

        // Already-connected in-ear session with UNKNOWN lid immediately transitions to NOT_IN_CASE
        val fromUnknown = PodsSessionEngine.reduce(
            current = PodsTelemetry(
                status = ConnectionStatus.CONNECTED_AAP,
                lidState = CaseLidState.UNKNOWN,
            ),
            prefs = PodsPreferences(),
            input = SessionInput.InboundAapEvent(
                AapEvent.EarDetectionUpdate(
                    primary = EarPlacement.IN_EAR,
                    secondary = EarPlacement.IN_EAR,
                ),
            ),
        ).telemetry
        assertEquals(CaseLidState.NOT_IN_CASE, fromUnknown.lidState)
    }

    @Test
    fun aapBatteryUpdatePreservesLastKnownCaseBatteryAndIgnoresTransientNullBudReadings() {
        val initial = PodsTelemetry(
            status = ConnectionStatus.CONNECTED_AAP,
            leftBattery = BatteryReading(88, false, TelemetrySource.AAP_EXACT),
            rightBattery = BatteryReading(90, false, TelemetrySource.AAP_EXACT),
            caseBattery = BatteryReading(74, true, TelemetrySource.AAP_EXACT),
        )

        // Case reports out-of-contact sentinel (level=null), Left reports transient 255 (null),
        // Right updates to 89%.
        val updated = PodsSessionEngine.reduce(
            current = initial,
            prefs = PodsPreferences(),
            input = SessionInput.InboundAapEvent(
                AapEvent.BatteryUpdate(
                    left = BatteryReading(null, false, TelemetrySource.AAP_EXACT),
                    right = BatteryReading(89, false, TelemetrySource.AAP_EXACT),
                    case = BatteryReading(null, false, TelemetrySource.AAP_EXACT),
                ),
            ),
        ).telemetry

        assertEquals(88, updated.leftBattery.level)
        assertEquals(89, updated.rightBattery.level)
        assertEquals(74, updated.caseBattery.level)
        assertFalse(updated.caseBattery.isCharging) // cleared when case goes out of contact
    }

    @Test
    fun metadataUpdateResolvesSpecificHeadphoneModel() {
        val base = PodsTelemetry(
            status = ConnectionStatus.CONNECTED_AAP,
            model = HeadphoneModel.UNKNOWN,
        )
        val updated = PodsSessionEngine.reduce(
            current = base,
            prefs = PodsPreferences(),
            input = SessionInput.InboundAapEvent(
                AapEvent.MetadataUpdate(listOf("My AirPods", "A3048", "Apple Inc.")),
            ),
        ).telemetry
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_USBC, updated.model)
        assertEquals(listOf("My AirPods", "A3048", "Apple Inc."), updated.metadataStrings)
    }

    @Test
    fun commuterBleFilterIgnoresWeakOrMismatchedFramesAndAcceptsOwnerVerified() {
        val weakSnapshot = sampleSnapshot(rssi = -85)
        val ignored = PodsSessionEngine.reduce(
            current = PodsTelemetry(),
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(weakSnapshot, rssi = -85, isOwnerVerified = false),
        )
        assertEquals(ConnectionStatus.DISCONNECTED, ignored.telemetry.status)

        // Cryptographically owner-verified BLE passes even when RSSI is below commuter cutoff
        val ownerAccepted = PodsSessionEngine.reduce(
            current = PodsTelemetry(),
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(weakSnapshot, rssi = -85, isOwnerVerified = true),
        ).telemetry
        assertEquals(ConnectionStatus.BLE_NEARBY, ownerAccepted.status)
        assertTrue(ownerAccepted.isOwnerBleVerified)

        // While connected to AAP on confirmed AirPods Pro 3, a stranger's AirPods Pro 1 must NOT clobber state.
        val strangerSnapshot = sampleSnapshot(
            modelIdRaw = 0x0E20,
            model = HeadphoneModel.AIRPODS_PRO_1,
            rssi = -50,
            lidState = CaseLidState.OPEN,
        )
        val aapState = PodsTelemetry(
            status = ConnectionStatus.CONNECTED_AAP,
            model = HeadphoneModel.AIRPODS_PRO_3,
            detectedBleModelHex = "0x2720",
            leftBattery = BatteryReading(84, false, TelemetrySource.AAP_EXACT),
            lidState = CaseLidState.CLOSED,
        )
        val preserved = PodsSessionEngine.reduce(
            current = aapState,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(strangerSnapshot, rssi = -50),
        ).telemetry
        assertEquals(HeadphoneModel.AIRPODS_PRO_3, preserved.model)
        assertEquals(84, preserved.leftBattery.level)
        assertFalse(preserved.isLidOpen)
        assertEquals(CaseLidState.CLOSED, preserved.lidState)
    }

    @Test
    fun connectedBleMergesCaseBatteryModelDiscoveryAndRespectsUnknownLid() {
        // Unconfirmed AAP session discovers model + case battery + open lid from first nearby BLE frame
        val unconfirmedAap = PodsTelemetry(
            status = ConnectionStatus.CONNECTED_AAP,
            model = HeadphoneModel.AIRPODS_PRO_3,
            detectedBleModelHex = null,
            leftBattery = BatteryReading(91, false, TelemetrySource.AAP_EXACT),
            caseBattery = BatteryReading(),
            lidState = CaseLidState.UNKNOWN,
        )
        val decryptedSnap = sampleSnapshot(
            modelIdRaw = 0x2420,
            model = HeadphoneModel.AIRPODS_PRO_2_USBC,
            caseBattery = BatteryReading(68, true, TelemetrySource.BLE_EXACT),
            lidState = CaseLidState.OPEN,
            isDecrypted = true,
            rssi = -48,
        )
        val merged = PodsSessionEngine.reduce(
            current = unconfirmedAap,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(decryptedSnap, rssi = -48, isOwnerVerified = true),
        ).telemetry
        assertEquals(HeadphoneModel.AIRPODS_PRO_2_USBC, merged.model)
        assertEquals("0x2420", merged.detectedBleModelHex)
        assertEquals(68, merged.caseBattery.level)
        assertEquals(TelemetrySource.BLE_EXACT, merged.caseBattery.source)
        assertEquals(CaseLidState.OPEN, merged.lidState)
        assertTrue(merged.isOwnerBleVerified)

        // Ambiguous UNKNOWN lid frame must never clobber existing OPEN lid state
        val unknownLidSnap = decryptedSnap.copy(lidState = CaseLidState.UNKNOWN)
        val afterUnknown = PodsSessionEngine.reduce(
            current = merged,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(unknownLidSnap, rssi = -48, isOwnerVerified = true),
        ).telemetry
        assertEquals(CaseLidState.OPEN, afterUnknown.lidState)

        // Decrypted BLE_EXACT case battery updates even over prior AAP_EXACT case battery
        val withAapCase = merged.copy(
            caseBattery = BatteryReading(65, false, TelemetrySource.AAP_EXACT),
        )
        val refreshedCase = PodsSessionEngine.reduce(
            current = withAapCase,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(decryptedSnap, rssi = -48, isOwnerVerified = true),
        ).telemetry
        assertEquals(68, refreshedCase.caseBattery.level)
        assertEquals(TelemetrySource.BLE_EXACT, refreshedCase.caseBattery.source)

        // Partially-decrypted frame whose case fell back to BLE_COARSE must NOT downgrade AAP_EXACT or BLE_EXACT
        val partialCoarseCaseSnap = decryptedSnap.copy(
            caseBattery = BatteryReading(60, false, TelemetrySource.BLE_COARSE),
            isDecrypted = true,
        )
        val preservedAapCase = PodsSessionEngine.reduce(
            current = withAapCase,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(partialCoarseCaseSnap, rssi = -48, isOwnerVerified = true),
        ).telemetry
        assertEquals(65, preservedAapCase.caseBattery.level)
        assertEquals(TelemetrySource.AAP_EXACT, preservedAapCase.caseBattery.source)

        val preservedBleExactCase = PodsSessionEngine.reduce(
            current = refreshedCase,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(partialCoarseCaseSnap, rssi = -48, isOwnerVerified = true),
        ).telemetry
        assertEquals(68, preservedBleExactCase.caseBattery.level)
        assertEquals(TelemetrySource.BLE_EXACT, preservedBleExactCase.caseBattery.source)
    }

    @Test
    fun disconnectedBlePreservesLastKnownCaseBatteryAndDoesNotClobberLidWithUnknown() {
        val initialSnap = sampleSnapshot(
            caseBattery = BatteryReading(72, true, TelemetrySource.BLE_EXACT),
            lidState = CaseLidState.OPEN,
            isDecrypted = true,
        )
        val s1 = PodsSessionEngine.reduce(
            current = PodsTelemetry(),
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(initialSnap, rssi = -50, isOwnerVerified = true),
        ).telemetry
        assertEquals(72, s1.caseBattery.level)
        assertEquals(CaseLidState.OPEN, s1.lidState)

        // Next BLE frame has null case battery and UNKNOWN lid -> preserve 72% (not charging) & OPEN
        val laterSnap = sampleSnapshot(
            caseBattery = BatteryReading(null, false, TelemetrySource.BLE_COARSE),
            lidState = CaseLidState.UNKNOWN,
        )
        val s2 = PodsSessionEngine.reduce(
            current = s1,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(laterSnap, rssi = -50, isOwnerVerified = true),
        ).telemetry
        assertEquals(72, s2.caseBattery.level)
        assertFalse(s2.caseBattery.isCharging)
        assertEquals(CaseLidState.OPEN, s2.lidState)
    }

    @Test
    fun bleLidTimedOutTransitionsOpenBasedOnBudPlacement() {
        val inCase = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.IN_CASE,
            rightPlacement = EarPlacement.IN_EAR,
        )
        assertEquals(
            CaseLidState.CLOSED,
            PodsSessionEngine.reduce(inCase, PodsPreferences(), SessionInput.BleLidTimedOut).telemetry.lidState,
        )

        val bothOut = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.OUT_OF_EAR,
        )
        assertEquals(
            CaseLidState.NOT_IN_CASE,
            PodsSessionEngine.reduce(bothOut, PodsPreferences(), SessionInput.BleLidTimedOut).telemetry.lidState,
        )

        val unknownPlacement = PodsTelemetry(
            lidState = CaseLidState.OPEN,
            leftPlacement = EarPlacement.UNKNOWN,
            rightPlacement = EarPlacement.UNKNOWN,
        )
        assertEquals(
            CaseLidState.UNKNOWN,
            PodsSessionEngine.reduce(unknownPlacement, PodsPreferences(), SessionInput.BleLidTimedOut).telemetry.lidState,
        )
    }

    @Test
    fun disconnectClearsStaleAapTelemetryAndResetsLidState() {
        val mixed = PodsTelemetry(
            status = ConnectionStatus.CONNECTED_AAP,
            l2capStrategy = "createInsecureL2capSocket(0x1001)",
            leftBattery = BatteryReading(80, false, TelemetrySource.BLE_COARSE),
            rightBattery = BatteryReading(83, false, TelemetrySource.AAP_EXACT),
            caseBattery = BatteryReading(75, false, TelemetrySource.AAP_EXACT),
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.IN_EAR,
            lidState = CaseLidState.OPEN,
            hasProximityKeys = true,
        )
        assertEquals(TelemetrySource.AAP_EXACT, mixed.activeTelemetrySource)

        val disconnected = PodsSessionEngine.reduce(
            current = mixed,
            prefs = PodsPreferences(),
            input = SessionInput.TransportDisconnected(error = null),
        ).telemetry
        assertEquals(ConnectionStatus.DISCONNECTED, disconnected.status)
        assertNull(disconnected.l2capStrategy)
        assertEquals(80, disconnected.leftBattery.level) // BLE_COARSE kept if present
        assertNull(disconnected.rightBattery.level) // AAP_EXACT cleared
        assertNull(disconnected.caseBattery.level) // AAP_EXACT case cleared on full disconnect
        assertEquals(EarPlacement.UNKNOWN, disconnected.leftPlacement)
        assertEquals(EarPlacement.UNKNOWN, disconnected.rightPlacement)
        assertEquals(CaseLidState.UNKNOWN, disconnected.lidState)
        assertTrue(disconnected.hasProximityKeys) // persisted keys stay marked loaded
    }

    @Test
    fun updatesPersonalizedVolumeAndLoudSoundReduction() {
        val t1 = PodsSessionEngine.reduce(
            current = PodsTelemetry(status = ConnectionStatus.CONNECTED_AAP),
            prefs = PodsPreferences(),
            input = SessionInput.InboundAapEvent(AapEvent.ControlSettingUpdate.PersonalizedVolume(true)),
        ).telemetry
        assertTrue(t1.personalizedVolumeEnabled)

        val t2 = PodsSessionEngine.reduce(
            current = t1,
            prefs = PodsPreferences(),
            input = SessionInput.InboundAapEvent(AapEvent.ControlSettingUpdate.LoudSoundReduction(true)),
        ).telemetry
        assertTrue(t2.loudSoundReductionEnabled)
    }

    @Test
    fun updatesM3ControlsAndDeviceSettings() {
        val base = PodsTelemetry(status = ConnectionStatus.CONNECTED_AAP)
        val events = listOf(
            AapEvent.ControlSettingUpdate.PressHoldModesUpdate(setOf(ListeningMode.ANC, ListeningMode.OFF)),
            AapEvent.ControlSettingUpdate.SwipeVolumeUpdate(false),
            AapEvent.ControlSettingUpdate.PressSpeedUpdate(PressSpeed.SLOWEST),
            AapEvent.ControlSettingUpdate.HoldDurationUpdate(HoldDuration.SHORTER),
            AapEvent.ControlSettingUpdate.CallControlsUpdate(CallPressAction.DOUBLE_PRESS, CallPressAction.SINGLE_PRESS),
            AapEvent.ControlSettingUpdate.MicModeUpdate(MicMode.ALWAYS_RIGHT),
            AapEvent.ControlSettingUpdate.ToneVolumeUpdate(70),
            AapEvent.ControlSettingUpdate.CaseSoundsUpdate(false),
            AapEvent.ControlSettingUpdate.AllowOffUpdate(true),
        )
        val updated = events.fold(base) { acc, ev ->
            PodsSessionEngine.reduce(acc, PodsPreferences(), SessionInput.InboundAapEvent(ev)).telemetry
        }
        assertEquals(setOf(ListeningMode.ANC, ListeningMode.OFF), updated.pressHoldModes)
        assertFalse(updated.swipeVolumeEnabled)
        assertEquals(PressSpeed.SLOWEST, updated.pressSpeed)
        assertEquals(HoldDuration.SHORTER, updated.holdDuration)
        assertEquals(CallPressAction.DOUBLE_PRESS, updated.muteCallAction)
        assertEquals(CallPressAction.SINGLE_PRESS, updated.endCallAction)
        assertEquals(MicMode.ALWAYS_RIGHT, updated.micMode)
        assertEquals(70, updated.toneVolume)
        assertFalse(updated.caseSoundsEnabled)
    }
}
