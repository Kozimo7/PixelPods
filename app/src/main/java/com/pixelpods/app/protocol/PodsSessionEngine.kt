package com.pixelpods.app.protocol

import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.CaseLidState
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
    data class BleSnapshot(
        val snapshot: BleContinuitySnapshot,
        val rssi: Int,
        val isOwnerVerified: Boolean = false,
    ) : SessionInput
    data object BleLidTimedOut : SessionInput
    data class ProximityKeysLoaded(val hasKeys: Boolean) : SessionInput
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
                lidState = if (current.status == ConnectionStatus.BLE_NEARBY) {
                    current.lidState
                } else {
                    CaseLidState.UNKNOWN
                },
            ),
        )

        is SessionInput.CommandWriteFailed -> SessionTransition(
            telemetry = current.copy(lastError = "Command failed: ${input.description}"),
        )

        is SessionInput.BleSnapshot -> reduceBleSnapshot(
            current = current,
            snapshot = input.snapshot,
            rssi = input.rssi,
            isOwnerVerified = input.isOwnerVerified,
        )

        SessionInput.BleLidTimedOut -> reduceBleLidTimedOut(current)

        is SessionInput.ProximityKeysLoaded -> SessionTransition(
            telemetry = current.copy(hasProximityKeys = input.hasKeys),
        )

        is SessionInput.InboundAapEvent -> reduceAapEvent(current, prefs, input.event)
    }

    private fun reduceBleSnapshot(
        current: PodsTelemetry,
        snapshot: BleContinuitySnapshot,
        rssi: Int,
        isOwnerVerified: Boolean,
    ): SessionTransition {
        // Ignore distant unverified commuter devices when not actively connected to AAP.
        if (!isOwnerVerified && !current.isAapConnected && rssi != 0 && rssi < MIN_BLE_RSSI_DBM) {
            return SessionTransition(current)
        }

        // While AAP is connected, keep live AAP bud telemetry & ear placement authoritative,
        // while merging trusted BLE lid state, model discovery, and case battery updates.
        if (current.isAapConnected) {
            val modelConfirmedByMetadata = HeadphoneModel.fromMetadataStrings(current.metadataStrings) != null
            val modelUnconfirmed = current.detectedBleModelHex == null && !modelConfirmedByMetadata
            val rssiOk = rssi == 0 || rssi >= MIN_BLE_RSSI_DBM
            val matchesModel = current.model == HeadphoneModel.UNKNOWN ||
                modelUnconfirmed ||
                current.model == snapshot.model
            val accepted = isOwnerVerified || (rssiOk && matchesModel)
            if (!accepted) {
                return SessionTransition(current)
            }

            val nextModel = if (
                current.detectedBleModelHex == null &&
                current.metadataStrings.isEmpty() &&
                snapshot.model != HeadphoneModel.UNKNOWN
            ) {
                snapshot.model
            } else {
                current.model
            }

            val nextLidState = mergeConnectedLidState(current.lidState, snapshot)
            val nextCaseBattery = if (
                snapshot.caseBattery.level != null && (
                    current.caseBattery.level == null ||
                        snapshot.caseBattery.source == TelemetrySource.BLE_EXACT ||
                        (current.caseBattery.source != TelemetrySource.AAP_EXACT &&
                            current.caseBattery.source != TelemetrySource.BLE_EXACT)
                    )
            ) {
                snapshot.caseBattery
            } else {
                current.caseBattery
            }

            return SessionTransition(
                current.copy(
                    model = nextModel,
                    detectedBleModelHex = snapshot.modelIdHex,
                    bleRawStatusBytesHex = snapshot.rawStatusBytesHex,
                    isOwnerBleVerified = isOwnerVerified || current.isOwnerBleVerified,
                    lidState = nextLidState,
                    caseBattery = nextCaseBattery,
                ),
            )
        }

        val nextStatus = if (current.status == ConnectionStatus.DISCONNECTED) {
            ConnectionStatus.BLE_NEARBY
        } else {
            current.status
        }
        val sameDevice = isOwnerVerified ||
            current.detectedBleModelHex == null ||
            current.model == snapshot.model
        val nextCaseBattery = when {
            snapshot.caseBattery.level != null -> snapshot.caseBattery
            sameDevice && current.caseBattery.level != null -> current.caseBattery.copy(isCharging = false)
            else -> snapshot.caseBattery
        }
        val nextLidState = if (snapshot.lidState == CaseLidState.UNKNOWN) {
            current.lidState
        } else {
            snapshot.lidState
        }

        return SessionTransition(
            current.copy(
                model = snapshot.model,
                detectedBleModelHex = snapshot.modelIdHex,
                bleRawStatusBytesHex = snapshot.rawStatusBytesHex,
                isOwnerBleVerified = isOwnerVerified || current.isOwnerBleVerified,
                status = nextStatus,
                isPrimaryLeft = !snapshot.isFlipped,
                lidState = nextLidState,
                leftBattery = snapshot.leftBattery,
                rightBattery = snapshot.rightBattery,
                caseBattery = nextCaseBattery,
                leftPlacement = snapshot.leftPlacement,
                rightPlacement = snapshot.rightPlacement,
            ),
        )
    }

    private fun mergeConnectedLidState(
        current: CaseLidState,
        snapshot: BleContinuitySnapshot,
    ): CaseLidState {
        if (snapshot.lidState == CaseLidState.UNKNOWN) return current
        if (current == CaseLidState.NOT_IN_CASE &&
            snapshot.lidState != CaseLidState.OPEN &&
            !snapshot.hasCaseContext
        ) {
            return current
        }
        return snapshot.lidState
    }

    private fun reduceBleLidTimedOut(current: PodsTelemetry): SessionTransition {
        if (current.lidState != CaseLidState.OPEN) return SessionTransition(current)
        val anyInCase = current.leftPlacement == EarPlacement.IN_CASE ||
            current.rightPlacement == EarPlacement.IN_CASE
        val bothOutOfCase = isOutOfCase(current.leftPlacement) && isOutOfCase(current.rightPlacement)
        val nextLidState = when {
            anyInCase -> CaseLidState.CLOSED
            bothOutOfCase -> CaseLidState.NOT_IN_CASE
            else -> CaseLidState.UNKNOWN
        }
        return SessionTransition(current.copy(lidState = nextLidState))
    }

    private fun reduceAapEvent(
        current: PodsTelemetry,
        prefs: PodsPreferences,
        event: AapEvent,
    ): SessionTransition = when (event) {
        AapEvent.HandshakeAck -> {
            val effects = buildList {
                add(SessionEffect.SendAapPacket(AapPackets.enableFeatures(), "Enable Features"))
                add(SessionEffect.SendAapPacket(AapPackets.requestNotifications(), "Request Notifications"))
                add(SessionEffect.SendAapPacket(AapPackets.setAllowOff(true), "Allow Off Mode"))
                add(
                    SessionEffect.SendAapPacket(
                        AapPackets.setOneBudAnc(prefs.oneBudAncEnabled),
                        "Sync One-Bud ANC (${prefs.oneBudAncEnabled})",
                    ),
                )
                if (!current.hasProximityKeys) {
                    add(
                        SessionEffect.SendAapPacket(
                            AapPackets.requestProximityKeys(),
                            "Request Proximity Keys",
                        ),
                    )
                }
            }
            SessionTransition(telemetry = current, effects = effects)
        }

        is AapEvent.BatteryUpdate -> SessionTransition(
            current.copy(
                leftBattery = mergeAapBudBattery(current.leftBattery, event.left),
                rightBattery = mergeAapBudBattery(current.rightBattery, event.right),
                caseBattery = mergeAapCaseBattery(current.caseBattery, event.case),
            ),
        )

        is AapEvent.PrimaryPodUpdate -> SessionTransition(
            current.copy(isPrimaryLeft = event.isLeftPrimary),
        )

        is AapEvent.EarDetectionUpdate -> {
            val left = if (current.isPrimaryLeft) event.primary else event.secondary
            val right = if (current.isPrimaryLeft) event.secondary else event.primary
            val bothOutOfCase = isOutOfCase(left) && isOutOfCase(right)
            val nextLidState = if (
                bothOutOfCase &&
                (current.lidState == CaseLidState.CLOSED || current.lidState == CaseLidState.UNKNOWN)
            ) {
                CaseLidState.NOT_IN_CASE
            } else {
                current.lidState
            }
            SessionTransition(
                current.copy(
                    leftPlacement = left,
                    rightPlacement = right,
                    lidState = nextLidState,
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

        is AapEvent.ControlSettingUpdate.AllowOffUpdate -> SessionTransition(current)

        is AapEvent.MetadataUpdate -> {
            val resolvedModel = HeadphoneModel.fromMetadataStrings(event.strings)
            SessionTransition(
                current.copy(
                    model = resolvedModel ?: current.model,
                    metadataStrings = if (event.strings.isNotEmpty()) event.strings else current.metadataStrings,
                ),
            )
        }

        is AapEvent.ProximityKeysUpdate -> SessionTransition(
            current.copy(
                hasProximityKeys = (event.irk != null || event.encKey != null) || current.hasProximityKeys,
            ),
        )

        is AapEvent.RawUnknown -> SessionTransition(current)
    }

    private fun mergeAapBudBattery(
        current: BatteryReading,
        incoming: BatteryReading?,
    ): BatteryReading = when {
        incoming == null -> current
        incoming.level != null -> incoming
        else -> current
    }

    private fun mergeAapCaseBattery(
        current: BatteryReading,
        incoming: BatteryReading?,
    ): BatteryReading = when {
        incoming == null -> current
        incoming.level != null -> incoming
        current.level != null -> current.copy(isCharging = false)
        else -> current
    }

    private fun isOutOfCase(placement: EarPlacement): Boolean =
        placement == EarPlacement.IN_EAR || placement == EarPlacement.OUT_OF_EAR

    private fun clearIfAap(reading: BatteryReading): BatteryReading =
        if (reading.source == TelemetrySource.AAP_EXACT) BatteryReading() else reading
}
