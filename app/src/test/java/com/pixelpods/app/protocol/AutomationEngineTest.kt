package com.pixelpods.app.protocol

import com.pixelpods.app.model.AutoResumeGrace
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
            lidState, isLidOpen = false, rssi = -50, isAapConnected = false, prefs = defaultPrefs, nowMs = 1_000L,
        )
        lidState = closed.state
        assertNull(closed.effect)

        // Weak stranger RSSI -> ignored even if open
        val weak = AutomationEngine.onBleLidState(
            lidState, isLidOpen = true, rssi = -82, isAapConnected = false, prefs = defaultPrefs, nowMs = 2_000L,
        )
        assertNull(weak.effect)

        // Strong rising edge -> connects AND shows case-open popup
        val opened = AutomationEngine.onBleLidState(
            lidState, isLidOpen = true, rssi = -48, isAapConnected = false, prefs = defaultPrefs, nowMs = 3_000L,
        )
        lidState = opened.state
        assertEquals(AutomationEffect.AutoConnectAudio("AA:BB:CC:DD:EE:FF"), opened.effect)
        assertEquals(true, opened.showPopup)

        // Close & reopen within 10s cooldown -> suppressed
        lidState = AutomationEngine.onBleLidState(
            lidState, isLidOpen = false, rssi = -48, isAapConnected = false, prefs = defaultPrefs, nowMs = 5_000L,
        ).state
        val tooSoon = AutomationEngine.onBleLidState(
            lidState, isLidOpen = true, rssi = -48, isAapConnected = false, prefs = defaultPrefs, nowMs = 8_000L,
        )
        assertNull(tooSoon.effect)
        assertEquals(false, tooSoon.showPopup)

        // After cooldown with caseOpenPopupEnabled = false -> no popup
        lidState = AutomationEngine.onBleLidState(
            lidState, isLidOpen = false, rssi = -48, isAapConnected = false, prefs = defaultPrefs, nowMs = 15_000L,
        ).state
        val noPopupPrefs = defaultPrefs.copy(caseOpenPopupEnabled = false)
        val silentOpen = AutomationEngine.onBleLidState(
            lidState, isLidOpen = true, rssi = -48, isAapConnected = false, prefs = noPopupPrefs, nowMs = 20_000L,
        )
        assertEquals(false, silentOpen.showPopup)
    }
}
