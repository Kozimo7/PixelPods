package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.CallPressAction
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

    @Test
    fun handshakeSequenceSyncsAllowOffAndSavedOneBudPreference() {
        val prefs = PodsPreferences(oneBudAncEnabled = false)
        val connected = PodsSessionEngine.reduce(
            current = PodsTelemetry(),
            prefs = prefs,
            input = SessionInput.TransportConnected("createInsecureL2capSocket(0x1001)"),
        )
        assertEquals(ConnectionStatus.CONNECTED_AAP, connected.telemetry.status)
        assertEquals(1, connected.effects.size)
        assertEquals("Handshake", (connected.effects[0] as SessionEffect.SendAapPacket).description)

        val ack = PodsSessionEngine.reduce(
            current = connected.telemetry,
            prefs = prefs,
            input = SessionInput.InboundAapEvent(AapEvent.HandshakeAck),
        )
        val descriptions = ack.effects.map { (it as SessionEffect.SendAapPacket).description }
        assertEquals(
            listOf(
                "Enable Features",
                "Request Notifications",
                "Allow Off Mode",
                "Sync One-Bud ANC (false)",
            ),
            descriptions,
        )
    }

    @Test
    fun earDetectionResolvesLeftAndRightBasedOnPrimaryPod() {
        // When Right bud is primary (isPrimaryLeft = false), primary=IN_EAR, secondary=OUT_OF_EAR
        // must update rightPlacement=IN_EAR and leftPlacement=OUT_OF_EAR.
        val afterPrimary = PodsSessionEngine.reduce(
            current = PodsTelemetry(status = ConnectionStatus.CONNECTED_AAP),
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
    }

    @Test
    fun commuterBleFilterIgnoresWeakOrMismatchedFrames() {
        val weakSnapshot = BleContinuitySnapshot(
            modelIdRaw = 0x2720,
            model = HeadphoneModel.AIRPODS_PRO_3,
            leftBattery = BatteryReading(80, false, TelemetrySource.BLE_COARSE),
            rightBattery = BatteryReading(90, false, TelemetrySource.BLE_COARSE),
            caseBattery = BatteryReading(70, false, TelemetrySource.BLE_COARSE),
            leftPlacement = EarPlacement.IN_CASE,
            rightPlacement = EarPlacement.IN_CASE,
            isFlipped = false,
            isLidOpen = true,
            lidCounter = 1,
            rssi = -85,
            rawStatusBytesHex = "20 89 07 01",
        )
        val ignored = PodsSessionEngine.reduce(
            current = PodsTelemetry(),
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(weakSnapshot, rssi = -85),
        )
        assertEquals(ConnectionStatus.DISCONNECTED, ignored.telemetry.status)

        // While connected to AAP on AirPods Pro 3, a stranger's AirPods Pro 1 nearby must NOT clobber state.
        val strangerSnapshot = weakSnapshot.copy(
            modelIdRaw = 0x0E20,
            model = HeadphoneModel.AIRPODS_PRO_1,
            rssi = -50,
            isLidOpen = true,
        )
        val aapState = PodsTelemetry(
            status = ConnectionStatus.CONNECTED_AAP,
            model = HeadphoneModel.AIRPODS_PRO_3,
            leftBattery = BatteryReading(84, false, TelemetrySource.AAP_EXACT),
            isLidOpen = false,
        )
        val preserved = PodsSessionEngine.reduce(
            current = aapState,
            prefs = PodsPreferences(),
            input = SessionInput.BleSnapshot(strangerSnapshot, rssi = -50),
        ).telemetry
        assertEquals(HeadphoneModel.AIRPODS_PRO_3, preserved.model)
        assertEquals(84, preserved.leftBattery.level)
        assertFalse(preserved.isLidOpen)
    }

    @Test
    fun disconnectClearsStaleAapTelemetryAndTelemetrySourcePrefersAap() {
        val mixed = PodsTelemetry(
            status = ConnectionStatus.CONNECTED_AAP,
            l2capStrategy = "createInsecureL2capSocket(0x1001)",
            leftBattery = BatteryReading(80, false, TelemetrySource.BLE_COARSE),
            rightBattery = BatteryReading(83, false, TelemetrySource.AAP_EXACT),
            leftPlacement = EarPlacement.IN_EAR,
            rightPlacement = EarPlacement.IN_EAR,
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
        assertEquals(EarPlacement.UNKNOWN, disconnected.leftPlacement)
        assertEquals(EarPlacement.UNKNOWN, disconnected.rightPlacement)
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
