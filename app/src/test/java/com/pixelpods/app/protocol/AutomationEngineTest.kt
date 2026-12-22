package com.pixelpods.app.protocol

import com.pixelpods.app.model.AutoResumeGrace
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.PodsPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutomationEngineTest {

    private val defaultPrefs = PodsPreferences(
        associatedAddress = "AA:BB:CC:DD:EE:FF",
        autoPauseEnabled = true,
        autoResumeGrace = AutoResumeGrace.SEC_60,
        autoConnectOnLidOpen = true,
    )

    @Test
    fun pausesOnOneBudRemovedAndResumesWithin60sGrace() {
        var s = EarAutomationState()

        // Initial 2 buds in ear -> establishes baseline without firing effect
        val r0 = AutomationEngine.onEarPlacementChanged(
            state = s,
            left = EarPlacement.IN_EAR,
            right = EarPlacement.IN_EAR,
            prefs = defaultPrefs,
            isMusicActive = true,
            isInCall = false,
            nowMs = 1_000L,
        )
        s = r0.state
        assertNull(r0.effect)

        // Remove 1 bud -> pauses media
        val r1 = AutomationEngine.onEarPlacementChanged(
            state = s,
            left = EarPlacement.OUT_OF_EAR,
            right = EarPlacement.IN_EAR,
            prefs = defaultPrefs,
            isMusicActive = true,
            isInCall = false,
            nowMs = 2_000L,
        )
        s = r1.state
        assertEquals(AutomationEffect.PauseMedia, r1.effect)

        // Remove 2nd bud -> already paused, must not double-pause
        val r2 = AutomationEngine.onEarPlacementChanged(
            state = s,
            left = EarPlacement.OUT_OF_EAR,
            right = EarPlacement.OUT_OF_EAR,
            prefs = defaultPrefs,
            isMusicActive = false,
            isInCall = false,
            nowMs = 3_000L,
        )
        s = r2.state
        assertNull(r2.effect)

        // Re-insert 1 bud 45s after pause (within 60s grace) -> resumes media
        val r3 = AutomationEngine.onEarPlacementChanged(
            state = s,
            left = EarPlacement.IN_EAR,
            right = EarPlacement.OUT_OF_EAR,
            prefs = defaultPrefs,
            isMusicActive = false,
            isInCall = false,
            nowMs = 47_000L,
        )
        assertEquals(AutomationEffect.ResumeMedia, r3.effect)
    }

    @Test
    fun doesNotResumeAfter60sGraceExpires() {
        var s = EarAutomationState()
        s = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, true, false, 1_000L,
        ).state
        s = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.OUT_OF_EAR, EarPlacement.IN_EAR, defaultPrefs, true, false, 2_000L,
        ).state

        // Re-insert at 61s after pause -> expired
        val expired = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, false, false, 63_000L,
        )
        assertNull(expired.effect)
    }

    @Test
    fun respectsAlwaysOffInCallDebounceAndManualPause() {
        // ALWAYS resumes even after 30 minutes
        val alwaysPrefs = defaultPrefs.copy(autoResumeGrace = AutoResumeGrace.ALWAYS)
        var s = EarAutomationState()
        s = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.IN_EAR, EarPlacement.IN_EAR, alwaysPrefs, true, false, 1_000L,
        ).state
        s = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.OUT_OF_EAR, EarPlacement.IN_EAR, alwaysPrefs, true, false, 2_000L,
        ).state
        val resumedLate = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.IN_EAR, EarPlacement.IN_EAR, alwaysPrefs, false, false, 1_800_000L,
        )
        assertEquals(AutomationEffect.ResumeMedia, resumedLate.effect)

        // OFF never resumes
        val offPrefs = defaultPrefs.copy(autoResumeGrace = AutoResumeGrace.OFF)
        var sOff = EarAutomationState()
        sOff = AutomationEngine.onEarPlacementChanged(
            sOff, EarPlacement.IN_EAR, EarPlacement.IN_EAR, offPrefs, true, false, 1_000L,
        ).state
        sOff = AutomationEngine.onEarPlacementChanged(
            sOff, EarPlacement.OUT_OF_EAR, EarPlacement.IN_EAR, offPrefs, true, false, 2_000L,
        ).state
        val notResumed = AutomationEngine.onEarPlacementChanged(
            sOff, EarPlacement.IN_EAR, EarPlacement.IN_EAR, offPrefs, false, false, 4_000L,
        )
        assertNull(notResumed.effect)

        // Active call blocks pause & resume
        var sCall = EarAutomationState()
        sCall = AutomationEngine.onEarPlacementChanged(
            sCall, EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, true, true, 1_000L,
        ).state
        val callRemove = AutomationEngine.onEarPlacementChanged(
            sCall, EarPlacement.OUT_OF_EAR, EarPlacement.IN_EAR, defaultPrefs, true, true, 2_000L,
        )
        assertNull(callRemove.effect)

        // Debounce ignores rapid <350ms bounce
        var sJitter = EarAutomationState()
        sJitter = AutomationEngine.onEarPlacementChanged(
            sJitter, EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, true, false, 1_000L,
        ).state
        val jitter = AutomationEngine.onEarPlacementChanged(
            sJitter, EarPlacement.OUT_OF_EAR, EarPlacement.IN_EAR, defaultPrefs, true, false, 1_200L,
        )
        assertNull(jitter.effect)
    }

    @Test
    fun doesNotResumeIfUserWasAlreadyPausedOrDisconnected() {
        var s = EarAutomationState()
        s = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, isMusicActive = false, isInCall = false, 1_000L,
        ).state
        val rRemove = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.OUT_OF_EAR, EarPlacement.IN_EAR, defaultPrefs, isMusicActive = false, isInCall = false, 2_000L,
        )
        assertNull(rRemove.effect)
        val rReinsert = AutomationEngine.onEarPlacementChanged(
            rRemove.state, EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, isMusicActive = false, isInCall = false, 5_000L,
        )
        assertNull(rReinsert.effect)

        // Disconnect wipes pause memory
        s = AutomationEngine.onEarPlacementChanged(
            EarAutomationState(), EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, true, false, 1_000L,
        ).state
        s = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.OUT_OF_EAR, EarPlacement.IN_EAR, defaultPrefs, true, false, 2_000L,
        ).state
        s = AutomationEngine.onDisconnected(s)
        val afterReconnect = AutomationEngine.onEarPlacementChanged(
            s, EarPlacement.IN_EAR, EarPlacement.IN_EAR, defaultPrefs, false, false, 5_000L,
        )
        assertNull(afterReconnect.effect)
    }

    @Test
    fun lidOpenTriggersAutoConnectOnRisingEdgeWithCooldownAndRssiGuard() {
        var lidState = LidAutomationState()

        // Closed lid -> no connect
        val closed = AutomationEngine.onBleLidState(
            state = lidState,
            lidState = CaseLidState.CLOSED,
            isOwnerMatch = true,
            rssi = -50,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 1_000L,
        )
        lidState = closed.state
        assertNull(closed.effect)
        assertEquals(false, closed.showPopup)

        // Weak RSSI -> ignored and does NOT corrupt lastLidOpen
        val weak = AutomationEngine.onBleLidState(
            state = lidState,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = true,
            rssi = -82,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 2_000L,
        )
        lidState = weak.state
        assertNull(weak.effect)
        assertEquals(false, weak.showPopup)

        // Strong rising edge -> connects AND shows case-open popup
        val opened = AutomationEngine.onBleLidState(
            state = lidState,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = true,
            rssi = -48,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 3_000L,
        )
        lidState = opened.state
        assertEquals(AutomationEffect.AutoConnectAudio("AA:BB:CC:DD:EE:FF"), opened.effect)
        assertEquals(true, opened.showPopup)

        // Close & reopen within 10s cooldown -> suppressed
        lidState = AutomationEngine.onBleLidState(
            state = lidState,
            lidState = CaseLidState.CLOSED,
            isOwnerMatch = true,
            rssi = -48,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 5_000L,
        ).state
        val tooSoon = AutomationEngine.onBleLidState(
            state = lidState,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = true,
            rssi = -48,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 8_000L,
        )
        assertNull(tooSoon.effect)
        assertEquals(false, tooSoon.showPopup)

        // After cooldown with caseOpenPopupEnabled = false -> no popup
        lidState = AutomationEngine.onBleLidState(
            state = lidState,
            lidState = CaseLidState.CLOSED,
            isOwnerMatch = true,
            rssi = -48,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 15_000L,
        ).state
        val noPopupPrefs = defaultPrefs.copy(caseOpenPopupEnabled = false)
        val silentOpen = AutomationEngine.onBleLidState(
            state = lidState,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = true,
            rssi = -48,
            isAapConnected = false,
            prefs = noPopupPrefs,
            nowMs = 20_000L,
        )
        assertEquals(false, silentOpen.showPopup)
    }

    @Test
    fun strangerGuardAndUnknownLidStateNeverTriggerOrCorruptState() {
        val initial = LidAutomationState(lastLidOpen = false)

        // Stranger open case -> completely ignored
        val stranger = AutomationEngine.onBleLidState(
            state = initial,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = false,
            rssi = -40,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 5_000L,
        )
        assertEquals(initial, stranger.state)
        assertNull(stranger.effect)
        assertEquals(false, stranger.showPopup)

        // Ambiguous UNKNOWN lid (stale out-of-case frame) -> unchanged state, no trigger
        val unknown = AutomationEngine.onBleLidState(
            state = initial,
            lidState = CaseLidState.UNKNOWN,
            isOwnerMatch = true,
            rssi = -40,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 6_000L,
        )
        assertEquals(initial, unknown.state)
        assertNull(unknown.effect)
        assertEquals(false, unknown.showPopup)
    }

    @Test
    fun lidDisconnectResetsEdgeWithoutClearingCooldownAndAclPopupDeduplicatesWithBle() {
        // Classic ACL connects first on case open -> shows popup
        val acl = AutomationEngine.onAclConnectedForPopup(
            state = LidAutomationState(),
            prefs = defaultPrefs,
            nowMs = 10_000L,
        )
        assertEquals(true, acl.showPopup)
        assertNull(acl.effect)

        // BLE OPEN arrives 200ms later -> popup suppressed by shared cooldown (no double popup!)
        val bleAfterAcl = AutomationEngine.onBleLidState(
            state = acl.state,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = true,
            rssi = -45,
            isAapConnected = true,
            prefs = defaultPrefs,
            nowMs = 10_200L,
        )
        assertEquals(false, bleAfterAcl.showPopup)
        assertEquals(true, bleAfterAcl.state.lastLidOpen)

        // Disconnect resets lastLidOpen to null while preserving cooldown timestamps
        val afterDisconnect = AutomationEngine.onDisconnected(bleAfterAcl.state)
        assertNull(afterDisconnect.lastLidOpen)
        assertEquals(10_000L, afterDisconnect.lastPopupAtMs)

        // Reopen within cooldown still respects preserved cooldown
        val tooSoonAfterDisconnect = AutomationEngine.onBleLidState(
            state = afterDisconnect,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = true,
            rssi = -45,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 15_000L,
        )
        assertEquals(false, tooSoonAfterDisconnect.showPopup)

        // Disconnect again, then reopen after cooldown -> fresh rising edge triggers popup!
        val readyAgain = AutomationEngine.onDisconnected(tooSoonAfterDisconnect.state)
        val freshOpen = AutomationEngine.onBleLidState(
            state = readyAgain,
            lidState = CaseLidState.OPEN,
            isOwnerMatch = true,
            rssi = -45,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 25_000L,
        )
        assertEquals(true, freshOpen.showPopup)
        assertEquals(AutomationEffect.AutoConnectAudio("AA:BB:CC:DD:EE:FF"), freshOpen.effect)

        // Classic ACL right after BLE open -> suppressed by shared cooldown
        val aclAfterBle = AutomationEngine.onAclConnectedForPopup(
            state = freshOpen.state,
            prefs = defaultPrefs,
            nowMs = 25_300L,
        )
        assertEquals(false, aclAfterBle.showPopup)

        // Disabled caseOpenPopupEnabled blocks ACL popup
        val disabledAcl = AutomationEngine.onAclConnectedForPopup(
            state = LidAutomationState(),
            prefs = defaultPrefs.copy(caseOpenPopupEnabled = false),
            nowMs = 40_000L,
        )
        assertEquals(false, disabledAcl.showPopup)
    }

    @Test
    @Suppress("DEPRECATION")
    fun deprecatedBooleanOverloadRemainsCompatible() {
        val opened = AutomationEngine.onBleLidState(
            state = LidAutomationState(),
            isLidOpen = true,
            rssi = -48,
            isAapConnected = false,
            prefs = defaultPrefs,
            nowMs = 3_000L,
        )
        assertEquals(true, opened.showPopup)
        assertEquals(AutomationEffect.AutoConnectAudio("AA:BB:CC:DD:EE:FF"), opened.effect)
    }
}
