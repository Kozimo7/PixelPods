package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HeadphoneModel
import com.pixelpods.app.model.TelemetrySource

data class BleContinuitySnapshot(
    val modelIdRaw: Int,
    val model: HeadphoneModel,
    val leftBattery: BatteryReading,
    val rightBattery: BatteryReading,
    val caseBattery: BatteryReading,
    val leftPlacement: EarPlacement,
    val rightPlacement: EarPlacement,
    val isLidOpen: Boolean,
    val lidCounter: Int,
    val rssi: Int,
) {
    val modelIdHex: String
        get() = "0x" + modelIdRaw.toString(16).uppercase().padStart(4, '0')
}

/**
 * Pure-Kotlin parser for Apple Continuity / Proximity Pairing BLE manufacturer frames
 * (Company ID 0x004C, Ad Type 0xFF, payload starting with 0x07 0x19).
 */
object BleContinuityParser {
    const val APPLE_MANUFACTURER_ID = 0x004C
    private const val MIN_PAYLOAD_SIZE = 27

    fun parse(data: ByteArray, rssi: Int = 0): BleContinuitySnapshot? {
        if (data.size < MIN_PAYLOAD_SIZE) return null
        if (data[0] != 0x07.toByte() || data[1] != 0x19.toByte()) return null

        val modelIdRaw = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        val model = HeadphoneModel.fromBleModelId(modelIdRaw)

        val status = data[5].toInt() and 0xFF
        val isFlipped = (status and 0x20) == 0

        val primaryInEar = (status and 0x02) != 0
        val secondaryInEar = (status and 0x08) != 0
        val bothInCase = (status and 0x01) != 0 && (status and 0x04) != 0

        val budsByte = data[6].toInt() and 0xFF
        val primaryNibble = (budsByte ushr 4) and 0x0F
        val secondaryNibble = budsByte and 0x0F

        val caseAndChargeByte = data[7].toInt() and 0xFF
        val caseNibble = caseAndChargeByte and 0x0F
        val chargeFlags = (caseAndChargeByte ushr 4) and 0x0F

        val primaryCharging = (chargeFlags and 0x01) != 0
        val secondaryCharging = (chargeFlags and 0x02) != 0
        val caseCharging = (chargeFlags and 0x04) != 0

        val leftNibble = if (isFlipped) secondaryNibble else primaryNibble
        val rightNibble = if (isFlipped) primaryNibble else secondaryNibble
        val leftCharging = if (isFlipped) secondaryCharging else primaryCharging
        val rightCharging = if (isFlipped) primaryCharging else secondaryCharging
        val leftInEar = if (isFlipped) secondaryInEar else primaryInEar
        val rightInEar = if (isFlipped) primaryInEar else secondaryInEar

        val lidByte = data[8].toInt() and 0xFF
        val lidOpen = (lidByte and 0x08) != 0 || !bothInCase
        val lidCounter = lidByte and 0x07

        val leftPlacement = resolvePlacement(leftInEar, leftCharging, leftNibble)
        val rightPlacement = resolvePlacement(rightInEar, rightCharging, rightNibble)

        return BleContinuitySnapshot(
            modelIdRaw = modelIdRaw,
            model = model,
            leftBattery = BatteryReading(
                level = nibbleToPercent(leftNibble),
                isCharging = leftCharging,
                source = TelemetrySource.BLE_COARSE,
            ),
            rightBattery = BatteryReading(
                level = nibbleToPercent(rightNibble),
                isCharging = rightCharging,
                source = TelemetrySource.BLE_COARSE,
            ),
            caseBattery = BatteryReading(
                level = nibbleToPercent(caseNibble),
                isCharging = caseCharging,
                source = TelemetrySource.BLE_COARSE,
            ),
            leftPlacement = leftPlacement,
            rightPlacement = rightPlacement,
            isLidOpen = lidOpen,
            lidCounter = lidCounter,
            rssi = rssi,
        )
    }

    private fun nibbleToPercent(nibble: Int): Int? = when {
        nibble in 0..10 -> nibble * 10
        else -> null
    }

    private fun resolvePlacement(inEar: Boolean, isCharging: Boolean, nibble: Int): EarPlacement = when {
        nibble !in 0..10 -> EarPlacement.UNKNOWN
        inEar -> EarPlacement.IN_EAR
        isCharging -> EarPlacement.IN_CASE
        else -> EarPlacement.OUT_OF_EAR
    }
}
