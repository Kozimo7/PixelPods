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

data class PodsState(
    val hasBluetoothPermissions: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val associatedAddress: String? = null,
    val associatedName: String? = null,
    val isCdmAssociated: Boolean = false,
    val model: HeadphoneModel = HeadphoneModel.AIRPODS_PRO_3,
    val detectedBleModelHex: String? = null,
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val l2capStrategy: String? = null,
    val lastError: String? = null,
    val leftBattery: BatteryReading = BatteryReading(),
    val rightBattery: BatteryReading = BatteryReading(),
    val caseBattery: BatteryReading = BatteryReading(),
    val leftPlacement: EarPlacement = EarPlacement.UNKNOWN,
    val rightPlacement: EarPlacement = EarPlacement.UNKNOWN,
    val isLidOpen: Boolean = false,
    val listeningMode: ListeningMode = ListeningMode.OFF,
    val adaptiveNoiseLevel: Int = 50,
    val oneBudAncEnabled: Boolean = true,
    val conversationAwarenessEnabled: Boolean = false,
    val autoPauseEnabled: Boolean = true,
    val autoResumeGraceSeconds: Int = 60,
    val autoConnectOnLidOpen: Boolean = true,
    val bondedDevices: List<BondedDeviceSummary> = emptyList(),
    val protocolLog: List<ProtocolLogEntry> = emptyList(),
) {
    val isAapConnected: Boolean
        get() = status == ConnectionStatus.CONNECTED_AAP

    val displayDeviceName: String
        get() = associatedName?.takeIf { it.isNotBlank() } ?: model.displayName
}
