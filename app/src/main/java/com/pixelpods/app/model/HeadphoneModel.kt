package com.pixelpods.app.model

/**
 * Hardware capability descriptor so PixelPods can support AirPods Pro 3 natively
 * while cleanly extending to other AirPods and Android devices later.
 */
data class HeadphoneCapabilities(
    val supportsAnc: Boolean = true,
    val supportsTransparency: Boolean = true,
    val supportsAdaptiveAudio: Boolean = true,
    val supportsOneBudAnc: Boolean = true,
    val supportsConversationAwareness: Boolean = true,
    val supportsEarDetection: Boolean = true,
    val supportsStemSwipeVolume: Boolean = true,
    val supportsCaseBattery: Boolean = true,
    val supportsCaseSounds: Boolean = true,
)

enum class HeadphoneModel(
    val displayName: String,
    val bleModelIds: Set<Int>,
    val budSpecHours: Int,
    val caseSpecHours: Int,
    val capabilities: HeadphoneCapabilities,
) {
    AIRPODS_PRO_3(
        displayName = "AirPods Pro 3",
        bleModelIds = setOf(0x2720, 0x2027),
        budSpecHours = 8,
        caseSpecHours = 24,
        capabilities = HeadphoneCapabilities(),
    ),
    AIRPODS_PRO_2_USBC(
        displayName = "AirPods Pro 2 (USB-C)",
        bleModelIds = setOf(0x2420, 0x2024),
        budSpecHours = 6,
        caseSpecHours = 30,
        capabilities = HeadphoneCapabilities(),
    ),
    AIRPODS_PRO_2_LIGHTNING(
        displayName = "AirPods Pro 2",
        bleModelIds = setOf(0x1420, 0x2014),
        budSpecHours = 6,
        caseSpecHours = 30,
        capabilities = HeadphoneCapabilities(supportsCaseSounds = true),
    ),
    AIRPODS_PRO_1(
        displayName = "AirPods Pro",
        bleModelIds = setOf(0x0E20, 0x200E),
        budSpecHours = 4,
        caseSpecHours = 24,
        capabilities = HeadphoneCapabilities(
            supportsAdaptiveAudio = false,
            supportsConversationAwareness = false,
            supportsStemSwipeVolume = false,
            supportsCaseSounds = false,
        ),
    ),
    UNKNOWN(
        displayName = "AirPods",
        bleModelIds = emptySet(),
        budSpecHours = 5,
        caseSpecHours = 24,
        capabilities = HeadphoneCapabilities(),
    );

    companion object {
        fun fromBleModelId(rawBe: Int): HeadphoneModel =
            entries.firstOrNull { rawBe in it.bleModelIds } ?: UNKNOWN
    }
}
