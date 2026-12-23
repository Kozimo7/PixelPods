package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HeadphoneModel
import com.pixelpods.app.model.TelemetrySource
import kotlin.math.abs

data class BleContinuitySnapshot(
    val modelIdRaw: Int,
    val model: HeadphoneModel,
    val leftBattery: BatteryReading,
    val rightBattery: BatteryReading,
    val caseBattery: BatteryReading,
    val leftPlacement: EarPlacement,
    val rightPlacement: EarPlacement,
    val isFlipped: Boolean,
    val lidState: CaseLidState,
    val hasCaseContext: Boolean = lidState != CaseLidState.NOT_IN_CASE,
    val isDecrypted: Boolean = false,
    val lidCounter: Int,
    val rssi: Int,
    val rawStatusBytesHex: String,
) {
    val isLidOpen: Boolean
        get() = lidState == CaseLidState.OPEN

    val modelIdHex: String
        get() = "0x" + modelIdRaw.toString(16).uppercase().padStart(4, '0')
}

/**
 * Pure-Kotlin parser for Apple Continuity / Proximity Pairing BLE manufacturer frames
 * (Company ID 0x004C, Ad Type 0xFF, TLV `0x07 0x19` of 27 bytes).
 */
object BleContinuityParser {
    const val APPLE_MANUFACTURER_ID = 0x004C
    private const val MIN_PAYLOAD_SIZE = 27
    private const val TYPE_PROXIMITY_PAIRING = 0x07.toByte()
    private const val SUBTYPE_PROXIMITY_PAIRING_LEN = 0x19
    private const val SUBTYPE_PROXIMITY_PAIRING = SUBTYPE_PROXIMITY_PAIRING_LEN.toByte()

    private const val MASK_THIS_POD_IN_CASE = 0x40
    private const val MASK_ORIENTATION_NORMAL = 0x20
    private const val MASK_ONE_POD_IN_CASE = 0x10
    private const val MASK_SECONDARY_IN_EAR = 0x08
    private const val MASK_BOTH_PODS_IN_CASE = 0x04
    private const val MASK_PRIMARY_IN_EAR = 0x02

    private const val MASK_CHARGE_PRIMARY = 0x01
    private const val MASK_CHARGE_SECONDARY = 0x02
    private const val MASK_CHARGE_CASE = 0x04
    private const val MASK_LID_CLOSED = 0x08
    private const val MASK_LID_COUNTER = 0x07
    private const val MAX_BATTERY_NIBBLE = 10
    private const val MAX_COARSE_EXACT_DIFF = 12

    fun extractStatusWord(data: ByteArray): Int? {
        val frame = extractProximityPairingFrame(data) ?: return null
        return ((frame[5].toInt() and 0xFF) shl 24) or
            ((frame[6].toInt() and 0xFF) shl 16) or
            ((frame[7].toInt() and 0xFF) shl 8) or
            (frame[8].toInt() and 0xFF)
    }

    fun parse(
        data: ByteArray,
        rssi: Int = 0,
        encKey: ByteArray? = null,
    ): BleContinuitySnapshot? {
        val frame = extractProximityPairingFrame(data) ?: return null

        val modelIdRaw = ((frame[3].toInt() and 0xFF) shl 8) or (frame[4].toInt() and 0xFF)
        val model = HeadphoneModel.fromBleModelId(modelIdRaw)

        val status = frame[5].toInt() and 0xFF
        val isFlipped = (status and MASK_ORIENTATION_NORMAL) == 0
        val isThisPodInTheCase = (status and MASK_THIS_POD_IN_CASE) != 0
        val isOnePodInCase = (status and MASK_ONE_POD_IN_CASE) != 0
        val areBothPodsInCase = (status and MASK_BOTH_PODS_IN_CASE) != 0

        // When the broadcasting pod is inside the case (bit 6), Apple flips primary/secondary
        // in-ear bit assignments relative to the orientation bit (bit 5).
        val xorFactor = isFlipped xor isThisPodInTheCase
        val leftInEar = if (xorFactor) {
            (status and MASK_SECONDARY_IN_EAR) != 0
        } else {
            (status and MASK_PRIMARY_IN_EAR) != 0
        }
        val rightInEar = if (xorFactor) {
            (status and MASK_PRIMARY_IN_EAR) != 0
        } else {
            (status and MASK_SECONDARY_IN_EAR) != 0
        }

        // Apple Proximity Pairing byte 6: when !isFlipped (Left primary), LOWER nibble is Left
        // and UPPER nibble is Right; when isFlipped (Right primary), nibbles swap.
        val budsByte = frame[6].toInt() and 0xFF
        val lowerNibble = budsByte and 0x0F
        val upperNibble = (budsByte ushr 4) and 0x0F
        val leftNibble = if (isFlipped) upperNibble else lowerNibble
        val rightNibble = if (isFlipped) lowerNibble else upperNibble

        val caseAndChargeByte = frame[7].toInt() and 0xFF
        val caseNibble = caseAndChargeByte and 0x0F
        val chargeFlags = (caseAndChargeByte ushr 4) and 0x0F

        val primaryCharging = (chargeFlags and MASK_CHARGE_PRIMARY) != 0
        val secondaryCharging = (chargeFlags and MASK_CHARGE_SECONDARY) != 0
        val caseCharging = (chargeFlags and MASK_CHARGE_CASE) != 0

        val leftCharging = if (isFlipped) secondaryCharging else primaryCharging
        val rightCharging = if (isFlipped) primaryCharging else secondaryCharging

        val coarseLeft = BatteryReading(
            level = nibbleToPercent(leftNibble),
            isCharging = leftCharging,
            source = TelemetrySource.BLE_COARSE,
        )
        val coarseRight = BatteryReading(
            level = nibbleToPercent(rightNibble),
            isCharging = rightCharging,
            source = TelemetrySource.BLE_COARSE,
        )
        val coarseCase = BatteryReading(
            level = nibbleToPercent(caseNibble),
            isCharging = caseCharging,
            source = TelemetrySource.BLE_COARSE,
        )

        val decrypted = encKey?.let { ProximityCrypto.decryptContinuityTail(frame, it) }
        val validatedDecrypted = decrypted?.takeIf {
            validateDecryptedTail(
                block = it,
                coarseLeft = coarseLeft,
                coarseRight = coarseRight,
                coarseCase = coarseCase,
                isFlipped = isFlipped,
            )
        }
        val decLeft = validatedDecrypted?.let { parseDecryptedBattery(it[if (isFlipped) 2 else 1].toInt() and 0xFF) }
        val decRight = validatedDecrypted?.let { parseDecryptedBattery(it[if (isFlipped) 1 else 2].toInt() and 0xFF) }
        val decCase = validatedDecrypted?.let { parseDecryptedBattery(it[3].toInt() and 0xFF) }
        val isDecrypted = decLeft != null || decRight != null || decCase != null

        val leftBattery = if (isDecrypted) (decLeft ?: coarseLeft) else coarseLeft
        val rightBattery = if (isDecrypted) (decRight ?: coarseRight) else coarseRight
        val caseBattery = if (isDecrypted) (decCase ?: coarseCase) else coarseCase

        val leftInCaseByStatus = areBothPodsInCase ||
            (isThisPodInTheCase && !isFlipped) ||
            (isOnePodInCase && !isThisPodInTheCase && isFlipped)
        val rightInCaseByStatus = areBothPodsInCase ||
            (isThisPodInTheCase && isFlipped) ||
            (isOnePodInCase && !isThisPodInTheCase && !isFlipped)

        val hasCaseContext = isThisPodInTheCase || isOnePodInCase || areBothPodsInCase
        // A bit-4-only frame from the out-of-case pod carries a stale lid byte that can falsely
        // decode as OPEN even while the case is physically closed; report UNKNOWN instead.
        val lidReadingReliable = isThisPodInTheCase || areBothPodsInCase

        val lidByte = frame[8].toInt() and 0xFF
        val lidState = when {
            !hasCaseContext -> CaseLidState.NOT_IN_CASE
            !lidReadingReliable -> CaseLidState.UNKNOWN
            (lidByte and MASK_LID_CLOSED) == 0 -> CaseLidState.OPEN
            else -> CaseLidState.CLOSED
        }
        val lidCounter = lidByte and MASK_LID_COUNTER

        val rawStatusBytesHex = AapPackets.toHexString(frame.copyOfRange(5, 9))

        return BleContinuitySnapshot(
            modelIdRaw = modelIdRaw,
            model = model,
            leftBattery = leftBattery,
            rightBattery = rightBattery,
            caseBattery = caseBattery,
            leftPlacement = resolvePlacement(leftInEar, leftBattery.isCharging, leftBattery.level, leftInCaseByStatus),
            rightPlacement = resolvePlacement(rightInEar, rightBattery.isCharging, rightBattery.level, rightInCaseByStatus),
            isFlipped = isFlipped,
            lidState = lidState,
            hasCaseContext = hasCaseContext,
            isDecrypted = isDecrypted,
            lidCounter = lidCounter,
            rssi = rssi,
            rawStatusBytesHex = rawStatusBytesHex,
        )
    }

    private fun extractProximityPairingFrame(data: ByteArray): ByteArray? {
        if (data.size < MIN_PAYLOAD_SIZE) return null
        if (data[0] == TYPE_PROXIMITY_PAIRING && data[1] == SUBTYPE_PROXIMITY_PAIRING) {
            return if (data.size == MIN_PAYLOAD_SIZE) data else data.copyOfRange(0, MIN_PAYLOAD_SIZE)
        }
        var offset = 0
        while (offset + 2 <= data.size) {
            val type = data[offset]
            val length = data[offset + 1].toInt() and 0xFF
            val nextOffset = offset + 2 + length
            if (nextOffset > data.size) return null
            if (type == TYPE_PROXIMITY_PAIRING && length == SUBTYPE_PROXIMITY_PAIRING_LEN) {
                return data.copyOfRange(offset, nextOffset)
            }
            offset = nextOffset
        }
        return null
    }

    private fun validateDecryptedTail(
        block: ByteArray,
        coarseLeft: BatteryReading,
        coarseRight: BatteryReading,
        coarseCase: BatteryReading,
        isFlipped: Boolean,
    ): Boolean {
        val rawPrimary = block[1].toInt() and 0xFF
        val rawSecondary = block[2].toInt() and 0xFF
        val rawCase = block[3].toInt() and 0xFF
        if (!isValidRawOrSentinel(rawPrimary) ||
            !isValidRawOrSentinel(rawSecondary) ||
            !isValidRawOrSentinel(rawCase)
        ) {
            return false
        }
        val decLeft = parseDecryptedBattery(if (isFlipped) rawSecondary else rawPrimary)
        val decRight = parseDecryptedBattery(if (isFlipped) rawPrimary else rawSecondary)
        val decCase = parseDecryptedBattery(rawCase)
        if (decLeft == null && decRight == null && decCase == null) return false
        return matchesCoarse(coarseLeft, decLeft) &&
            matchesCoarse(coarseRight, decRight) &&
            matchesCoarse(coarseCase, decCase)
    }

    private fun isValidRawOrSentinel(raw: Int): Boolean =
        raw == 0xFF || raw == 0x7F || (raw and 0x7F) <= 100

    private fun matchesCoarse(coarse: BatteryReading, dec: BatteryReading?): Boolean {
        if (dec == null) return true
        val coarseLevel = coarse.level ?: return false
        val decLevel = dec.level ?: return true
        return abs(decLevel - coarseLevel) <= MAX_COARSE_EXACT_DIFF &&
            dec.isCharging == coarse.isCharging
    }

    private fun parseDecryptedBattery(rawByte: Int): BatteryReading? {
        if (rawByte == 0xFF) return null
        val level = rawByte and 0x7F
        if (level > 100) return null
        val isCharging = (rawByte and 0x80) != 0
        return BatteryReading(
            level = level,
            isCharging = isCharging,
            source = TelemetrySource.BLE_EXACT,
        )
    }

    private fun nibbleToPercent(nibble: Int): Int? =
        if (nibble in 0..MAX_BATTERY_NIBBLE) nibble * 10 else null

    private fun resolvePlacement(
        inEar: Boolean,
        isCharging: Boolean,
        level: Int?,
        inCaseByStatus: Boolean,
    ): EarPlacement = when {
        level == null -> EarPlacement.UNKNOWN
        inEar -> EarPlacement.IN_EAR
        isCharging || inCaseByStatus -> EarPlacement.IN_CASE
        else -> EarPlacement.OUT_OF_EAR
    }
}
