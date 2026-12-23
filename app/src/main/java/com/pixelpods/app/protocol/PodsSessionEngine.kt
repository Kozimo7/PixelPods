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

    private data class ResolvedPlacements(
        val leftPlacement: EarPlacement,
        val rightPlacement: EarPlacement,
        val effectivePrimaryLeft: Boolean,
        val inferredIsPrimaryLeft: Boolean,
        val leftBattery: BatteryReading,
        val rightBattery: BatteryReading,
        val hasLrMismatchHint: Boolean,
    )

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

        is SessionInput.TransportDisconnected -> {
            val nextLeftPlacement = retainPlacementOnDisconnect(current.leftPlacement)
            val nextRightPlacement = retainPlacementOnDisconnect(current.rightPlacement)
            val nextLidState = when {
                current.status == ConnectionStatus.BLE_NEARBY -> current.lidState
                current.lidState == CaseLidState.OPEN &&
                    (nextLeftPlacement == EarPlacement.IN_CASE || nextRightPlacement == EarPlacement.IN_CASE) ->
                    CaseLidState.CLOSED
                current.lidState == CaseLidState.CLOSED || current.lidState == CaseLidState.NOT_IN_CASE ->
                    current.lidState
                else -> CaseLidState.UNKNOWN
            }
            SessionTransition(
                telemetry = current.copy(
                    status = if (input.error != null) ConnectionStatus.ERROR else ConnectionStatus.DISCONNECTED,
                    l2capStrategy = null,
                    lastError = input.error,
                    leftBattery = cacheReadingOnDisconnect(current.leftBattery),
                    rightBattery = cacheReadingOnDisconnect(current.rightBattery),
                    caseBattery = cacheReadingOnDisconnect(current.caseBattery),
                    leftPlacement = nextLeftPlacement,
                    rightPlacement = nextRightPlacement,
                    aapCaseInContact = false,
                    hasAuthoritativePrimaryPod = false,
                    rawPrimaryPlacement = null,
                    rawSecondaryPlacement = null,
                    hasLrMismatchHint = false,
                    lidState = nextLidState,
                ),
            )
        }

        is SessionInput.CommandWriteFailed -> SessionTransition(
            telemetry = current.copy(lastError = "Command failed: ${input.description}"),
        )

        is SessionInput.BleSnapshot -> reduceBleSnapshot(
            current = current,
            prefs = prefs,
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

    /**
     * Immediately rebinds live Left/Right battery & placement telemetry when the user toggles
     * [PodsPreferences.swapLeftRightTelemetry] without waiting for the next AAP frame.
     */
    fun rebindLeftRightTelemetry(
        current: PodsTelemetry,
        wasSwapped: Boolean,
        nowSwapped: Boolean,
    ): PodsTelemetry {
        if (wasSwapped == nowSwapped) return current
        val swappedLeftBattery = current.rightBattery
        val swappedRightBattery = current.leftBattery
        val rawPrimary = current.rawPrimaryPlacement
        val rawSecondary = current.rawSecondaryPlacement
        if (rawPrimary != null && rawSecondary != null) {
            val resolved = resolvePlacements(
                rawPrimary = rawPrimary,
                rawSecondary = rawSecondary,
                isPrimaryLeft = current.isPrimaryLeft,
                leftBattery = swappedLeftBattery,
                rightBattery = swappedRightBattery,
                lidState = current.lidState,
                hasAuthoritativePrimary = current.hasAuthoritativePrimaryPod,
                swapLr = nowSwapped,
            )
            return current.copy(
                isPrimaryLeft = resolved.inferredIsPrimaryLeft,
                leftBattery = resolved.leftBattery,
                rightBattery = resolved.rightBattery,
                leftPlacement = resolved.leftPlacement,
                rightPlacement = resolved.rightPlacement,
                hasLrMismatchHint = resolved.hasLrMismatchHint,
            )
        }
        return current.copy(
            leftBattery = swappedLeftBattery,
            rightBattery = swappedRightBattery,
            leftPlacement = current.rightPlacement,
            rightPlacement = current.leftPlacement,
            hasLrMismatchHint = false,
        )
    }

    private fun reduceBleSnapshot(
        current: PodsTelemetry,
        prefs: PodsPreferences,
        snapshot: BleContinuitySnapshot,
        rssi: Int,
        isOwnerVerified: Boolean,
    ): SessionTransition {
        // Ignore distant unverified commuter devices when not actively connected to AAP.
        if (!isOwnerVerified && !current.isAapConnected && rssi != 0 && rssi < MIN_BLE_RSSI_DBM) {
            return SessionTransition(current)
        }

        // While AAP is connected, keep live AAP bud telemetry & ear placement authoritative,
        // while merging trusted BLE lid state, model discovery, pre-0x08 orientation, and case battery updates.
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

            val bleOrientedPrimaryLeft = if (current.hasAuthoritativePrimaryPod) {
                current.isPrimaryLeft
            } else {
                !snapshot.isFlipped
            }

            val rawPrimary = current.rawPrimaryPlacement
            val rawSecondary = current.rawSecondaryPlacement
            val preResolved = if (rawPrimary != null && rawSecondary != null) {
                resolvePlacements(
                    rawPrimary = rawPrimary,
                    rawSecondary = rawSecondary,
                    isPrimaryLeft = bleOrientedPrimaryLeft,
                    leftBattery = current.leftBattery,
                    rightBattery = current.rightBattery,
                    lidState = current.lidState,
                    hasAuthoritativePrimary = current.hasAuthoritativePrimaryPod,
                    swapLr = prefs.swapLeftRightTelemetry,
                )
            } else {
                null
            }

            val nextLidState = mergeConnectedLidState(
                current = current.lidState,
                snapshot = snapshot,
                leftPlacement = preResolved?.leftPlacement ?: current.leftPlacement,
                rightPlacement = preResolved?.rightPlacement ?: current.rightPlacement,
            )

            val finalResolved = if (rawPrimary != null && rawSecondary != null) {
                if (nextLidState == current.lidState && preResolved != null) {
                    preResolved
                } else {
                    resolvePlacements(
                        rawPrimary = rawPrimary,
                        rawSecondary = rawSecondary,
                        isPrimaryLeft = bleOrientedPrimaryLeft,
                        leftBattery = current.leftBattery,
                        rightBattery = current.rightBattery,
                        lidState = nextLidState,
                        hasAuthoritativePrimary = current.hasAuthoritativePrimaryPod,
                        swapLr = prefs.swapLeftRightTelemetry,
                    )
                }
            } else {
                null
            }

            val canAcceptBleCase = current.caseBattery.level == null ||
                !current.aapCaseInContact ||
                current.caseBattery.isCached
            val nextCaseBattery = if (
                snapshot.caseBattery.level != null &&
                canAcceptBleCase && (
                    current.caseBattery.level == null ||
                        current.caseBattery.isCached ||
                        snapshot.caseBattery.source == TelemetrySource.BLE_EXACT ||
                        (current.caseBattery.source != TelemetrySource.AAP_EXACT &&
                            current.caseBattery.source != TelemetrySource.BLE_EXACT)
                    )
            ) {
                snapshot.caseBattery.copy(isCached = false)
            } else {
                current.caseBattery
            }

            val lidOpenedEffects = if (
                current.lidState != CaseLidState.OPEN &&
                nextLidState == CaseLidState.OPEN &&
                prefs.caseSoundsEnabled != null
            ) {
                listOf(
                    SessionEffect.SendAapPacket(
                        AapPackets.setCaseSounds(prefs.caseSoundsEnabled),
                        "Sync Case Sounds (${prefs.caseSoundsEnabled})",
                    ),
                )
            } else {
                emptyList()
            }

            return SessionTransition(
                telemetry = current.copy(
                    model = nextModel,
                    detectedBleModelHex = snapshot.modelIdHex,
                    bleRawStatusBytesHex = snapshot.rawStatusBytesHex,
                    isOwnerBleVerified = isOwnerVerified || current.isOwnerBleVerified,
                    isPrimaryLeft = finalResolved?.inferredIsPrimaryLeft ?: bleOrientedPrimaryLeft,
                    leftPlacement = finalResolved?.leftPlacement ?: current.leftPlacement,
                    rightPlacement = finalResolved?.rightPlacement ?: current.rightPlacement,
                    leftBattery = finalResolved?.leftBattery ?: current.leftBattery,
                    rightBattery = finalResolved?.rightBattery ?: current.rightBattery,
                    hasLrMismatchHint = finalResolved?.hasLrMismatchHint ?: current.hasLrMismatchHint,
                    lidState = nextLidState,
                    caseBattery = nextCaseBattery,
                ),
                effects = lidOpenedEffects,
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

        val leftBattery = if (prefs.swapLeftRightTelemetry) snapshot.rightBattery else snapshot.leftBattery
        val rightBattery = if (prefs.swapLeftRightTelemetry) snapshot.leftBattery else snapshot.rightBattery
        val leftPlacement = if (prefs.swapLeftRightTelemetry) snapshot.rightPlacement else snapshot.leftPlacement
        val rightPlacement = if (prefs.swapLeftRightTelemetry) snapshot.leftPlacement else snapshot.rightPlacement

        return SessionTransition(
            current.copy(
                model = snapshot.model,
                detectedBleModelHex = snapshot.modelIdHex,
                bleRawStatusBytesHex = snapshot.rawStatusBytesHex,
                isOwnerBleVerified = isOwnerVerified || current.isOwnerBleVerified,
                status = nextStatus,
                isPrimaryLeft = !snapshot.isFlipped,
                lidState = nextLidState,
                leftBattery = leftBattery,
                rightBattery = rightBattery,
                caseBattery = nextCaseBattery,
                leftPlacement = leftPlacement,
                rightPlacement = rightPlacement,
            ),
        )
    }

    private fun mergeConnectedLidState(
        current: CaseLidState,
        snapshot: BleContinuitySnapshot,
        leftPlacement: EarPlacement,
        rightPlacement: EarPlacement,
    ): CaseLidState {
        if (snapshot.lidState == CaseLidState.UNKNOWN) return current
        val anyBudInCaseOrDisconnected =
            isInCaseOrDisconnected(leftPlacement) || isInCaseOrDisconnected(rightPlacement)
        if (snapshot.lidState == CaseLidState.NOT_IN_CASE && anyBudInCaseOrDisconnected) {
            return current
        }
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
        val anyInCase = isInCaseOrDisconnected(current.leftPlacement) ||
            isInCaseOrDisconnected(current.rightPlacement)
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
                if (prefs.caseSoundsEnabled != null) {
                    add(
                        SessionEffect.SendAapPacket(
                            AapPackets.setCaseSounds(prefs.caseSoundsEnabled),
                            "Sync Case Sounds (${prefs.caseSoundsEnabled})",
                        ),
                    )
                }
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

        is AapEvent.BatteryUpdate -> {
            val incomingLeft = if (prefs.swapLeftRightTelemetry) event.right else event.left
            val incomingRight = if (prefs.swapLeftRightTelemetry) event.left else event.right
            val mergedLeft = mergeAapBudBattery(current.leftBattery, incomingLeft)
            val mergedRight = mergeAapBudBattery(current.rightBattery, incomingRight)
            val mergedCase = mergeAapCaseBattery(current.caseBattery, event.case)
            val nextAapCaseInContact = if (event.case != null) {
                event.case.level != null
            } else {
                current.aapCaseInContact
            }

            val anyBudInCaseOrDisconnected =
                isInCaseOrDisconnected(current.leftPlacement) ||
                    isInCaseOrDisconnected(current.rightPlacement) ||
                    isInCaseOrDisconnected(current.rawPrimaryPlacement) ||
                    isInCaseOrDisconnected(current.rawSecondaryPlacement)
            val nextLidState = if (
                event.case != null &&
                event.case.level == null &&
                current.lidState == CaseLidState.OPEN &&
                anyBudInCaseOrDisconnected
            ) {
                CaseLidState.CLOSED
            } else {
                current.lidState
            }

            val rawPrimary = current.rawPrimaryPlacement
            val rawSecondary = current.rawSecondaryPlacement
            if (rawPrimary != null && rawSecondary != null) {
                val resolved = resolvePlacements(
                    rawPrimary = rawPrimary,
                    rawSecondary = rawSecondary,
                    isPrimaryLeft = current.isPrimaryLeft,
                    leftBattery = mergedLeft,
                    rightBattery = mergedRight,
                    lidState = nextLidState,
                    hasAuthoritativePrimary = current.hasAuthoritativePrimaryPod,
                    swapLr = prefs.swapLeftRightTelemetry,
                )
                SessionTransition(
                    current.copy(
                        isPrimaryLeft = resolved.inferredIsPrimaryLeft,
                        leftBattery = resolved.leftBattery,
                        rightBattery = resolved.rightBattery,
                        caseBattery = mergedCase,
                        aapCaseInContact = nextAapCaseInContact,
                        leftPlacement = resolved.leftPlacement,
                        rightPlacement = resolved.rightPlacement,
                        hasLrMismatchHint = resolved.hasLrMismatchHint,
                        lidState = nextLidState,
                    ),
                )
            } else {
                SessionTransition(
                    current.copy(
                        leftBattery = mergedLeft,
                        rightBattery = mergedRight,
                        caseBattery = mergedCase,
                        aapCaseInContact = nextAapCaseInContact,
                        leftPlacement = inferPreEarPlacement(current.leftPlacement, incomingLeft, mergedLeft),
                        rightPlacement = inferPreEarPlacement(current.rightPlacement, incomingRight, mergedRight),
                        lidState = nextLidState,
                    ),
                )
            }
        }

        is AapEvent.PrimaryPodUpdate -> {
            val rawPrimary = current.rawPrimaryPlacement
            val rawSecondary = current.rawSecondaryPlacement
            if (rawPrimary != null && rawSecondary != null) {
                val resolved = resolvePlacements(
                    rawPrimary = rawPrimary,
                    rawSecondary = rawSecondary,
                    isPrimaryLeft = event.isLeftPrimary,
                    leftBattery = current.leftBattery,
                    rightBattery = current.rightBattery,
                    lidState = current.lidState,
                    hasAuthoritativePrimary = true,
                    swapLr = prefs.swapLeftRightTelemetry,
                )
                val bothOutOfCase = isOutOfCase(resolved.leftPlacement) && isOutOfCase(resolved.rightPlacement)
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
                        isPrimaryLeft = event.isLeftPrimary,
                        hasAuthoritativePrimaryPod = true,
                        leftPlacement = resolved.leftPlacement,
                        rightPlacement = resolved.rightPlacement,
                        leftBattery = resolved.leftBattery,
                        rightBattery = resolved.rightBattery,
                        hasLrMismatchHint = resolved.hasLrMismatchHint,
                        lidState = nextLidState,
                    ),
                )
            } else {
                SessionTransition(
                    current.copy(
                        isPrimaryLeft = event.isLeftPrimary,
                        hasAuthoritativePrimaryPod = true,
                    ),
                )
            }
        }

        is AapEvent.EarDetectionUpdate -> {
            val preResolved = resolvePlacements(
                rawPrimary = event.primary,
                rawSecondary = event.secondary,
                isPrimaryLeft = current.isPrimaryLeft,
                leftBattery = current.leftBattery,
                rightBattery = current.rightBattery,
                lidState = current.lidState,
                hasAuthoritativePrimary = current.hasAuthoritativePrimaryPod,
                swapLr = prefs.swapLeftRightTelemetry,
            )

            val effPrimaryLeft = preResolved.effectivePrimaryLeft
            val rawMappedLeft = if (effPrimaryLeft) event.primary else event.secondary
            val rawMappedRight = if (effPrimaryLeft) event.secondary else event.primary
            val prevRawLeft = if (current.rawPrimaryPlacement != null && current.rawSecondaryPlacement != null) {
                if (effPrimaryLeft) current.rawPrimaryPlacement else current.rawSecondaryPlacement
            } else {
                null
            }
            val prevRawRight = if (current.rawPrimaryPlacement != null && current.rawSecondaryPlacement != null) {
                if (effPrimaryLeft) current.rawSecondaryPlacement else current.rawPrimaryPlacement
            } else {
                null
            }
            val prevLeftWasInCase = current.leftPlacement == EarPlacement.IN_CASE &&
                prevRawLeft != EarPlacement.DISCONNECTED
            val prevRightWasInCase = current.rightPlacement == EarPlacement.IN_CASE &&
                prevRawRight != EarPlacement.DISCONNECTED
            val inCaseToDisconnected =
                (prevLeftWasInCase && rawMappedLeft == EarPlacement.DISCONNECTED) ||
                    (prevRightWasInCase && rawMappedRight == EarPlacement.DISCONNECTED)

            val bothOutOfCase = isOutOfCase(preResolved.leftPlacement) && isOutOfCase(preResolved.rightPlacement)
            val nextLidState = when {
                inCaseToDisconnected && current.lidState == CaseLidState.OPEN -> CaseLidState.CLOSED
                bothOutOfCase &&
                    (current.lidState == CaseLidState.CLOSED || current.lidState == CaseLidState.UNKNOWN) ->
                    CaseLidState.NOT_IN_CASE
                else -> current.lidState
            }

            val resolved = if (nextLidState == current.lidState) {
                preResolved
            } else {
                resolvePlacements(
                    rawPrimary = event.primary,
                    rawSecondary = event.secondary,
                    isPrimaryLeft = current.isPrimaryLeft,
                    leftBattery = current.leftBattery,
                    rightBattery = current.rightBattery,
                    lidState = nextLidState,
                    hasAuthoritativePrimary = current.hasAuthoritativePrimaryPod,
                    swapLr = prefs.swapLeftRightTelemetry,
                )
            }

            SessionTransition(
                current.copy(
                    isPrimaryLeft = resolved.inferredIsPrimaryLeft,
                    rawPrimaryPlacement = event.primary,
                    rawSecondaryPlacement = event.secondary,
                    leftPlacement = resolved.leftPlacement,
                    rightPlacement = resolved.rightPlacement,
                    leftBattery = resolved.leftBattery,
                    rightBattery = resolved.rightBattery,
                    hasLrMismatchHint = resolved.hasLrMismatchHint,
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
            current.copy(caseSoundsEnabled = event.enabled, caseSoundsKnown = true),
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

        is AapEvent.CustomEqUpdate -> SessionTransition(
            current.copy(
                hardwareEqEnabled = event.enabled,
                hardwareEqLow = event.low.coerceIn(0, 100),
                hardwareEqMid = event.mid.coerceIn(0, 100),
                hardwareEqHigh = event.high.coerceIn(0, 100),
            ),
        )

        is AapEvent.RawUnknown -> SessionTransition(current)
    }

    private fun resolvePlacements(
        rawPrimary: EarPlacement,
        rawSecondary: EarPlacement,
        isPrimaryLeft: Boolean,
        leftBattery: BatteryReading,
        rightBattery: BatteryReading,
        lidState: CaseLidState,
        hasAuthoritativePrimary: Boolean,
        swapLr: Boolean,
    ): ResolvedPlacements {
        var effectivePrimaryLeft = if (swapLr) !isPrimaryLeft else isPrimaryLeft

        if (!hasAuthoritativePrimary) {
            val tentativeLeft = if (effectivePrimaryLeft) rawPrimary else rawSecondary
            val tentativeRight = if (effectivePrimaryLeft) rawSecondary else rawPrimary
            val leftInEarRightCase = tentativeLeft == EarPlacement.IN_EAR &&
                isInCaseOrDisconnected(tentativeRight) &&
                leftBattery.isCharging &&
                !rightBattery.isCharging
            val rightInEarLeftCase = tentativeRight == EarPlacement.IN_EAR &&
                isInCaseOrDisconnected(tentativeLeft) &&
                rightBattery.isCharging &&
                !leftBattery.isCharging
            if (leftInEarRightCase || rightInEarLeftCase) {
                effectivePrimaryLeft = !effectivePrimaryLeft
            }
        }

        val mappedLeft = if (effectivePrimaryLeft) rawPrimary else rawSecondary
        val mappedRight = if (effectivePrimaryLeft) rawSecondary else rawPrimary

        val refinedLeft = refineDisconnectedPlacement(mappedLeft, leftBattery, lidState)
        val refinedRight = refineDisconnectedPlacement(mappedRight, rightBattery, lidState)

        val cleanedLeftBattery = if (
            refinedLeft == EarPlacement.IN_EAR &&
            leftBattery.source != TelemetrySource.AAP_EXACT &&
            leftBattery.isCharging
        ) {
            leftBattery.copy(isCharging = false)
        } else {
            leftBattery
        }
        val cleanedRightBattery = if (
            refinedRight == EarPlacement.IN_EAR &&
            rightBattery.source != TelemetrySource.AAP_EXACT &&
            rightBattery.isCharging
        ) {
            rightBattery.copy(isCharging = false)
        } else {
            rightBattery
        }

        val hasLrMismatchHint = hasAuthoritativePrimary && (
            (refinedLeft == EarPlacement.IN_EAR &&
                cleanedLeftBattery.source == TelemetrySource.AAP_EXACT &&
                cleanedLeftBattery.isCharging) ||
                (refinedRight == EarPlacement.IN_EAR &&
                    cleanedRightBattery.source == TelemetrySource.AAP_EXACT &&
                    cleanedRightBattery.isCharging)
            )

        val inferredIsPrimaryLeft = if (hasAuthoritativePrimary) {
            isPrimaryLeft
        } else if (swapLr) {
            !effectivePrimaryLeft
        } else {
            effectivePrimaryLeft
        }

        return ResolvedPlacements(
            leftPlacement = refinedLeft,
            rightPlacement = refinedRight,
            effectivePrimaryLeft = effectivePrimaryLeft,
            inferredIsPrimaryLeft = inferredIsPrimaryLeft,
            leftBattery = cleanedLeftBattery,
            rightBattery = cleanedRightBattery,
            hasLrMismatchHint = hasLrMismatchHint,
        )
    }

    private fun refineDisconnectedPlacement(
        raw: EarPlacement,
        battery: BatteryReading,
        lidState: CaseLidState,
    ): EarPlacement = if (
        raw == EarPlacement.DISCONNECTED &&
        (battery.isCharging || lidState == CaseLidState.OPEN || lidState == CaseLidState.CLOSED)
    ) {
        EarPlacement.IN_CASE
    } else {
        raw
    }

    private fun mergeAapBudBattery(
        current: BatteryReading,
        incoming: BatteryReading?,
    ): BatteryReading = when {
        incoming == null -> current
        incoming.level != null -> incoming
        current.source != TelemetrySource.AAP_EXACT && current.isCharging -> current.copy(isCharging = false)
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

    private fun isInCaseOrDisconnected(placement: EarPlacement?): Boolean =
        placement == EarPlacement.IN_CASE || placement == EarPlacement.DISCONNECTED

    private fun inferPreEarPlacement(
        current: EarPlacement,
        incoming: BatteryReading?,
        merged: BatteryReading,
    ): EarPlacement = when {
        merged.isCharging && !merged.isCached -> EarPlacement.IN_CASE
        incoming != null && incoming.level == null && current == EarPlacement.UNKNOWN -> EarPlacement.DISCONNECTED
        else -> current
    }

    private fun retainPlacementOnDisconnect(placement: EarPlacement): EarPlacement = when (placement) {
        EarPlacement.IN_CASE -> EarPlacement.IN_CASE
        EarPlacement.IN_EAR, EarPlacement.OUT_OF_EAR, EarPlacement.DISCONNECTED -> EarPlacement.DISCONNECTED
        EarPlacement.UNKNOWN -> EarPlacement.UNKNOWN
    }

    private fun cacheReadingOnDisconnect(reading: BatteryReading): BatteryReading =
        if (reading.clampedLevel != null) {
            reading.copy(isCharging = false, isCached = true)
        } else {
            BatteryReading()
        }
}
