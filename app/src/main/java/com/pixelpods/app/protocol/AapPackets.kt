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

    data class PrimaryPodUpdate(
        val isLeftPrimary: Boolean,
    ) : AapEvent

    sealed interface ControlSettingUpdate : AapEvent {
        data class Mode(val listeningMode: ListeningMode) : ControlSettingUpdate
        data class OneBudAnc(val enabled: Boolean) : ControlSettingUpdate
        data class PersonalizedVolume(val enabled: Boolean) : ControlSettingUpdate
        data class ConversationAwareness(val enabled: Boolean) : ControlSettingUpdate
        data class AdaptiveNoiseLevel(val level: Int) : ControlSettingUpdate
        data class LoudSoundReduction(val enabled: Boolean) : ControlSettingUpdate
    }

    data class MetadataUpdate(val strings: List<String>) : AapEvent

    data class RawUnknown(val hex: String) : AapEvent

    fun summary(): String = when (this) {
        HandshakeAck -> "Handshake Ack"
        is BatteryUpdate -> buildString {
            append("Battery L:")
            append(left?.clampedLevel ?: "--")
            append("% R:")
            append(right?.clampedLevel ?: "--")
            append("% C:")
            append(case?.clampedLevel ?: "--")
            append('%')
        }
        is EarDetectionUpdate ->
            "Ear Detect primary=${primary.label}, secondary=${secondary.label}"
        is PrimaryPodUpdate ->
            "Primary pod=${if (isLeftPrimary) "Left" else "Right"}"
        is ControlSettingUpdate.Mode ->
            "Mode=${listeningMode.label}"
        is ControlSettingUpdate.OneBudAnc ->
            "One-Bud ANC=$enabled"
        is ControlSettingUpdate.PersonalizedVolume ->
            "Personalized Volume=$enabled"
        is ControlSettingUpdate.ConversationAwareness ->
            "Conversation Awareness=$enabled"
        is ControlSettingUpdate.AdaptiveNoiseLevel ->
            "Adaptive Level=$level"
        is ControlSettingUpdate.LoudSoundReduction ->
            "Loud Sound Reduction=$enabled"
        is MetadataUpdate ->
            "Metadata (${strings.joinToString(", ")})"
        is RawUnknown -> "Unknown frame"
    }
}

/**
 * Apple Accessory Protocol (AAP / AACP) frame builders and inbound parser over Classic L2CAP PSM 0x1001.
 */
object AapPackets {
    const val AAP_PSM = 0x1001

    private val HEADER: ByteArray = byteArrayOf(0x04, 0x00, 0x04, 0x00)
    private val HANDSHAKE_ACK_PREFIX: ByteArray = byteArrayOf(0x01, 0x00, 0x04, 0x00)

    private const val OPCODE_BATTERY = 0x04
    private const val OPCODE_EAR_DETECTION = 0x06
    private const val OPCODE_PRIMARY_POD = 0x08
    private const val OPCODE_CONTROL = 0x09
    private const val OPCODE_METADATA = 0x1D

    private const val SUB_LISTENING_MODE = 0x0D
    private const val SUB_ONE_BUD_ANC = 0x1B
    private const val SUB_ADAPTIVE_VOLUME = 0x26
    private const val SUB_CONVERSATION_AWARENESS = 0x28
    private const val SUB_ADAPTIVE_LEVEL = 0x2E
    private const val SUB_HEARING_ASSIST = 0x33
    private const val SUB_ALLOW_OFF = 0x34

    private const val COMPONENT_RIGHT = 0x02
    private const val COMPONENT_LEFT = 0x04
    private const val COMPONENT_CASE = 0x08

    private const val BATTERY_STATUS_CHARGING = 0x01
    private const val BATTERY_STATUS_DISCONNECTED = 0x04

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

    fun setListeningMode(mode: ListeningMode): ByteArray =
        controlCommand(SUB_LISTENING_MODE, mode.aapByte)

    fun setOneBudAnc(enabled: Boolean): ByteArray =
        controlCommand(SUB_ONE_BUD_ANC, toggleByte(enabled))

    fun setPersonalizedVolume(enabled: Boolean): ByteArray =
        controlCommand(SUB_ADAPTIVE_VOLUME, toggleByte(enabled))

    fun setConversationAwareness(enabled: Boolean): ByteArray =
        controlCommand(SUB_CONVERSATION_AWARENESS, toggleByte(enabled))

    fun setAdaptiveNoiseLevel(level: Int): ByteArray =
        controlCommand(SUB_ADAPTIVE_LEVEL, level.coerceIn(0, 100).toByte())

    fun setLoudSoundReduction(enabled: Boolean): ByteArray =
        controlCommand(SUB_HEARING_ASSIST, toggleByte(enabled))

    fun setAllowOff(enabled: Boolean): ByteArray =
        controlCommand(SUB_ALLOW_OFF, toggleByte(enabled))

    private fun toggleByte(enabled: Boolean): Byte = if (enabled) 0x01 else 0x02

    private fun controlCommand(subOpcode: Int, value: Byte): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00, subOpcode.toByte(), value,
        0x00, 0x00, 0x00,
    )

    fun parseInbound(frame: ByteArray): AapEvent {
        if (frame.size >= HANDSHAKE_ACK_PREFIX.size && matchesPrefix(frame, HANDSHAKE_ACK_PREFIX)) {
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
            OPCODE_BATTERY -> parseBatteryUpdate(frame)
            OPCODE_EAR_DETECTION -> parseEarDetection(frame)
            OPCODE_PRIMARY_POD -> parsePrimaryPod(frame)
            OPCODE_CONTROL -> parseControlSetting(frame)
            OPCODE_METADATA -> parseMetadata(frame)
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

            val disconnected = rawStatus == BATTERY_STATUS_DISCONNECTED || rawLevel > 100
            val reading = BatteryReading(
                level = if (disconnected) null else rawLevel,
                isCharging = !disconnected && rawStatus == BATTERY_STATUS_CHARGING,
                source = TelemetrySource.AAP_EXACT,
            )

            when (componentId) {
                COMPONENT_RIGHT -> right = reading
                COMPONENT_LEFT -> left = reading
                COMPONENT_CASE -> case = reading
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

    private fun parsePrimaryPod(frame: ByteArray): AapEvent {
        if (frame.size < 7) return AapEvent.RawUnknown(toHexString(frame))
        val raw = frame[6].toInt() and 0xFF
        return when (raw) {
            0x00, COMPONENT_LEFT -> AapEvent.PrimaryPodUpdate(isLeftPrimary = true)
            0x01, COMPONENT_RIGHT -> AapEvent.PrimaryPodUpdate(isLeftPrimary = false)
            else -> AapEvent.RawUnknown(toHexString(frame))
        }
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
            SUB_LISTENING_MODE -> ListeningMode.fromAapByte(value)
                ?.let { AapEvent.ControlSettingUpdate.Mode(it) }
                ?: AapEvent.RawUnknown(toHexString(frame))

            SUB_ONE_BUD_ANC -> AapEvent.ControlSettingUpdate.OneBudAnc(enabled = valueInt == 0x01)
            SUB_ADAPTIVE_VOLUME -> AapEvent.ControlSettingUpdate.PersonalizedVolume(enabled = valueInt == 0x01)
            SUB_CONVERSATION_AWARENESS -> AapEvent.ControlSettingUpdate.ConversationAwareness(enabled = valueInt == 0x01)
            SUB_ADAPTIVE_LEVEL -> AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel(level = valueInt.coerceIn(0, 100))
            SUB_HEARING_ASSIST -> AapEvent.ControlSettingUpdate.LoudSoundReduction(enabled = valueInt == 0x01)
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

    fun parseHexString(input: String): ByteArray? {
        val cleaned = input.filterNot { it.isWhitespace() || it == ':' || it == '-' }
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        val result = ByteArray(cleaned.length / 2)
        for (i in result.indices) {
            val hi = cleaned[i * 2].digitToIntOrNull(16) ?: return null
            val lo = cleaned[i * 2 + 1].digitToIntOrNull(16) ?: return null
            result[i] = ((hi shl 4) or lo).toByte()
        }
        return result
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
