package com.pixelpods.app.model

const val EQ_BAND_COUNT = 10
const val BUILTIN_FLAT_ID = "builtin_flat"

val EQ_CENTER_FREQUENCIES_HZ: List<Int> = listOf(
    31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000,
)

val EQ_BAND_LABELS: List<String> = listOf(
    "31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k",
)

val EQ_BAND_DESCRIPTIONS: List<String> = listOf(
    "Sub-bass",
    "Deep bass",
    "Upper bass",
    "Warmth",
    "Low mids",
    "Midrange",
    "Upper mids",
    "Presence",
    "Brilliance",
    "Air",
)

val EQ_UPPER_CUTOFFS_HZ: List<Float> = listOf(
    44f, 88f, 177f, 354f, 707f, 1414f, 2828f, 5657f, 11314f, 20000f,
)

enum class EqPresetCategory(val label: String) {
    SIGNATURE("Signature"),
    GENRES("Genres"),
    SPOKEN("Spoken & Focus"),
    CUSTOM("Custom"),
}

enum class EqAttachmentStatus(val label: String) {
    INACTIVE("Off"),
    WAITING_FOR_AIRPODS("Waiting for AirPods"),
    ACTIVE_GLOBAL("Active · Global"),
    ACTIVE_SESSION("Active · App session"),
    ACTIVE_HYBRID("Active · Hybrid"),
    UNAVAILABLE("Unavailable"),
}

data class EqPreset(
    val id: String,
    val name: String,
    val bandGainsDb: List<Float>,
    val isBuiltIn: Boolean = false,
    val category: EqPresetCategory = if (isBuiltIn) EqPresetCategory.SIGNATURE else EqPresetCategory.CUSTOM,
)

data class EqConfig(
    val enabled: Boolean = false,
    val onlyWhenAirPodsConnected: Boolean = true,
    val autoPreampEnabled: Boolean = true,
    val manualPreampDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    val activePresetId: String = BUILTIN_FLAT_ID,
    val bandGainsDb: List<Float> = List(EQ_BAND_COUNT) { 0f },
    val customPresets: List<EqPreset> = emptyList(),
)

data class EqUiState(
    val config: EqConfig = EqConfig(),
    val attachmentStatus: EqAttachmentStatus = EqAttachmentStatus.INACTIVE,
    val activeSessionCount: Int = 0,
    val lastNotice: String? = null,
    val hasControl: Boolean = false,
    val preEqVerified: Boolean = false,
    val routedOutputLabel: String = "",
    val activeSessionPackages: List<String> = emptyList(),
)

sealed interface EqAction {
    data class SetEnabled(val enabled: Boolean) : EqAction
    data class SetOnlyWhenAirPodsConnected(val enabled: Boolean) : EqAction
    data class SetAutoPreamp(val enabled: Boolean) : EqAction
    data class SetManualPreamp(val db: Float) : EqAction
    data class SetLimiterEnabled(val enabled: Boolean) : EqAction
    data class SetBandGain(val bandIndex: Int, val gainDb: Float) : EqAction
    data object ResetBands : EqAction
    data class SelectPreset(val presetId: String) : EqAction
    data class SaveCustomPreset(val name: String) : EqAction
    data class UpdateCustomPreset(val presetId: String) : EqAction
    data class RenameCustomPreset(val presetId: String, val newName: String) : EqAction
    data class DuplicatePreset(val presetId: String) : EqAction
    data class DeleteCustomPreset(val presetId: String) : EqAction
    data class ImportGraphicEq(val rawText: String, val suggestedName: String? = null) : EqAction
    data object DismissNotice : EqAction
    data object Reattach : EqAction
    data class SetHardwareEq(val enabled: Boolean, val low: Int, val mid: Int, val high: Int) : EqAction
    data class SetSwapLeftRightTelemetry(val enabled: Boolean) : EqAction
}
