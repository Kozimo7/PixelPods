package com.pixelpods.app.protocol

import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.ListeningMode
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
    }

    @Test
    fun parsesExactBatteryUpdateIncludingDisconnectedComponent() {
        // 3 components: Left(0x04)=87% discharging(0x02), Right(0x02)=91% charging(0x01), Case(0x08)=disconnected(0x04)
        val packet = byteArrayOf(
            0x04, 0x00, 0x04, 0x00, 0x04, 0x00, 0x03,
            0x04, 0x01, 87, 0x02, 0x01,
            0x02, 0x01, 91, 0x01, 0x01,
            0x08, 0x01, 0x00, 0x04, 0x01,
        )

        val event = AapPackets.parseInbound(packet) as AapEvent.BatteryUpdate
        assertEquals(87, event.left?.level)
        assertFalse(event.left!!.isCharging)
        assertEquals(TelemetrySource.AAP_EXACT, event.left?.source)

        assertEquals(91, event.right?.level)
        assertTrue(event.right!!.isCharging)

        assertNull(event.case?.level)
        assertFalse(event.case!!.isCharging)
    }

    @Test
    fun parsesEarDetectionControlSettingsAndHandshakeAck() {
        val ack = AapPackets.parseInbound(byteArrayOf(0x01, 0x00, 0x04, 0x00, 0x00, 0x00))
        assertTrue(ack is AapEvent.HandshakeAck)

        val ear = AapPackets.parseInbound(
            byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x00, 0x02),
        ) as AapEvent.EarDetectionUpdate
        assertEquals(EarPlacement.IN_EAR, ear.primary)
        assertEquals(EarPlacement.IN_CASE, ear.secondary)

        val mode = AapPackets.parseInbound(AapPackets.setListeningMode(ListeningMode.ANC))
            as AapEvent.ControlSettingUpdate.Mode
        assertEquals(ListeningMode.ANC, mode.listeningMode)

        val oneBud = AapPackets.parseInbound(AapPackets.setOneBudAnc(true))
            as AapEvent.ControlSettingUpdate.OneBudAnc
        assertTrue(oneBud.enabled)

        val conv = AapPackets.parseInbound(AapPackets.setConversationAwareness(true))
            as AapEvent.ControlSettingUpdate.ConversationAwareness
        assertTrue(conv.enabled)

        val adaptive = AapPackets.parseInbound(AapPackets.setAdaptiveNoiseLevel(72))
            as AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel
        assertEquals(72, adaptive.level)
    }

    @Test
    fun handlesCorruptOrShortBuffersSafely() {
        assertTrue(AapPackets.parseInbound(ByteArray(0)) is AapEvent.RawUnknown)
        assertTrue(AapPackets.parseInbound(byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x04, 0x00, 0x05)) is AapEvent.RawUnknown)
        assertTrue(AapPackets.parseInbound(byteArrayOf(0x99.toByte(), 0x01, 0x02)) is AapEvent.RawUnknown)
    }
}
