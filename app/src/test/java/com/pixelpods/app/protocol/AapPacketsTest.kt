package com.pixelpods.app.protocol

import com.pixelpods.app.model.CallPressAction
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HoldDuration
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.MicMode
import com.pixelpods.app.model.PressSpeed
import com.pixelpods.app.model.TelemetrySource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AapPacketsTest {

    @Test
    fun buildersProduceExpectedWireBytes() {
        assertEquals(
            "00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00",
            AapPackets.toHexString(AapPackets.handshake()),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x0D, 0x04, 0x00, 0x00, 0x00),
            AapPackets.setListeningMode(ListeningMode.ADAPTIVE),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x1B, 0x01, 0x00, 0x00, 0x00),
            AapPackets.setOneBudAnc(true),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x28, 0x02, 0x00, 0x00, 0x00),
            AapPackets.setConversationAwareness(false),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x2E, 100, 0x00, 0x00, 0x00),
            AapPackets.setAdaptiveNoiseLevel(150),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x2E, 0, 0x00, 0x00, 0x00),
            AapPackets.setAdaptiveNoiseLevel(-15),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x34, 0x01, 0x00, 0x00, 0x00),
            AapPackets.setAllowOff(true),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x26, 0x01, 0x00, 0x00, 0x00),
            AapPackets.setPersonalizedVolume(true),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x33, 0x01, 0x00, 0x00, 0x00),
            AapPackets.setLoudSoundReduction(true),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x30, 0x00, 0x05, 0x00),
            AapPackets.requestProximityKeys(),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x1F, 65, 65, 0x00, 0x00),
            AapPackets.setToneVolume(65),
        )
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x1F, 15, 15, 0x00, 0x00),
            AapPackets.setToneVolume(5),
        )
    }

    @Test
    fun parsesExactBatteryUpdateIncludingOptimizedChargingAndDisconnectedSentinels() {
        // Left(0x04)=87% discharging(0x02)
        // Right(0x02)=91% optimized charging(0x05) -> MUST mark isCharging=true
        // Case(0x08)=level 255 (>100) + rawStatus 0x01 -> unavailable must NOT mark isCharging=true
        val packet = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x04, 0x00, 0x03,
            0x04, 0x01, 87, 0x02, 0x01,
            0x02, 0x01, 91, 0x05, 0x01,
            0x08, 0x01, 0xFF.toByte(), 0x01, 0x01,
        )

        val event = AapPackets.parseInbound(packet) as AapEvent.BatteryUpdate
        assertEquals(87, event.left?.level)
        assertFalse(event.left!!.isCharging)
        assertEquals(TelemetrySource.AAP_EXACT, event.left?.source)

        assertEquals(91, event.right?.level)
        assertTrue(event.right!!.isCharging)

        assertNull(event.case?.level)
        assertFalse(event.case!!.isCharging)
        assertTrue(event.summary().contains("87%"))

        // Hardware-verified status=0x04 rules:
        // status=0x04 + level=0 -> unavailable (null)
        // status=0x04 + level in 1..100 -> KEEP level with isCharging=false
        val status04Packet = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x04, 0x00, 0x02,
            0x08, 0x01, 0, 0x04, 0x01,
            0x04, 0x01, 64, 0x04, 0x01,
        )
        val status04Event = AapPackets.parseInbound(status04Packet) as AapEvent.BatteryUpdate
        assertNull(status04Event.case?.level)
        assertFalse(status04Event.case!!.isCharging)
        assertEquals(64, status04Event.left?.level)
        assertFalse(status04Event.left!!.isCharging)
    }

    @Test
    fun parsesProximityKeysResponseAndNeverLeaksHexInSummary() {
        val expectedIrk = ByteArray(16) { (0x10 + it).toByte() }
        val expectedEnc = ByteArray(16) { (0xA0 + it).toByte() }
        val frame = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x31, 0x00, 0x02,
            0x01, 0x00, 0x10, 0x00,
        ) + expectedIrk + byteArrayOf(
            0x04, 0x00, 0x10, 0x00,
        ) + expectedEnc

        val event = AapPackets.parseInbound(frame) as AapEvent.ProximityKeysUpdate
        assertArrayEquals(expectedIrk, event.irk)
        assertArrayEquals(expectedEnc, event.encKey)

        val summary = event.summary()
        assertTrue(summary.contains("IRK"))
        assertTrue(summary.contains("ENC"))
        assertFalse(summary.contains("101112", ignoreCase = true))
        assertFalse(summary.contains("A0A1A2", ignoreCase = true))
        assertFalse(summary.contains("10 11 12", ignoreCase = true))

        // Single-key (IRK-only) frame is also valid
        val irkOnlyFrame = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x31, 0x00, 0x01,
            0x01, 0x00, 0x10, 0x00,
        ) + expectedIrk
        val irkOnly = AapPackets.parseInbound(irkOnlyFrame) as AapEvent.ProximityKeysUpdate
        assertArrayEquals(expectedIrk, irkOnly.irk)
        assertNull(irkOnly.encKey)

        // Truncated 0x31 frame returns RawUnknown
        val truncated = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x31, 0x00, 0x01, 0x01, 0x00, 0x10, 0x00, 0x01)
        assertTrue(AapPackets.parseInbound(truncated) is AapEvent.RawUnknown)
    }

    @Test
    fun parsesEarDetectionPrimaryPodMetadataAndControls() {
        val ack = AapPackets.parseInbound(byteArrayOf(0x01, 0x00, 0x04, 0x00, 0x00, 0x00))
        assertTrue(ack is AapEvent.HandshakeAck)

        val ear = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x01, 0x99.toByte()),
        ) as AapEvent.EarDetectionUpdate
        assertEquals(EarPlacement.OUT_OF_EAR, ear.primary)
        assertEquals(EarPlacement.UNKNOWN, ear.secondary)

        val primaryLeft = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x01, 0x00),
        ) as AapEvent.PrimaryPodUpdate
        assertTrue(primaryLeft.isLeftPrimary)

        val mode = AapPackets.parseInbound(AapPackets.setListeningMode(ListeningMode.ANC))
            as AapEvent.ControlSettingUpdate.Mode
        assertEquals(ListeningMode.ANC, mode.listeningMode)

        val conv = AapPackets.parseInbound(AapPackets.setConversationAwareness(true))
            as AapEvent.ControlSettingUpdate.ConversationAwareness
        assertTrue(conv.enabled)

        val adaptive = AapPackets.parseInbound(AapPackets.setAdaptiveNoiseLevel(72))
            as AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel
        assertEquals(72, adaptive.level)

        val pv = AapPackets.parseInbound(AapPackets.setPersonalizedVolume(true))
            as AapEvent.ControlSettingUpdate.PersonalizedVolume
        assertTrue(pv.enabled)

        val lsr = AapPackets.parseInbound(AapPackets.setLoudSoundReduction(true))
            as AapEvent.ControlSettingUpdate.LoudSoundReduction
        assertTrue(lsr.enabled)

        val allowOff = AapPackets.parseInbound(AapPackets.setAllowOff(true))
            as AapEvent.ControlSettingUpdate.AllowOffUpdate
        assertTrue(allowOff.enabled)
        val disallowOff = AapPackets.parseInbound(AapPackets.setAllowOff(false))
            as AapEvent.ControlSettingUpdate.AllowOffUpdate
        assertFalse(disallowOff.enabled)

        val modes = setOf(ListeningMode.ANC, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE)
        val cycleUpdate = AapPackets.parseInbound(AapPackets.setPressHoldModes(modes))
            as AapEvent.ControlSettingUpdate.PressHoldModesUpdate
        assertEquals(modes, cycleUpdate.modes)

        val swipe = AapPackets.parseInbound(AapPackets.setSwipeVolume(false))
            as AapEvent.ControlSettingUpdate.SwipeVolumeUpdate
        assertFalse(swipe.enabled)

        val press = AapPackets.parseInbound(AapPackets.setPressSpeed(PressSpeed.SLOWER))
            as AapEvent.ControlSettingUpdate.PressSpeedUpdate
        assertEquals(PressSpeed.SLOWER, press.pressSpeed)

        val hold = AapPackets.parseInbound(AapPackets.setHoldDuration(HoldDuration.SHORTEST))
            as AapEvent.ControlSettingUpdate.HoldDurationUpdate
        assertEquals(HoldDuration.SHORTEST, hold.holdDuration)

        val call = AapPackets.parseInbound(
            AapPackets.setCallControls(CallPressAction.DOUBLE_PRESS, CallPressAction.SINGLE_PRESS),
        ) as AapEvent.ControlSettingUpdate.CallControlsUpdate
        assertEquals(CallPressAction.DOUBLE_PRESS, call.muteAction)
        assertEquals(CallPressAction.SINGLE_PRESS, call.endAction)

        // AirPods Pro 3 echoes 0x00 for single-press mute action
        val callZeroMute = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x24, 0x00, 0x03, 0x00, 0x00),
        ) as AapEvent.ControlSettingUpdate.CallControlsUpdate
        assertEquals(CallPressAction.SINGLE_PRESS, callZeroMute.muteAction)
        assertEquals(CallPressAction.DOUBLE_PRESS, callZeroMute.endAction)

        val mic = AapPackets.parseInbound(AapPackets.setMicMode(MicMode.ALWAYS_LEFT))
            as AapEvent.ControlSettingUpdate.MicModeUpdate
        assertEquals(MicMode.ALWAYS_LEFT, mic.micMode)

        val tone = AapPackets.parseInbound(AapPackets.setToneVolume(5))
            as AapEvent.ControlSettingUpdate.ToneVolumeUpdate
        assertEquals(15, tone.level) // Clamped to MIN_TONE_VOLUME

        val caseSounds = AapPackets.parseInbound(AapPackets.setCaseSounds(false))
            as AapEvent.ControlSettingUpdate.CaseSoundsUpdate
        assertFalse(caseSounds.enabled)
        assertEquals(0x02, caseSounds.rawByte)
        assertTrue(caseSounds.summary().contains("0x02"))

        assertNull(AapPackets.renameDevice("   "))
        assertNull(AapPackets.renameDevice("A".repeat(33)))
        val renameBytes = AapPackets.renameDevice("  Cosmin Pods  ")!!
        assertEquals(0x1A.toByte(), renameBytes[4])
        assertEquals(11.toByte(), renameBytes[7])

        val metadataBytes = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x1D, 0x00) +
            "AirPods Pro 3".encodeToByteArray() + byteArrayOf(0x00) + "A3063".encodeToByteArray()
        val metadata = AapPackets.parseInbound(metadataBytes) as AapEvent.MetadataUpdate
        assertEquals(listOf("AirPods Pro 3", "A3063"), metadata.strings)
    }

    @Test
    fun parsesPrimaryPodRealAirPodsPro3AndCompactFrames() {
        // Real AirPods Pro 3 10-byte frames: 0x01 = LEFT, 0x02 = RIGHT
        val left10 = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x01, 0x00, 0x01, 0x00),
        ) as AapEvent.PrimaryPodUpdate
        assertTrue(left10.isLeftPrimary)

        val right10 = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x02, 0x00, 0x01, 0x00),
        ) as AapEvent.PrimaryPodUpdate
        assertFalse(right10.isLeftPrimary)

        val left10b2Zero = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x01, 0x00, 0x00, 0x00),
        ) as AapEvent.PrimaryPodUpdate
        assertTrue(left10b2Zero.isLeftPrimary)

        // Invalid 10-byte guard bytes or pod values -> RawUnknown
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x01, 0x01, 0x01, 0x00),
            ) is AapEvent.RawUnknown,
        )
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x01, 0x00, 0x02, 0x00),
            ) is AapEvent.RawUnknown,
        )
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x00, 0x00, 0x01, 0x00),
            ) is AapEvent.RawUnknown,
        )
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x04, 0x00, 0x01, 0x00),
            ) is AapEvent.RawUnknown,
        )

        // Compact 7..9-byte frames: 0x01 and 0x04 = LEFT, 0x02 = RIGHT
        assertTrue(
            (AapPackets.parseInbound(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x01))
                as AapEvent.PrimaryPodUpdate).isLeftPrimary,
        )
        assertTrue(
            (AapPackets.parseInbound(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x04, 0x00))
                as AapEvent.PrimaryPodUpdate).isLeftPrimary,
        )
        assertFalse(
            (AapPackets.parseInbound(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x02, 0x00))
                as AapEvent.PrimaryPodUpdate).isLeftPrimary,
        )
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x00, 0x00),
            ) is AapEvent.RawUnknown,
        )
    }

    @Test
    fun parsesAllEarPlacementValuesIncludingDisconnected0x03() {
        val frame1 = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x00, 0x03),
        ) as AapEvent.EarDetectionUpdate
        assertEquals(EarPlacement.IN_EAR, frame1.primary)
        assertEquals(EarPlacement.DISCONNECTED, frame1.secondary)
        assertEquals("Offline", EarPlacement.DISCONNECTED.label)

        val frame2 = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x02, 0x01),
        ) as AapEvent.EarDetectionUpdate
        assertEquals(EarPlacement.IN_CASE, frame2.primary)
        assertEquals(EarPlacement.OUT_OF_EAR, frame2.secondary)
    }

    @Test
    fun buildsAndParsesHardwareCustomEq0x63RoundTrip() {
        val enabledPacket = AapPackets.setCustomEq(enabled = true, low = 75, mid = 50, high = 25)
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x63, 0x00, 0x05, 0x00, 0x01, 0x02, 75, 50, 25),
            enabledPacket,
        )
        val parsedOn = AapPackets.parseInbound(enabledPacket) as AapEvent.CustomEqUpdate
        assertTrue(parsedOn.enabled)
        assertEquals(75, parsedOn.low)
        assertEquals(50, parsedOn.mid)
        assertEquals(25, parsedOn.high)
        assertTrue(parsedOn.summary().contains("On"))

        val disabledClamped = AapPackets.setCustomEq(enabled = false, low = -10, mid = 50, high = 150)
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x63, 0x00, 0x05, 0x00, 0x01, 0x01, 0, 50, 100),
            disabledClamped,
        )
        val parsedOff = AapPackets.parseInbound(disabledClamped) as AapEvent.CustomEqUpdate
        assertFalse(parsedOff.enabled)
        assertEquals(0, parsedOff.low)
        assertEquals(50, parsedOff.mid)
        assertEquals(100, parsedOff.high)

        // Malformed 0x63 frames return RawUnknown
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x63, 0x00, 0x05, 0x00, 0x01, 0x02, 50, 50),
            ) is AapEvent.RawUnknown,
        )
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x63, 0x00, 0x05, 0x00, 0x02, 0x02, 50, 50, 50),
            ) is AapEvent.RawUnknown,
        )
        assertTrue(
            AapPackets.parseInbound(
                byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x63, 0x00, 0x05, 0x00, 0x01, 0x00, 50, 50, 50),
            ) is AapEvent.RawUnknown,
        )
    }

    @Test
    fun handlesHexParsingAndCorruptFramesSafely() {
        assertArrayEquals(
            byteArrayOf(0x04, 0x00, 0x09, 0xFF.toByte()),
            AapPackets.parseHexString("04 00:09-ff"),
        )
        assertNull(AapPackets.parseHexString(""))
        assertNull(AapPackets.parseHexString("04 0"))
        assertNull(AapPackets.parseHexString("ZZ"))

        assertEquals("04 00", AapPackets.toHexString(byteArrayOf(0x04, 0x00, 0x09), length = 2))
        assertTrue(AapPackets.parseInbound(ByteArray(0)) is AapEvent.RawUnknown)
        assertTrue(AapPackets.parseInbound(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x04, 0x01, 0x01)) is AapEvent.RawUnknown)
        assertTrue(AapPackets.parseInbound(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x04, 0x00, 0x05)) is AapEvent.RawUnknown)
        assertTrue(AapPackets.parseInbound(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x09, 0x00, 0x0D, 0x7F)) is AapEvent.RawUnknown)
    }

    @Test
    fun parsesCoalescedStartupBurstInExactOrder() {
        val ack = byteArrayOf(0x01, 0x00, 0x04, 0x00, 0x00, 0x00)
        val metadata = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x1D, 0x00) +
            "A3063".encodeToByteArray() + byteArrayOf(0x00)
        val primary = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x08, 0x00, 0x01, 0x00, 0x01, 0x00)
        val battery = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x04, 0x00, 0x03,
            0x04, 0x01, 90, 0x02, 0x01,
            0x02, 0x01, 95, 0x01, 0x01,
            0x08, 0x01, 70, 0x02, 0x01,
        )
        val ear = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x00, 0x02)
        val caseSounds = AapPackets.setCaseSounds(true)

        val coalesced = ack + metadata + primary + battery + ear + caseSounds
        val events = AapPackets.parseInboundFrames(coalesced)
        assertEquals(6, events.size)
        assertTrue(events[0] is AapEvent.HandshakeAck)
        assertEquals(listOf("A3063"), (events[1] as AapEvent.MetadataUpdate).strings)
        assertTrue((events[2] as AapEvent.PrimaryPodUpdate).isLeftPrimary)
        val batEvent = events[3] as AapEvent.BatteryUpdate
        assertEquals(90, batEvent.left?.level)
        assertEquals(95, batEvent.right?.level)
        assertEquals(70, batEvent.case?.level)
        assertEquals(EarPlacement.IN_EAR, (events[4] as AapEvent.EarDetectionUpdate).primary)
        val soundsEvent = events[5] as AapEvent.ControlSettingUpdate.CaseSoundsUpdate
        assertTrue(soundsEvent.enabled)
        assertEquals(0x01, soundsEvent.rawByte)
    }

    @Test
    fun coalescedProximityKeysWithEmbeddedHeaderDoesNotFalseSplit() {
        val irkWithHeader = ByteArray(16) { 0x11 }.apply {
            this[2] = 0x04
            this[3] = 0x00
            this[4] = 0x04
            this[5] = 0x00
            this[6] = 0x04
            this[7] = 0x00
        }
        val keysFrame = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x31, 0x00, 0x01,
            0x01, 0x00, 0x10, 0x00,
        ) + irkWithHeader
        val trailingMode = AapPackets.setListeningMode(ListeningMode.ANC)

        val coalesced = keysFrame + trailingMode
        assertTrue(AapPackets.containsHeaderOpcode(coalesced, 0x31))
        val events = AapPackets.parseInboundFrames(coalesced)
        assertEquals(2, events.size)
        assertArrayEquals(irkWithHeader, (events[0] as AapEvent.ProximityKeysUpdate).irk)
        assertEquals(
            ListeningMode.ANC,
            (events[1] as AapEvent.ControlSettingUpdate.Mode).listeningMode,
        )
    }

    @Test
    fun leadingGarbage0100BeforeAapHeaderDoesNotSwallowFrame() {
        val prefixed = byteArrayOf(0x01, 0x00) + AapPackets.setListeningMode(ListeningMode.TRANSPARENCY)
        val events = AapPackets.parseInboundFrames(prefixed)
        assertEquals(2, events.size)
        assertTrue(events[0] is AapEvent.RawUnknown)
        assertEquals(
            ListeningMode.TRANSPARENCY,
            (events[1] as AapEvent.ControlSettingUpdate.Mode).listeningMode,
        )
    }
}
