package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.CallPressAction
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HoldDuration
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.MicMode
import com.pixelpods.app.model.PressSpeed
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
        data class MicModeUpdate(val micMode: MicMode) : ControlSettingUpdate
        data class PressSpeedUpdate(val pressSpeed: PressSpeed) : ControlSettingUpdate
        data class HoldDurationUpdate(val holdDuration: HoldDuration) : ControlSettingUpdate
        data class PressHoldModesUpdate(val modes: Set<ListeningMode>) : ControlSettingUpdate
        data class OneBudAnc(val enabled: Boolean) : ControlSettingUpdate
        data class ToneVolumeUpdate(val level: Int) : ControlSettingUpdate
        data class CallControlsUpdate(
            val muteAction: CallPressAction,
            val endAction: CallPressAction,
        ) : ControlSettingUpdate
        data class SwipeVolumeUpdate(val enabled: Boolean) : ControlSettingUpdate
        data class PersonalizedVolume(val enabled: Boolean) : ControlSettingUpdate
        data class ConversationAwareness(val enabled: Boolean) : ControlSettingUpdate
        data class AdaptiveNoiseLevel(val level: Int) : ControlSettingUpdate
        data class CaseSoundsUpdate(
            val enabled: Boolean,
            val rawByte: Int = if (enabled) 0x01 else 0x02,
        ) : ControlSettingUpdate
        data class LoudSoundReduction(val enabled: Boolean) : ControlSettingUpdate
        data class AllowOffUpdate(val enabled: Boolean) : ControlSettingUpdate
    }

    data class MetadataUpdate(val strings: List<String>) : AapEvent

    data class ProximityKeysUpdate(
        val irk: ByteArray?,
        val encKey: ByteArray?,
    ) : AapEvent {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ProximityKeysUpdate) return false
            return irk.contentEquals(other.irk) && encKey.contentEquals(other.encKey)
        }

        override fun hashCode(): Int {
            var result = irk?.contentHashCode() ?: 0
            result = 31 * result + (encKey?.contentHashCode() ?: 0)
            return result
        }
    }

    data class CustomEqUpdate(
        val enabled: Boolean,
        val low: Int,
        val mid: Int,
        val high: Int,
    ) : AapEvent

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
        is ControlSettingUpdate.MicModeUpdate ->
            "Mic=${micMode.label}"
        is ControlSettingUpdate.PressSpeedUpdate ->
            "Press Speed=${pressSpeed.label}"
        is ControlSettingUpdate.HoldDurationUpdate ->
            "Hold Duration=${holdDuration.label}"
        is ControlSettingUpdate.PressHoldModesUpdate ->
            "Press & Hold=${modes.joinToString("/") { it.label }}"
        is ControlSettingUpdate.OneBudAnc ->
            "One-Bud ANC=$enabled"
        is ControlSettingUpdate.ToneVolumeUpdate ->
            "Tone Volume=$level%"
        is ControlSettingUpdate.CallControlsUpdate ->
            "Call Mute=${muteAction.label}, End=${endAction.label}"
        is ControlSettingUpdate.SwipeVolumeUpdate ->
            "Swipe Volume=$enabled"
        is ControlSettingUpdate.PersonalizedVolume ->
            "Personalized Volume=$enabled"
        is ControlSettingUpdate.ConversationAwareness ->
            "Conversation Awareness=$enabled"
        is ControlSettingUpdate.AdaptiveNoiseLevel ->
            "Adaptive Level=$level"
        is ControlSettingUpdate.CaseSoundsUpdate ->
            "Case Sounds=$enabled (0x${rawByte.toString(16).uppercase().padStart(2, '0')})"
        is ControlSettingUpdate.LoudSoundReduction ->
            "Loud Sound Reduction=$enabled"
        is ControlSettingUpdate.AllowOffUpdate ->
            "Allow Off=$enabled"
        is MetadataUpdate ->
            "Metadata (${strings.joinToString(", ")})"
        is ProximityKeysUpdate -> buildString {
            append("Proximity Keys (")
            val labels = buildList {
                if (irk != null) add("IRK")
                if (encKey != null) add("ENC")
            }
            append(if (labels.isEmpty()) "none" else labels.joinToString("+"))
            append(')')
        }
        is CustomEqUpdate ->
            "Hardware EQ=${if (enabled) "On" else "Off"} ($low/$mid/$high)"
        is RawUnknown -> "Unknown frame"
    }
}

/**
 * Apple Accessory Protocol (AAP / AACP) frame builders and inbound parser over Classic L2CAP PSM 0x1001.
 */
object AapPackets {
    const val AAP_PSM = 0x1001
    const val MIN_TONE_VOLUME = 15
    const val MAX_RENAME_UTF8_BYTES = 32

    private val HEADER: ByteArray = byteArrayOf(0x04, 0x00, 0x04, 0x00)
    private val HANDSHAKE_ACK_PREFIX: ByteArray = byteArrayOf(0x01, 0x00, 0x04, 0x00)

    private const val OPCODE_BATTERY = 0x04
    private const val OPCODE_EAR_DETECTION = 0x06
    private const val OPCODE_PRIMARY_POD = 0x08
    private const val OPCODE_CONTROL = 0x09
    private const val OPCODE_METADATA = 0x1D
    private const val OPCODE_PROXIMITY_KEYS = 0x31
    const val OPCODE_CUSTOM_EQ = 0x63

    private const val PROXIMITY_KEY_TYPE_IRK = 0x01
    private const val PROXIMITY_KEY_TYPE_ENC = 0x04
    private const val PROXIMITY_KEY_LENGTH = 16

    private const val SUB_MIC_MODE = 0x01
    private const val SUB_LISTENING_MODE = 0x0D
    private const val SUB_PRESS_SPEED = 0x17
    private const val SUB_HOLD_DURATION = 0x18
    private const val SUB_PRESS_HOLD_MODES = 0x1A
    private const val SUB_ONE_BUD_ANC = 0x1B
    private const val SUB_TONE_VOLUME = 0x1F
    private const val SUB_CALL_CONTROLS = 0x24
    private const val SUB_SWIPE_VOLUME = 0x25
    private const val SUB_ADAPTIVE_VOLUME = 0x26
    private const val SUB_CONVERSATION_AWARENESS = 0x28
    private const val SUB_ADAPTIVE_LEVEL = 0x2E
    private const val SUB_CASE_SOUNDS = 0x31
    private const val SUB_HEARING_ASSIST = 0x33
    private const val SUB_ALLOW_OFF = 0x34

    private const val MASK_CYCLE_OFF = 0x01
    private const val MASK_CYCLE_ANC = 0x02
    private const val MASK_CYCLE_TRANSPARENCY = 0x04
    private const val MASK_CYCLE_ADAPTIVE = 0x08

    private const val COMPONENT_RIGHT = 0x02
    private const val COMPONENT_LEFT = 0x04
    private const val COMPONENT_CASE = 0x08

    private const val BATTERY_STATUS_CHARGING = 0x01
    private const val BATTERY_STATUS_DISCONNECTED = 0x04
    private const val BATTERY_STATUS_CHARGING_OPTIMIZED = 0x05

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

    fun requestProximityKeys(): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x30, 0x00, 0x05, 0x00,
    )

    fun setMicMode(mode: MicMode): ByteArray =
        controlCommand(SUB_MIC_MODE, mode.aapByte)

    fun setListeningMode(mode: ListeningMode): ByteArray =
        controlCommand(SUB_LISTENING_MODE, mode.aapByte)

    fun setPressSpeed(speed: PressSpeed): ByteArray =
        controlCommand(SUB_PRESS_SPEED, speed.aapByte)

    fun setHoldDuration(duration: HoldDuration): ByteArray =
        controlCommand(SUB_HOLD_DURATION, duration.aapByte)

    fun setPressHoldModes(modes: Set<ListeningMode>): ByteArray {
        var mask = 0
        if (ListeningMode.OFF in modes) mask = mask or MASK_CYCLE_OFF
        if (ListeningMode.ANC in modes) mask = mask or MASK_CYCLE_ANC
        if (ListeningMode.TRANSPARENCY in modes) mask = mask or MASK_CYCLE_TRANSPARENCY
        if (ListeningMode.ADAPTIVE in modes) mask = mask or MASK_CYCLE_ADAPTIVE
        return controlCommand(SUB_PRESS_HOLD_MODES, mask.toByte())
    }

    fun setOneBudAnc(enabled: Boolean): ByteArray =
        controlCommand(SUB_ONE_BUD_ANC, toggleByte(enabled))

    fun setToneVolume(level: Int): ByteArray {
        val clamped = level.coerceIn(MIN_TONE_VOLUME, 100).toByte()
        return controlCommand(SUB_TONE_VOLUME, clamped, clamped)
    }

    fun setCallControls(muteAction: CallPressAction, endAction: CallPressAction): ByteArray =
        controlCommand(SUB_CALL_CONTROLS, muteAction.aapByte, endAction.aapByte)

    fun setSwipeVolume(enabled: Boolean): ByteArray =
        controlCommand(SUB_SWIPE_VOLUME, toggleByte(enabled))

    fun setPersonalizedVolume(enabled: Boolean): ByteArray =
        controlCommand(SUB_ADAPTIVE_VOLUME, toggleByte(enabled))

    fun setConversationAwareness(enabled: Boolean): ByteArray =
        controlCommand(SUB_CONVERSATION_AWARENESS, toggleByte(enabled))

    fun setAdaptiveNoiseLevel(level: Int): ByteArray =
        controlCommand(SUB_ADAPTIVE_LEVEL, level.coerceIn(0, 100).toByte())

    fun setCaseSounds(enabled: Boolean): ByteArray =
        controlCommand(SUB_CASE_SOUNDS, toggleByte(enabled))

    fun setLoudSoundReduction(enabled: Boolean): ByteArray =
        controlCommand(SUB_HEARING_ASSIST, toggleByte(enabled))

    fun setAllowOff(enabled: Boolean): ByteArray =
        controlCommand(SUB_ALLOW_OFF, toggleByte(enabled))

    fun setCustomEq(enabled: Boolean, low: Int, mid: Int, high: Int): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        OPCODE_CUSTOM_EQ.toByte(), 0x00, 0x05, 0x00,
        0x01,
        if (enabled) 0x02 else 0x01,
        low.coerceIn(0, 100).toByte(),
        mid.coerceIn(0, 100).toByte(),
        high.coerceIn(0, 100).toByte(),
    )

    fun renameDevice(name: String): ByteArray? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val nameBytes = trimmed.encodeToByteArray()
        if (nameBytes.size > MAX_RENAME_UTF8_BYTES) return null
        val prefix = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x1A, 0x00, 0x01, nameBytes.size.toByte(),
        )
        return prefix + nameBytes
    }

    private fun toggleByte(enabled: Boolean): Byte = if (enabled) 0x01 else 0x02

    private fun controlCommand(
        subOpcode: Int,
        data1: Byte,
        data2: Byte = 0x00,
    ): ByteArray = byteArrayOf(
        0x04, 0x00, 0x04, 0x00,
        0x09, 0x00, subOpcode.toByte(), data1,
        data2, 0x00, 0x00,
    )

    /**
     * Splits a potentially coalesced L2CAP buffer into individual AAP events in wire order.
     */
    fun parseInboundFrames(bytes: ByteArray): List<AapEvent> {
        if (bytes.isEmpty()) return emptyList()
        val events = mutableListOf<AapEvent>()
        var offset = 0
        while (offset < bytes.size) {
            val end = findFrameEnd(bytes, offset)
            events += parseInbound(bytes.copyOfRange(offset, end))
            offset = end
        }
        return events
    }

    /**
     * Returns true if any frame header in [bytes] carries [opcode].
     */
    fun containsHeaderOpcode(bytes: ByteArray, opcode: Int): Boolean {
        var i = 0
        while (i + 5 < bytes.size) {
            if (matchesPrefixAt(bytes, i, HEADER) &&
                bytes[i + 5] == 0x00.toByte() &&
                (bytes[i + 4].toInt() and 0xFF) == opcode
            ) {
                return true
            }
            i++
        }
        return false
    }

    private fun findFrameEnd(bytes: ByteArray, start: Int): Int {
        if (matchesPrefixAt(bytes, start, HANDSHAKE_ACK_PREFIX)) {
            return findNextFrameStart(bytes, start + HANDSHAKE_ACK_PREFIX.size)
        }
        if (start + 6 <= bytes.size &&
            matchesPrefixAt(bytes, start, HEADER) &&
            bytes[start + 5] == 0x00.toByte()
        ) {
            val opcode = bytes[start + 4].toInt() and 0xFF
            if (opcode == OPCODE_PROXIMITY_KEYS) {
                val tlvLen = proximityKeysFrameLength(bytes, start)
                if (tlvLen != null) return start + tlvLen
                return findNextFrameStart(bytes, start + 6)
            }
            if (opcode == OPCODE_BATTERY && start + 7 <= bytes.size) {
                val declaredCount = bytes[start + 6].toInt() and 0xFF
                val batteryEnd = start + 7 + declaredCount * 5
                if (batteryEnd == bytes.size ||
                    (batteryEnd < bytes.size && isFrameStart(bytes, batteryEnd))
                ) {
                    return batteryEnd
                }
                return findNextFrameStart(bytes, start + 7)
            }
            return findNextFrameStart(bytes, start + 6)
        }
        return findNextFrameStart(bytes, start + 1)
    }

    private fun proximityKeysFrameLength(bytes: ByteArray, start: Int): Int? {
        if (start + 7 > bytes.size) return null
        val keyCount = bytes[start + 6].toInt() and 0xFF
        var cursor = start + 7
        repeat(keyCount) {
            if (cursor + 4 > bytes.size) return null
            val keyLen = (bytes[cursor + 2].toInt() and 0xFF) or
                ((bytes[cursor + 3].toInt() and 0xFF) shl 8)
            if (keyLen < 0 || cursor + 4 + keyLen > bytes.size) return null
            cursor += 4 + keyLen
        }
        return cursor - start
    }

    private fun findNextFrameStart(bytes: ByteArray, from: Int): Int {
        var i = from
        while (i < bytes.size) {
            if (isFrameStart(bytes, i)) return i
            i++
        }
        return bytes.size
    }

    private fun isFrameStart(bytes: ByteArray, offset: Int): Boolean =
        isAapHeaderStart(bytes, offset) ||
            (matchesPrefixAt(bytes, offset, HANDSHAKE_ACK_PREFIX) &&
                !isAapHeaderStart(bytes, offset + 2))

    private fun isAapHeaderStart(bytes: ByteArray, offset: Int): Boolean =
        offset + 6 <= bytes.size &&
            matchesPrefixAt(bytes, offset, HEADER) &&
            bytes[offset + 5] == 0x00.toByte()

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
            OPCODE_PROXIMITY_KEYS -> parseProximityKeys(frame)
            OPCODE_CUSTOM_EQ -> parseCustomEq(frame)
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

            val unavailable = rawLevel > 100 ||
                (rawStatus == BATTERY_STATUS_DISCONNECTED && rawLevel == 0)
            val isCharging = !unavailable && (
                rawStatus == BATTERY_STATUS_CHARGING ||
                    rawStatus == BATTERY_STATUS_CHARGING_OPTIMIZED
                )
            val reading = BatteryReading(
                level = if (unavailable) null else rawLevel,
                isCharging = isCharging,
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

    private fun parseProximityKeys(frame: ByteArray): AapEvent {
        if (frame.size < 7) return AapEvent.RawUnknown(toHexString(frame))
        val keyCount = frame[6].toInt() and 0xFF
        var offset = 7
        var irk: ByteArray? = null
        var encKey: ByteArray? = null

        for (i in 0 until keyCount) {
            if (offset + 4 > frame.size) break
            val keyType = (frame[offset].toInt() and 0xFF) or
                ((frame[offset + 1].toInt() and 0xFF) shl 8)
            val keyLen = (frame[offset + 2].toInt() and 0xFF) or
                ((frame[offset + 3].toInt() and 0xFF) shl 8)
            offset += 4
            if (keyLen < 0 || offset + keyLen > frame.size) break
            val keyBytes = frame.copyOfRange(offset, offset + keyLen)
            offset += keyLen

            when {
                keyType == PROXIMITY_KEY_TYPE_IRK && keyLen == PROXIMITY_KEY_LENGTH -> irk = keyBytes
                keyType == PROXIMITY_KEY_TYPE_ENC && keyLen == PROXIMITY_KEY_LENGTH -> encKey = keyBytes
            }
        }

        if (irk == null && encKey == null) {
            return AapEvent.RawUnknown(toHexString(frame))
        }
        return AapEvent.ProximityKeysUpdate(irk = irk, encKey = encKey)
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
        if (frame.size >= 10) {
            val b1 = frame[7].toInt() and 0xFF
            val b2 = frame[8].toInt() and 0xFF
            if (b1 != 0x00 || (b2 != 0x00 && b2 != 0x01)) {
                return AapEvent.RawUnknown(toHexString(frame))
            }
            return when (raw) {
                0x01 -> AapEvent.PrimaryPodUpdate(isLeftPrimary = true)
                0x02 -> AapEvent.PrimaryPodUpdate(isLeftPrimary = false)
                else -> AapEvent.RawUnknown(toHexString(frame))
            }
        }
        return when (raw) {
            0x01, COMPONENT_LEFT -> AapEvent.PrimaryPodUpdate(isLeftPrimary = true)
            0x02 -> AapEvent.PrimaryPodUpdate(isLeftPrimary = false)
            else -> AapEvent.RawUnknown(toHexString(frame))
        }
    }

    private fun byteToEarPlacement(value: Int): EarPlacement = when (value) {
        0x00 -> EarPlacement.IN_EAR
        0x01 -> EarPlacement.OUT_OF_EAR
        0x02 -> EarPlacement.IN_CASE
        0x03 -> EarPlacement.DISCONNECTED
        else -> EarPlacement.UNKNOWN
    }

    private fun parseCustomEq(frame: ByteArray): AapEvent {
        if (frame.size < 13) return AapEvent.RawUnknown(toHexString(frame))
        if ((frame[8].toInt() and 0xFF) != 0x01) return AapEvent.RawUnknown(toHexString(frame))
        val state = frame[9].toInt() and 0xFF
        val enabled = when (state) {
            0x02 -> true
            0x01 -> false
            else -> return AapEvent.RawUnknown(toHexString(frame))
        }
        val low = (frame[10].toInt() and 0xFF).coerceIn(0, 100)
        val mid = (frame[11].toInt() and 0xFF).coerceIn(0, 100)
        val high = (frame[12].toInt() and 0xFF).coerceIn(0, 100)
        return AapEvent.CustomEqUpdate(
            enabled = enabled,
            low = low,
            mid = mid,
            high = high,
        )
    }

    private fun parseControlSetting(frame: ByteArray): AapEvent {
        if (frame.size < 8) return AapEvent.RawUnknown(toHexString(frame))
        val subOpcode = frame[6].toInt() and 0xFF
        val data1 = frame[7]
        val data1Int = data1.toInt() and 0xFF

        return when (subOpcode) {
            SUB_MIC_MODE -> MicMode.fromAapByte(data1)
                ?.let { AapEvent.ControlSettingUpdate.MicModeUpdate(it) }
                ?: AapEvent.RawUnknown(toHexString(frame))

            SUB_LISTENING_MODE -> ListeningMode.fromAapByte(data1)
                ?.let { AapEvent.ControlSettingUpdate.Mode(it) }
                ?: AapEvent.RawUnknown(toHexString(frame))

            SUB_PRESS_SPEED -> PressSpeed.fromAapByte(data1)
                ?.let { AapEvent.ControlSettingUpdate.PressSpeedUpdate(it) }
                ?: AapEvent.RawUnknown(toHexString(frame))

            SUB_HOLD_DURATION -> HoldDuration.fromAapByte(data1)
                ?.let { AapEvent.ControlSettingUpdate.HoldDurationUpdate(it) }
                ?: AapEvent.RawUnknown(toHexString(frame))

            SUB_PRESS_HOLD_MODES -> {
                val modes = buildSet {
                    if ((data1Int and MASK_CYCLE_OFF) != 0) add(ListeningMode.OFF)
                    if ((data1Int and MASK_CYCLE_ANC) != 0) add(ListeningMode.ANC)
                    if ((data1Int and MASK_CYCLE_TRANSPARENCY) != 0) add(ListeningMode.TRANSPARENCY)
                    if ((data1Int and MASK_CYCLE_ADAPTIVE) != 0) add(ListeningMode.ADAPTIVE)
                }
                if (modes.isEmpty()) {
                    AapEvent.RawUnknown(toHexString(frame))
                } else {
                    AapEvent.ControlSettingUpdate.PressHoldModesUpdate(modes)
                }
            }

            SUB_ONE_BUD_ANC -> AapEvent.ControlSettingUpdate.OneBudAnc(enabled = data1Int == 0x01)
            SUB_TONE_VOLUME -> AapEvent.ControlSettingUpdate.ToneVolumeUpdate(
                level = data1Int.coerceIn(MIN_TONE_VOLUME, 100),
            )
            SUB_CALL_CONTROLS -> {
                if (frame.size < 9) return AapEvent.RawUnknown(toHexString(frame))
                val mute = if (data1Int == 0x00) {
                    CallPressAction.SINGLE_PRESS
                } else {
                    CallPressAction.fromAapByte(data1) ?: return AapEvent.RawUnknown(toHexString(frame))
                }
                val end = CallPressAction.fromAapByte(frame[8]) ?: return AapEvent.RawUnknown(toHexString(frame))
                AapEvent.ControlSettingUpdate.CallControlsUpdate(muteAction = mute, endAction = end)
            }
            SUB_SWIPE_VOLUME -> AapEvent.ControlSettingUpdate.SwipeVolumeUpdate(enabled = data1Int == 0x01)
            SUB_ADAPTIVE_VOLUME -> AapEvent.ControlSettingUpdate.PersonalizedVolume(enabled = data1Int == 0x01)
            SUB_CONVERSATION_AWARENESS -> AapEvent.ControlSettingUpdate.ConversationAwareness(enabled = data1Int == 0x01)
            SUB_ADAPTIVE_LEVEL -> AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel(level = data1Int.coerceIn(0, 100))
            SUB_CASE_SOUNDS -> AapEvent.ControlSettingUpdate.CaseSoundsUpdate(
                enabled = data1Int == 0x01,
                rawByte = data1Int,
            )
            SUB_HEARING_ASSIST -> AapEvent.ControlSettingUpdate.LoudSoundReduction(enabled = data1Int == 0x01)
            SUB_ALLOW_OFF -> AapEvent.ControlSettingUpdate.AllowOffUpdate(enabled = data1Int == 0x01)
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

    private fun matchesPrefix(frame: ByteArray, prefix: ByteArray): Boolean =
        matchesPrefixAt(frame, 0, prefix)

    private fun matchesPrefixAt(frame: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset < 0 || offset + prefix.size > frame.size) return false
        for (i in prefix.indices) {
            if (frame[offset + i] != prefix[i]) return false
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
