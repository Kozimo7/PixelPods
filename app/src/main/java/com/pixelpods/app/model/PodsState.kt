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
    UNKNOWN("Unknown"),
}

enum class TelemetrySource(val label: String) {
    NONE("No telemetry"),
    BLE_COARSE("BLE 10%"),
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

data class BatteryReading(
    val level: Int? = null,
    val isCharging: Boolean = false,
    val source: TelemetrySource = TelemetrySource.NONE,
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
    val isLidOpen: Boolean = false,
    val listeningMode: ListeningMode = ListeningMode.OFF,
    val adaptiveNoiseLevel: Int = 50,
    val oneBudAncEnabled: Boolean = true,
    val conversationAwarenessEnabled: Boolean = false,
    val personalizedVolumeEnabled: Boolean = false,
    val loudSoundReductionEnabled: Boolean = false,
) {
    val isAapConnected: Boolean
        get() = status == ConnectionStatus.CONNECTED_AAP

    val activeTelemetrySource: TelemetrySource
        get() {
            val sources = listOf(leftBattery.source, rightBattery.source, caseBattery.source)
            return when {
                TelemetrySource.AAP_EXACT in sources -> TelemetrySource.AAP_EXACT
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
    val caseOpenPopupEnabled: Boolean = true,
)

data class PodsUiState(
    val hasBluetoothPermissions: Boolean = false,
    val isCdmAssociated: Boolean = false,
    val bondedDevices: List<BondedDeviceSummary> = emptyList(),
    val telemetry: PodsTelemetry = PodsTelemetry(),
    val preferences: PodsPreferences = PodsPreferences(),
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
    data object ResendHandshake : PodsAction
    data class SendAllowOff(val enabled: Boolean) : PodsAction
    data class SendRawHex(val hex: String) : PodsAction
    data object ClearLogs : PodsAction
}
