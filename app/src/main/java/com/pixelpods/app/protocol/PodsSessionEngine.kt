package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.HeadphoneModel
import com.pixelpods.app.model.PodsPreferences
import com.pixelpods.app.model.PodsTelemetry
import com.pixelpods.app.model.TelemetrySource

sealed interface SessionInput {
    data object TransportConnecting : SessionInput
    data class TransportConnected(val strategy: String) : SessionInput
    data class TransportDisconnected(val error: String?) : SessionInput
    data class InboundAapEvent(val event: AapEvent) : SessionInput
    data class BleSnapshot(val snapshot: BleContinuitySnapshot, val rssi: Int) : SessionInput
    data class CommandWriteFailed(val description: String) : SessionInput
}

sealed interface SessionEffect {
    data class SendAapPacket(val bytes: ByteArray, val description: String) : SessionEffect
}

data class SessionTransition(
    val telemetry: PodsTelemetry,
    val effects: List<SessionEffect> = emptyList(),
)

/**
 * Pure-Kotlin state reducer for AirPods AAP & BLE Continuity sessions.
 * Keeps all protocol transitions, orientation mapping, commuter BLE filtering, and
 * disconnect cleanup in one unit-testable module with zero Android framework imports.
 */
object PodsSessionEngine {
    const val MIN_BLE_RSSI_DBM = -72

    fun reduce(
        current: PodsTelemetry,
        prefs: PodsPreferences,
        input: SessionInput,
    ): SessionTransition = when (input) {
        SessionInput.TransportConnecting -> SessionTransition(
            telemetry = current.copy(
                status = ConnectionStatus.CONNECTING_L2CAP,
                lastError = null,
            ),
        )

        is SessionInput.TransportConnected -> SessionTransition(
            telemetry = current.copy(
                status = ConnectionStatus.CONNECTED_AAP,
                l2capStrategy = input.strategy,
                lastError = null,
            ),
            effects = listOf(
                SessionEffect.SendAapPacket(AapPackets.handshake(), "Handshake"),
            ),
        )

        is SessionInput.TransportDisconnected -> SessionTransition(
            telemetry = current.copy(
                status = if (input.error != null) ConnectionStatus.ERROR else ConnectionStatus.DISCONNECTED,
                l2capStrategy = null,
                lastError = input.error,
                leftBattery = clearIfAap(current.leftBattery),
                rightBattery = clearIfAap(current.rightBattery),
                caseBattery = clearIfAap(current.caseBattery),
                leftPlacement = EarPlacement.UNKNOWN,
                rightPlacement = EarPlacement.UNKNOWN,
            ),
        )

        is SessionInput.CommandWriteFailed -> SessionTransition(
            telemetry = current.copy(lastError = "Command failed: ${input.description}"),
        )

        is SessionInput.BleSnapshot -> reduceBleSnapshot(current, input.snapshot, input.rssi)

        is SessionInput.InboundAapEvent -> reduceAapEvent(current, prefs, input.event)
    }

    private fun reduceBleSnapshot(
        current: PodsTelemetry,
        snapshot: BleContinuitySnapshot,
        rssi: Int,
    ): SessionTransition {
        // Ignore distant commuter devices when not actively connected to AAP.
        if (!current.isAapConnected && rssi != 0 && rssi < MIN_BLE_RSSI_DBM) {
            return SessionTransition(current)
        }

        // While AAP is connected, never allow nearby random BLE broadcasts to clobber
        // live model, exact 1% battery, or ear placement. Only update lid status if model matches.
        if (current.isAapConnected) {
            val matchesModel = current.model == HeadphoneModel.UNKNOWN || current.model == snapshot.model
            return if (matchesModel) {
                SessionTransition(
                    current.copy(
                        isLidOpen = snapshot.isLidOpen,
                        bleRawStatusBytesHex = snapshot.rawStatusBytesHex,
                    ),
                )
            } else {
                SessionTransition(current)
            }
        }

        val nextStatus = if (current.status == ConnectionStatus.DISCONNECTED) {
            ConnectionStatus.BLE_NEARBY
        } else {
            current.status
        }

        return SessionTransition(
            current.copy(
                model = snapshot.model,
                detectedBleModelHex = snapshot.modelIdHex,
                bleRawStatusBytesHex = snapshot.rawStatusBytesHex,
                status = nextStatus,
                isPrimaryLeft = !snapshot.isFlipped,
                isLidOpen = snapshot.isLidOpen,
                leftBattery = snapshot.leftBattery,
                rightBattery = snapshot.rightBattery,
                caseBattery = snapshot.caseBattery,
                leftPlacement = snapshot.leftPlacement,
                rightPlacement = snapshot.rightPlacement,
            ),
        )
    }

    private fun reduceAapEvent(
        current: PodsTelemetry,
        prefs: PodsPreferences,
        event: AapEvent,
    ): SessionTransition = when (event) {
        AapEvent.HandshakeAck -> SessionTransition(
            telemetry = current,
            effects = listOf(
                SessionEffect.SendAapPacket(AapPackets.enableFeatures(), "Enable Features"),
                SessionEffect.SendAapPacket(AapPackets.requestNotifications(), "Request Notifications"),
                SessionEffect.SendAapPacket(AapPackets.setAllowOff(true), "Allow Off Mode"),
                SessionEffect.SendAapPacket(
                    AapPackets.setOneBudAnc(prefs.oneBudAncEnabled),
                    "Sync One-Bud ANC (${prefs.oneBudAncEnabled})",
                ),
            ),
        )

        is AapEvent.BatteryUpdate -> SessionTransition(
            current.copy(
                leftBattery = event.left ?: current.leftBattery,
                rightBattery = event.right ?: current.rightBattery,
                caseBattery = event.case ?: current.caseBattery,
            ),
        )

        is AapEvent.PrimaryPodUpdate -> SessionTransition(
            current.copy(isPrimaryLeft = event.isLeftPrimary),
        )

        is AapEvent.EarDetectionUpdate -> {
            val left = if (current.isPrimaryLeft) event.primary else event.secondary
            val right = if (current.isPrimaryLeft) event.secondary else event.primary
            SessionTransition(
                current.copy(
                    leftPlacement = left,
                    rightPlacement = right,
                ),
            )
        }

        is AapEvent.ControlSettingUpdate.Mode -> SessionTransition(
            current.copy(listeningMode = event.listeningMode),
        )

        is AapEvent.ControlSettingUpdate.MicModeUpdate -> SessionTransition(
            current.copy(micMode = event.micMode),
        )

        is AapEvent.ControlSettingUpdate.PressSpeedUpdate -> SessionTransition(
            current.copy(pressSpeed = event.pressSpeed),
        )

        is AapEvent.ControlSettingUpdate.HoldDurationUpdate -> SessionTransition(
            current.copy(holdDuration = event.holdDuration),
        )

        is AapEvent.ControlSettingUpdate.PressHoldModesUpdate -> SessionTransition(
            current.copy(pressHoldModes = event.modes),
        )

        is AapEvent.ControlSettingUpdate.OneBudAnc -> SessionTransition(
            current.copy(oneBudAncEnabled = event.enabled),
        )

        is AapEvent.ControlSettingUpdate.ToneVolumeUpdate -> SessionTransition(
            current.copy(toneVolume = event.level),
        )

        is AapEvent.ControlSettingUpdate.CallControlsUpdate -> SessionTransition(
            current.copy(
                muteCallAction = event.muteAction,
                endCallAction = event.endAction,
            ),
        )

        is AapEvent.ControlSettingUpdate.SwipeVolumeUpdate -> SessionTransition(
            current.copy(swipeVolumeEnabled = event.enabled),
        )

        is AapEvent.ControlSettingUpdate.PersonalizedVolume -> SessionTransition(
            current.copy(personalizedVolumeEnabled = event.enabled),
        )

        is AapEvent.ControlSettingUpdate.ConversationAwareness -> SessionTransition(
            current.copy(conversationAwarenessEnabled = event.enabled),
        )

        is AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel -> SessionTransition(
            current.copy(adaptiveNoiseLevel = event.level),
        )

        is AapEvent.ControlSettingUpdate.CaseSoundsUpdate -> SessionTransition(
            current.copy(caseSoundsEnabled = event.enabled),
        )

        is AapEvent.ControlSettingUpdate.LoudSoundReduction -> SessionTransition(
            current.copy(loudSoundReductionEnabled = event.enabled),
        )

        is AapEvent.MetadataUpdate -> SessionTransition(
            current.copy(
                metadataStrings = if (event.strings.isNotEmpty()) event.strings else current.metadataStrings,
            ),
        )

        is AapEvent.RawUnknown -> SessionTransition(current)
    }

    private fun clearIfAap(reading: BatteryReading): BatteryReading =
        if (reading.source == TelemetrySource.AAP_EXACT) BatteryReading() else reading
}
