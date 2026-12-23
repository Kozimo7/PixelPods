package com.pixelpods.app.model

enum class ListeningMode(val aapByte: Byte, val label: String) {
    OFF(0x01, "Off"),
    ANC(0x02, "Noise Cancelling"),
    TRANSPARENCY(0x03, "Transparency"),
    ADAPTIVE(0x04, "Adaptive");

    companion object {
        fun fromAapByte(value: Byte): ListeningMode? =
            entries.firstOrNull { it.aapByte == value }
    }
}

enum class EarPlacement(val label: String) {
    IN_EAR("In ear"),
    OUT_OF_EAR("Out"),
    IN_CASE("In case"),
    DISCONNECTED("Offline"),
    UNKNOWN("Unknown"),
}

enum class CaseLidState(val label: String) {
    OPEN("Open"),
    CLOSED("Closed"),
    NOT_IN_CASE("Empty"),
    UNKNOWN("--"),
}

enum class CaseOccupancy(val label: String) {
    EMPTY("Empty"),
    LEFT_ONLY("L in case"),
    RIGHT_ONLY("R in case"),
    BOTH("L & R in case"),
    UNKNOWN("--"),
}

enum class TelemetrySource(val label: String) {
    NONE("No telemetry"),
    BLE_COARSE("BLE 10%"),
    BLE_EXACT("BLE 1%"),
    AAP_EXACT("AAP 1%"),
}

enum class AutoResumeGrace(
    val seconds: Int,
    val label: String,
    val shortLabel: String,
) {
    OFF(0, "Off", "no"),
    SEC_30(30, "30s", "30s"),
    SEC_60(60, "60s", "60s"),
    MIN_2(120, "2 min", "2m"),
    ALWAYS(-1, "Always", "always");

    companion object {
        fun fromSeconds(seconds: Int): AutoResumeGrace =
            entries.firstOrNull { it.seconds == seconds } ?: SEC_60
    }
}

enum class PressSpeed(val aapByte: Byte, val label: String) {
    DEFAULT(0x00, "Default"),
    SLOWER(0x01, "Slower"),
    SLOWEST(0x02, "Slowest");

    companion object {
        fun fromAapByte(value: Byte): PressSpeed? =
            entries.firstOrNull { it.aapByte == value }
    }
}

enum class HoldDuration(val aapByte: Byte, val label: String) {
    DEFAULT(0x00, "Default"),
    SHORTER(0x01, "Shorter"),
    SHORTEST(0x02, "Shortest");

    companion object {
        fun fromAapByte(value: Byte): HoldDuration? =
            entries.firstOrNull { it.aapByte == value }
    }
}

enum class CallPressAction(val aapByte: Byte, val label: String) {
    SINGLE_PRESS(0x02, "Press once"),
    DOUBLE_PRESS(0x03, "Press twice");

    fun opposite(): CallPressAction = when (this) {
        SINGLE_PRESS -> DOUBLE_PRESS
        DOUBLE_PRESS -> SINGLE_PRESS
    }

    companion object {
        fun fromAapByte(value: Byte): CallPressAction? =
            entries.firstOrNull { it.aapByte == value }
    }
}

enum class MicMode(val aapByte: Byte, val label: String) {
    AUTOMATIC(0x00, "Automatic"),
    ALWAYS_RIGHT(0x01, "Always Right"),
    ALWAYS_LEFT(0x02, "Always Left");

    companion object {
        fun fromAapByte(value: Byte): MicMode? =
            entries.firstOrNull { it.aapByte == value }
    }
}

enum class FindBudsTarget(val label: String) {
    LEFT("Left"),
    RIGHT("Right"),
    BOTH("Both"),
}

data class BatteryReading(
    val level: Int? = null,
    val isCharging: Boolean = false,
    val source: TelemetrySource = TelemetrySource.NONE,
    val isCached: Boolean = false,
) {
    val clampedLevel: Int?
        get() = level?.coerceIn(0, 100)

    val isLow: Boolean
        get() {
            val lvl = clampedLevel
            return lvl != null && lvl <= 15 && !isCharging
        }
}

enum class ConnectionStatus(val label: String) {
    DISCONNECTED("Disconnected"),
    BLE_NEARBY("Nearby (BLE)"),
    CONNECTING_L2CAP("Connecting AAP…"),
    CONNECTED_AAP("Connected"),
    ERROR("Connection error"),
}

enum class LogDirection {
    TX,
    RX,
    BLE,
    SYS,
    ERR,
}

data class ProtocolLogEntry(
    val id: Long,
    val timestampMs: Long,
    val direction: LogDirection,
    val summary: String,
    val hex: String = "",
)

data class BondedDeviceSummary(
    val name: String,
    val address: String,
    val isLikelyAppleAudio: Boolean,
)

data class PodsTelemetry(
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val model: HeadphoneModel = HeadphoneModel.AIRPODS_PRO_3,
    val detectedBleModelHex: String? = null,
    val bleRawStatusBytesHex: String? = null,
    val l2capStrategy: String? = null,
    val hiddenApiBypassStatus: String = "Active",
    val lastError: String? = null,
    val metadataStrings: List<String> = emptyList(),
    val leftBattery: BatteryReading = BatteryReading(),
    val rightBattery: BatteryReading = BatteryReading(),
    val caseBattery: BatteryReading = BatteryReading(),
    val leftPlacement: EarPlacement = EarPlacement.UNKNOWN,
    val rightPlacement: EarPlacement = EarPlacement.UNKNOWN,
    val isPrimaryLeft: Boolean = true,
    val hasAuthoritativePrimaryPod: Boolean = false,
    val rawPrimaryPlacement: EarPlacement? = null,
    val rawSecondaryPlacement: EarPlacement? = null,
    val hasLrMismatchHint: Boolean = false,
    val lidState: CaseLidState = CaseLidState.UNKNOWN,
    val hasProximityKeys: Boolean = false,
    val isOwnerBleVerified: Boolean = false,
    val listeningMode: ListeningMode = ListeningMode.OFF,
    val adaptiveNoiseLevel: Int = 50,
    val oneBudAncEnabled: Boolean = true,
    val conversationAwarenessEnabled: Boolean = false,
    val personalizedVolumeEnabled: Boolean = false,
    val loudSoundReductionEnabled: Boolean = false,
    val pressHoldModes: Set<ListeningMode> = setOf(
        ListeningMode.ANC,
        ListeningMode.TRANSPARENCY,
        ListeningMode.ADAPTIVE,
    ),
    val swipeVolumeEnabled: Boolean = true,
    val pressSpeed: PressSpeed = PressSpeed.DEFAULT,
    val holdDuration: HoldDuration = HoldDuration.DEFAULT,
    val muteCallAction: CallPressAction = CallPressAction.SINGLE_PRESS,
    val endCallAction: CallPressAction = CallPressAction.DOUBLE_PRESS,
    val micMode: MicMode = MicMode.AUTOMATIC,
    val toneVolume: Int = 100,
    val caseSoundsEnabled: Boolean = true,
    val caseSoundsKnown: Boolean = false,
    val aapCaseInContact: Boolean = false,
    val hardwareEqEnabled: Boolean = false,
    val hardwareEqLow: Int = 50,
    val hardwareEqMid: Int = 50,
    val hardwareEqHigh: Int = 50,
    val activeFindSoundTarget: FindBudsTarget? = null,
    val findSoundNotice: String? = null,
) {
    val isLidOpen: Boolean
        get() = lidState == CaseLidState.OPEN

    val caseOccupancy: CaseOccupancy
        get() {
            val leftInCase = leftPlacement == EarPlacement.IN_CASE
            val rightInCase = rightPlacement == EarPlacement.IN_CASE
            val leftOut = leftPlacement == EarPlacement.IN_EAR || leftPlacement == EarPlacement.OUT_OF_EAR
            val rightOut = rightPlacement == EarPlacement.IN_EAR || rightPlacement == EarPlacement.OUT_OF_EAR
            return when {
                leftInCase && rightInCase -> CaseOccupancy.BOTH
                leftInCase -> CaseOccupancy.LEFT_ONLY
                rightInCase -> CaseOccupancy.RIGHT_ONLY
                leftOut && rightOut -> CaseOccupancy.EMPTY
                lidState == CaseLidState.NOT_IN_CASE -> CaseOccupancy.EMPTY
                else -> CaseOccupancy.UNKNOWN
            }
        }

    val caseStatusLabel: String
        get() = when (lidState) {
            CaseLidState.OPEN -> when (caseOccupancy) {
                CaseOccupancy.BOTH -> "Open · L & R"
                CaseOccupancy.LEFT_ONLY -> "Open · L in"
                CaseOccupancy.RIGHT_ONLY -> "Open · R in"
                CaseOccupancy.EMPTY -> "Open · Empty"
                CaseOccupancy.UNKNOWN -> "Open"
            }
            CaseLidState.CLOSED -> when (caseOccupancy) {
                CaseOccupancy.BOTH -> "Closed · L & R"
                CaseOccupancy.LEFT_ONLY -> "Closed · L in"
                CaseOccupancy.RIGHT_ONLY -> "Closed · R in"
                CaseOccupancy.EMPTY -> "Closed · Empty"
                CaseOccupancy.UNKNOWN -> "Closed"
            }
            CaseLidState.NOT_IN_CASE -> when (caseOccupancy) {
                CaseOccupancy.BOTH -> "L & R in case"
                CaseOccupancy.LEFT_ONLY -> "L in case"
                CaseOccupancy.RIGHT_ONLY -> "R in case"
                CaseOccupancy.EMPTY, CaseOccupancy.UNKNOWN -> "Empty"
            }
            CaseLidState.UNKNOWN -> caseOccupancy.label
        }

    val caseStatusSpokenLabel: String
        get() {
            val occupancySpoken = when (caseOccupancy) {
                CaseOccupancy.BOTH -> "left and right in case"
                CaseOccupancy.LEFT_ONLY -> "left in case"
                CaseOccupancy.RIGHT_ONLY -> "right in case"
                CaseOccupancy.EMPTY -> "empty"
                CaseOccupancy.UNKNOWN -> null
            }
            return when (lidState) {
                CaseLidState.OPEN -> occupancySpoken?.let { "Lid open, $it" } ?: "Lid open"
                CaseLidState.CLOSED -> occupancySpoken?.let { "Lid closed, $it" } ?: "Lid closed"
                CaseLidState.NOT_IN_CASE -> occupancySpoken?.replaceFirstChar(Char::uppercase) ?: "Empty"
                CaseLidState.UNKNOWN -> occupancySpoken?.replaceFirstChar(Char::uppercase) ?: "Unknown"
            }
        }

    val isAapConnected: Boolean
        get() = status == ConnectionStatus.CONNECTED_AAP

    val isTelemetryCached: Boolean
        get() {
            val present = listOf(leftBattery, rightBattery, caseBattery).filter { it.clampedLevel != null }
            return present.isNotEmpty() && present.all { it.isCached }
        }

    val activeTelemetrySource: TelemetrySource
        get() {
            val sources = listOf(leftBattery.source, rightBattery.source, caseBattery.source)
            return when {
                TelemetrySource.AAP_EXACT in sources -> TelemetrySource.AAP_EXACT
                TelemetrySource.BLE_EXACT in sources -> TelemetrySource.BLE_EXACT
                TelemetrySource.BLE_COARSE in sources -> TelemetrySource.BLE_COARSE
                else -> TelemetrySource.NONE
            }
        }
}

data class PodsPreferences(
    val associatedAddress: String? = null,
    val associatedName: String? = null,
    val oneBudAncEnabled: Boolean = true,
    val autoPauseEnabled: Boolean = true,
    val autoResumeGrace: AutoResumeGrace = AutoResumeGrace.SEC_60,
    val autoConnectOnLidOpen: Boolean = true,
    val swapLeftRightTelemetry: Boolean = false,
    val caseSoundsEnabled: Boolean? = null,
)

data class PodsUiState(
    val hasBluetoothPermissions: Boolean = false,
    val isCdmAssociated: Boolean = false,
    val bondedDevices: List<BondedDeviceSummary> = emptyList(),
    val telemetry: PodsTelemetry = PodsTelemetry(),
    val preferences: PodsPreferences = PodsPreferences(),
    val eq: EqUiState = EqUiState(),
) {
    val displayDeviceName: String
        get() = preferences.associatedName?.takeIf { it.isNotBlank() } ?: telemetry.model.displayName
}

sealed interface PodsAction {
    data class SelectAndConnect(val address: String, val name: String) : PodsAction
    data object ConnectAssociated : PodsAction
    data object Disconnect : PodsAction
    data class SetListeningMode(val mode: ListeningMode) : PodsAction
    data object CycleListeningMode : PodsAction
    data class SetOneBudAnc(val enabled: Boolean) : PodsAction
    data class SetPersonalizedVolume(val enabled: Boolean) : PodsAction
    data class SetConversationAwareness(val enabled: Boolean) : PodsAction
    data class SetAdaptiveNoiseLevel(val level: Int) : PodsAction
    data class SetLoudSoundReduction(val enabled: Boolean) : PodsAction
    data class SetAutoPause(val enabled: Boolean) : PodsAction
    data class SetAutoResumeGrace(val grace: AutoResumeGrace) : PodsAction
    data class SetAutoConnectOnLidOpen(val enabled: Boolean) : PodsAction
    data class SetPressHoldModes(val modes: Set<ListeningMode>) : PodsAction
    data class SetSwipeVolume(val enabled: Boolean) : PodsAction
    data class SetPressSpeed(val speed: PressSpeed) : PodsAction
    data class SetHoldDuration(val duration: HoldDuration) : PodsAction
    data class SetCallControls(val muteAction: CallPressAction, val endAction: CallPressAction) : PodsAction
    data class SetMicMode(val mode: MicMode) : PodsAction
    data class SetToneVolume(val level: Int) : PodsAction
    data class SetCaseSounds(val enabled: Boolean) : PodsAction
    data class RenameAirPods(val newName: String) : PodsAction
    data class PlayFindSound(val target: FindBudsTarget) : PodsAction
    data object StopFindSound : PodsAction
    data object DismissFindSoundNotice : PodsAction
    data object ResendHandshake : PodsAction
    data class SendAllowOff(val enabled: Boolean) : PodsAction
    data class SendRawHex(val hex: String) : PodsAction
    data object ClearLogs : PodsAction
}
