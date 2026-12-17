package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.TelemetrySource

sealed interface AapEvent {
    data object HandshakeAck : AapEvent

    data class BatteryUpdate(
        val left: BatteryReading?,
        val right: BatteryReading?,
        val case: BatteryReading?,
    ) : AapEvent

    data class EarDetectionUpdate(
        val primary: EarPlacement,
        val secondary: EarPlacement,
    ) : AapEvent

    sealed interface ControlSettingUpdate : AapEvent {
        data class Mode(val listeningMode: ListeningMode) : ControlSettingUpdate
        data class OneBudAnc(val enabled: Boolean) : ControlSettingUpdate
        data class ConversationAwareness(val enabled: Boolean) : ControlSettingUpdate
        data class AdaptiveNoiseLevel(val level: Int) : ControlSettingUpdate
    }

    data class MetadataUpdate(val strings: List<String>) : AapEvent

    data class RawUnknown(val hex: String) : AapEvent
}

/**
 * Apple Accessory Protocol (AAP / AACP) frame builders and inbound parser over Classic L2CAP PSM 0x1001.
 */
object AapPackets {
    const val AAP_PSM = 0x1001

    val HEADER: ByteArray = byteArrayOf(0x04, 0x00, 0x04, 0x00)

    private val HANDSHAKE_ACK_PREFIX: ByteArray = byteArrayOf(0x01, 0x00, 0x04, 0x00)

    fun handshake(): ByteArray = byteArrayOf(
        0x00, 0x00, 0x04, 0x00,
        0x01, 0x00, 0x02, 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00,
    )

    fun enableFeatures(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x4D, 0x00, 0xFF.toByte(), 0x00,
        0x00, 0x00, 0x00, 0x00,
        0x00, 0x00,
    )

    fun requestNotifications(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x0F, 0x00, 0xFF.toByte(), 0xFF.toByte(),
        0xFF.toByte(), 0xFF.toByte(),
    )

    fun setListeningMode(mode: ListeningMode): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00, 0x0D, mode.aapByte,
        0x00, 0x00, 0x00,
    )

    fun setOneBudAnc(enabled: Boolean): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00, 0x1B, if (enabled) 0x01 else 0x02,
        0x00, 0x00, 0x00,
    )

    fun setConversationAwareness(enabled: Boolean): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00, 0x28, if (enabled) 0x01 else 0x02,
        0x00, 0x00, 0x00,
    )

    fun setAdaptiveNoiseLevel(level: Int): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00, 0x2E, level.coerceIn(0, 100).toByte(),
        0x00, 0x00, 0x00,
    )

    fun parseInbound(frame: ByteArray): AapEvent {
        if (frame.size >= 4 && matchesPrefix(frame, HANDSHAKE_ACK_PREFIX)) {
            return AapEvent.HandshakeAck
        }
        if (frame.size < 6 || !matchesPrefix(frame, HEADER)) {
            return AapEvent.RawUnknown(toHexString(frame))
        }

        val opcode = frame[4].toInt() and 0xFF
        val subFlag = frame[5].toInt() and 0xFF
        if (subFlag != 0x00) {
            return AapEvent.RawUnknown(toHexString(frame))
        }

        return when (opcode) {
            0x04 -> parseBatteryUpdate(frame)
            0x06 -> parseEarDetection(frame)
            0x09 -> parseControlSetting(frame)
            0x1D -> parseMetadata(frame)
            else -> AapEvent.RawUnknown(toHexString(frame))
        }
    }

    private fun parseBatteryUpdate(frame: ByteArray): AapEvent {
        if (frame.size < 7) return AapEvent.RawUnknown(toHexString(frame))
        val declaredCount = frame[6].toInt() and 0xFF
        val maxBlocks = (frame.size - 7) / 5
        val count = minOf(declaredCount, maxBlocks)
        if (count <= 0) return AapEvent.RawUnknown(toHexString(frame))

        var left: BatteryReading? = null
        var right: BatteryReading? = null
        var case: BatteryReading? = null

        for (i in 0 until count) {
            val offset = 7 + i * 5
            val componentId = frame[offset].toInt() and 0xFF
            val rawLevel = frame[offset + 2].toInt() and 0xFF
            val rawStatus = frame[offset + 3].toInt() and 0xFF

            val disconnected = rawStatus == 0x04 || rawLevel > 100
            val reading = BatteryReading(
                level = if (disconnected) null else rawLevel,
                isCharging = rawStatus == 0x01,
                source = TelemetrySource.AAP_EXACT,
            )

            when (componentId) {
                0x02 -> right = reading
                0x04 -> left = reading
                0x08 -> case = reading
            }
        }

        return AapEvent.BatteryUpdate(left = left, right = right, case = case)
    }

    private fun parseEarDetection(frame: ByteArray): AapEvent {
        if (frame.size < 8) return AapEvent.RawUnknown(toHexString(frame))
        val primary = byteToEarPlacement(frame[6].toInt() and 0xFF)
        val secondary = byteToEarPlacement(frame[7].toInt() and 0xFF)
        return AapEvent.EarDetectionUpdate(primary = primary, secondary = secondary)
    }

    private fun byteToEarPlacement(value: Int): EarPlacement = when (value) {
        0x00 -> EarPlacement.IN_EAR
        0x01 -> EarPlacement.OUT_OF_EAR
        0x02 -> EarPlacement.IN_CASE
        else -> EarPlacement.UNKNOWN
    }

    private fun parseControlSetting(frame: ByteArray): AapEvent {
        if (frame.size < 8) return AapEvent.RawUnknown(toHexString(frame))
        val subOpcode = frame[6].toInt() and 0xFF
        val value = frame[7]
        val valueInt = value.toInt() and 0xFF

        return when (subOpcode) {
            0x0D -> ListeningMode.fromAapByte(value)
                ?.let { AapEvent.ControlSettingUpdate.Mode(it) }
                ?: AapEvent.RawUnknown(toHexString(frame))

            0x1B -> AapEvent.ControlSettingUpdate.OneBudAnc(enabled = valueInt == 0x01)
            0x28 -> AapEvent.ControlSettingUpdate.ConversationAwareness(enabled = valueInt == 0x01)
            0x2E -> AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel(level = valueInt.coerceIn(0, 100))
            else -> AapEvent.RawUnknown(toHexString(frame))
        }
    }

    private fun parseMetadata(frame: ByteArray): AapEvent {
        val strings = mutableListOf<String>()
        val current = StringBuilder()
        for (i in 6 until frame.size) {
            val ch = frame[i].toInt() and 0xFF
            if (ch in 0x20..0x7E) {
                current.append(ch.toChar())
            } else if (current.isNotEmpty()) {
                if (current.length >= 2) strings += current.toString()
                current.clear()
            }
        }
        if (current.length >= 2) strings += current.toString()
        return AapEvent.MetadataUpdate(strings)
    }

    private fun matchesPrefix(frame: ByteArray, prefix: ByteArray): Boolean {
        if (frame.size < prefix.size) return false
        for (i in prefix.indices) {
            if (frame[i] != prefix[i]) return false
        }
        return true
    }

    fun toHexString(bytes: ByteArray, length: Int = bytes.size): String {
        val count = length.coerceIn(0, bytes.size)
        if (count == 0) return ""
        val sb = StringBuilder(count * 3 - 1)
        for (i in 0 until count) {
            if (i > 0) sb.append(' ')
            val v = bytes[i].toInt() and 0xFF
            sb.append(HEX_CHARS[v ushr 4]).append(HEX_CHARS[v and 0x0F])
        }
        return sb.toString()
    }

    private val HEX_CHARS = "0123456789ABCDEF".toCharArray()
}
