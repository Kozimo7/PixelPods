package com.pixelpods.app.protocol

import com.pixelpods.app.model.AutoResumeGrace
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.PodsPreferences

data class EarAutomationState(
    val lastInEarCount: Int? = null,
    val pausedByPixelPodsAtMs: Long? = null,
    val lastTransitionAtMs: Long = Long.MIN_VALUE,
)

data class LidAutomationState(
    val lastLidOpen: Boolean? = null,
    val lastAutoConnectAtMs: Long = Long.MIN_VALUE,
    val lastPopupAtMs: Long = Long.MIN_VALUE,
)

sealed interface AutomationEffect {
    data object PauseMedia : AutomationEffect
    data object ResumeMedia : AutomationEffect
    data class AutoConnectAudio(val address: String) : AutomationEffect
}

data class EarAutomationResult(
    val state: EarAutomationState,
    val effect: AutomationEffect? = null,
)

data class LidAutomationResult(
    val state: LidAutomationState,
    val effect: AutomationEffect.AutoConnectAudio? = null,
    val showPopup: Boolean = false,
)

/**
 * Deterministic, pure-Kotlin automation rules for in-ear auto-pause/resume (with configurable
 * grace window), BLE lid-open auto-connect, and case-open popup triggers.
 */
object AutomationEngine {
    const val EAR_DEBOUNCE_MS = 350L
    const val LID_AUTOCONNECT_COOLDOWN_MS = 10_000L
    const val LID_POPUP_COOLDOWN_MS = 10_000L

    fun onEarPlacementChanged(
        state: EarAutomationState,
        left: EarPlacement,
        right: EarPlacement,
        prefs: PodsPreferences,
        isMusicActive: Boolean,
        isInCall: Boolean,
        nowMs: Long,
    ): EarAutomationResult {
        if (left == EarPlacement.UNKNOWN && right == EarPlacement.UNKNOWN) {
            return EarAutomationResult(state)
        }

        val inEarCount = (if (left == EarPlacement.IN_EAR) 1 else 0) +
            (if (right == EarPlacement.IN_EAR) 1 else 0)

        // If user manually hit Play while PixelPods had paused, drop our ownership.
        val baseState = if (isMusicActive && state.pausedByPixelPodsAtMs != null) {
            state.copy(pausedByPixelPodsAtMs = null)
        } else {
            state
        }

        val previousCount = baseState.lastInEarCount
        if (previousCount == null) {
            return EarAutomationResult(
                state = baseState.copy(lastInEarCount = inEarCount, lastTransitionAtMs = nowMs),
            )
        }
        if (inEarCount == previousCount) {
            return EarAutomationResult(baseState)
        }
        if (baseState.lastTransitionAtMs != Long.MIN_VALUE &&
            (nowMs - baseState.lastTransitionAtMs) < EAR_DEBOUNCE_MS
        ) {
            return EarAutomationResult(baseState)
        }

        if (!prefs.autoPauseEnabled || isInCall) {
            return EarAutomationResult(
                state = baseState.copy(lastInEarCount = inEarCount, lastTransitionAtMs = nowMs),
            )
        }

        // Bud removed -> pause if media is currently playing.
        if (inEarCount < previousCount) {
            val shouldPause = isMusicActive
            return EarAutomationResult(
                state = baseState.copy(
                    lastInEarCount = inEarCount,
                    pausedByPixelPodsAtMs = if (shouldPause) nowMs else baseState.pausedByPixelPodsAtMs,
                    lastTransitionAtMs = nowMs,
                ),
                effect = if (shouldPause) AutomationEffect.PauseMedia else null,
            )
        }

        // Bud re-inserted -> resume only if PixelPods paused it and grace window has not expired.
        val pausedAt = baseState.pausedByPixelPodsAtMs
        val shouldResume = if (pausedAt != null && !isMusicActive) {
            when (prefs.autoResumeGrace) {
                AutoResumeGrace.OFF -> false
                AutoResumeGrace.ALWAYS -> true
                else -> (nowMs - pausedAt) <= prefs.autoResumeGrace.seconds * 1000L
            }
        } else {
            false
        }

        return EarAutomationResult(
            state = baseState.copy(
                lastInEarCount = inEarCount,
                pausedByPixelPodsAtMs = null,
                lastTransitionAtMs = nowMs,
            ),
            effect = if (shouldResume) AutomationEffect.ResumeMedia else null,
        )
    }

    fun onDisconnected(state: EarAutomationState): EarAutomationState =
        state.copy(lastInEarCount = null, pausedByPixelPodsAtMs = null, lastTransitionAtMs = Long.MIN_VALUE)

    fun onDisconnected(state: LidAutomationState): LidAutomationState =
        state.copy(lastLidOpen = null)

    fun onAclConnectedForPopup(
        state: LidAutomationState,
        prefs: PodsPreferences,
        nowMs: Long,
    ): LidAutomationResult {
        val popupCooldownOk = state.lastPopupAtMs == Long.MIN_VALUE ||
            (nowMs - state.lastPopupAtMs) >= LID_POPUP_COOLDOWN_MS
        val shouldShowPopup = prefs.caseOpenPopupEnabled && popupCooldownOk
        return LidAutomationResult(
            state = state.copy(
                lastPopupAtMs = if (shouldShowPopup) nowMs else state.lastPopupAtMs,
            ),
            effect = null,
            showPopup = shouldShowPopup,
        )
    }

    fun onBleLidState(
        state: LidAutomationState,
        lidState: CaseLidState,
        isOwnerMatch: Boolean = true,
        rssi: Int,
        isAapConnected: Boolean,
        prefs: PodsPreferences,
        nowMs: Long,
    ): LidAutomationResult {
        if (!isOwnerMatch || lidState == CaseLidState.UNKNOWN) {
            return LidAutomationResult(state = state)
        }

        val rssiOk = rssi == 0 || rssi >= PodsSessionEngine.MIN_BLE_RSSI_DBM
        if (!rssiOk) {
            return LidAutomationResult(state = state)
        }

        val isOpen = lidState == CaseLidState.OPEN
        val address = prefs.associatedAddress
        val risingEdge = (state.lastLidOpen == false || state.lastLidOpen == null) && isOpen
        val connectCooldownOk = state.lastAutoConnectAtMs == Long.MIN_VALUE ||
            (nowMs - state.lastAutoConnectAtMs) >= LID_AUTOCONNECT_COOLDOWN_MS
        val popupCooldownOk = state.lastPopupAtMs == Long.MIN_VALUE ||
            (nowMs - state.lastPopupAtMs) >= LID_POPUP_COOLDOWN_MS

        val shouldConnect = risingEdge &&
            prefs.autoConnectOnLidOpen &&
            !isAapConnected &&
            !address.isNullOrBlank() &&
            connectCooldownOk

        val shouldShowPopup = risingEdge &&
            prefs.caseOpenPopupEnabled &&
            popupCooldownOk

        return LidAutomationResult(
            state = state.copy(
                lastLidOpen = isOpen,
                lastAutoConnectAtMs = if (shouldConnect) nowMs else state.lastAutoConnectAtMs,
                lastPopupAtMs = if (shouldShowPopup) nowMs else state.lastPopupAtMs,
            ),
            effect = if (shouldConnect) AutomationEffect.AutoConnectAudio(address!!) else null,
            showPopup = shouldShowPopup,
        )
    }

    @Deprecated(
        message = "Use onBleLidState with CaseLidState and isOwnerMatch",
        replaceWith = ReplaceWith(
            "onBleLidState(state, if (isLidOpen) CaseLidState.OPEN else CaseLidState.CLOSED, true, rssi, isAapConnected, prefs, nowMs)",
        ),
    )
    fun onBleLidState(
        state: LidAutomationState,
        isLidOpen: Boolean,
        rssi: Int,
        isAapConnected: Boolean,
        prefs: PodsPreferences,
        nowMs: Long,
    ): LidAutomationResult = onBleLidState(
        state = state,
        lidState = if (isLidOpen) CaseLidState.OPEN else CaseLidState.CLOSED,
        isOwnerMatch = true,
        rssi = rssi,
        isAapConnected = isAapConnected,
        prefs = prefs,
        nowMs = nowMs,
    )
}
