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
    val appleModelNumbers: Set<String>,
    val capabilities: HeadphoneCapabilities,
) {
    AIRPODS_PRO_3(
        displayName = "AirPods Pro 3",
        bleModelIds = setOf(0x2720, 0x2027),
        appleModelNumbers = setOf("A3064", "A3063", "A3065"),
        capabilities = HeadphoneCapabilities(),
    ),
    AIRPODS_PRO_2_USBC(
        displayName = "AirPods Pro 2 (USB-C)",
        bleModelIds = setOf(0x2420, 0x2024),
        appleModelNumbers = setOf("A2968", "A3047", "A3048", "A3049"),
        capabilities = HeadphoneCapabilities(),
    ),
    AIRPODS_PRO_2_LIGHTNING(
        displayName = "AirPods Pro 2",
        bleModelIds = setOf(0x1420, 0x2014),
        appleModelNumbers = setOf("A2698", "A2699", "A2700", "A2931"),
        capabilities = HeadphoneCapabilities(),
    ),
    AIRPODS_PRO_1(
        displayName = "AirPods Pro",
        bleModelIds = setOf(0x0E20, 0x200E),
        appleModelNumbers = setOf("A2084", "A2083", "A2190"),
        capabilities = HeadphoneCapabilities(
            supportsAdaptiveAudio = false,
            supportsConversationAwareness = false,
            supportsStemSwipeVolume = false,
            supportsCaseSounds = false,
        ),
    ),
    AIRPODS_4_ANC(
        displayName = "AirPods 4 (ANC)",
        bleModelIds = setOf(0x1B20, 0x201B),
        appleModelNumbers = setOf("A3056", "A3055", "A3057", "A3059"),
        capabilities = HeadphoneCapabilities(
            supportsAnc = true,
            supportsTransparency = true,
            supportsAdaptiveAudio = true,
            supportsOneBudAnc = true,
            supportsConversationAwareness = true,
            supportsEarDetection = true,
            supportsStemSwipeVolume = false,
            supportsCaseBattery = true,
            supportsCaseSounds = true,
        ),
    ),
    AIRPODS_4(
        displayName = "AirPods 4",
        bleModelIds = setOf(0x1920, 0x2019),
        appleModelNumbers = setOf("A3053", "A3050", "A3054", "A3058"),
        capabilities = HeadphoneCapabilities(
            supportsAnc = false,
            supportsTransparency = false,
            supportsAdaptiveAudio = false,
            supportsOneBudAnc = false,
            supportsConversationAwareness = false,
            supportsEarDetection = true,
            supportsStemSwipeVolume = false,
            supportsCaseBattery = true,
            supportsCaseSounds = false,
        ),
    ),
    AIRPODS_3(
        displayName = "AirPods 3",
        bleModelIds = setOf(0x1320, 0x2013),
        appleModelNumbers = setOf("A2564", "A2565", "A2566", "A2897"),
        capabilities = HeadphoneCapabilities(
            supportsAnc = false,
            supportsTransparency = false,
            supportsAdaptiveAudio = false,
            supportsOneBudAnc = false,
            supportsConversationAwareness = false,
            supportsEarDetection = true,
            supportsStemSwipeVolume = false,
            supportsCaseBattery = true,
            supportsCaseSounds = false,
        ),
    ),
    UNKNOWN(
        displayName = "AirPods",
        bleModelIds = emptySet(),
        appleModelNumbers = emptySet(),
        capabilities = HeadphoneCapabilities(),
    );

    companion object {
        private val MODEL_NUMBER_REGEX = Regex("""\bA\d{4}\b""")

        fun fromBleModelId(rawBe: Int): HeadphoneModel =
            entries.firstOrNull { rawBe in it.bleModelIds } ?: UNKNOWN

        fun fromModelNumber(modelNumber: String): HeadphoneModel? {
            val normalized = modelNumber.trim().uppercase()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { normalized in it.appleModelNumbers }
        }

        fun fromMetadataStrings(strings: List<String>): HeadphoneModel? {
            for (raw in strings) {
                fromModelNumber(raw)?.let { return it }
                val upper = raw.uppercase()
                for (match in MODEL_NUMBER_REGEX.findAll(upper)) {
                    fromModelNumber(match.value)?.let { return it }
                }
            }
            return null
        }
    }
}
