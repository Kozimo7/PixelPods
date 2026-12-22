package com.pixelpods.app.bluetooth

import com.pixelpods.app.model.EqAttachmentStatus
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.protocol.EqEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerAttachmentTest {

    @Test
    fun disabledEqAlwaysResolvesInactive() {
        assertEquals(
            EqAttachmentStatus.INACTIVE,
            resolveAttachmentStatus(
                enabled = false,
                shouldApply = false,
                hasGlobalCreated = false,
                activeSessionCount = 0,
                globalFailed = false,
            ),
        )
        assertEquals(
            EqAttachmentStatus.INACTIVE,
            resolveAttachmentStatus(
                enabled = false,
                shouldApply = true,
                hasGlobalCreated = true,
                activeSessionCount = 2,
                globalFailed = false,
            ),
        )
        assertEquals(
            EqAttachmentStatus.INACTIVE,
            resolveAttachmentStatus(
                enabled = false,
                shouldApply = true,
                hasGlobalCreated = false,
                activeSessionCount = 0,
                globalFailed = true,
            ),
        )
    }

    @Test
    fun enabledEqWaitingForAirPodsResolvesWaiting() {
        assertEquals(
            EqAttachmentStatus.WAITING_FOR_AIRPODS,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = false,
                hasGlobalCreated = false,
                activeSessionCount = 0,
                globalFailed = false,
            ),
        )
        assertEquals(
            EqAttachmentStatus.WAITING_FOR_AIRPODS,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = false,
                hasGlobalCreated = true,
                activeSessionCount = 3,
                globalFailed = false,
            ),
        )
    }

    @Test
    fun globalOnlyModeResolvesActiveGlobalAndEnablesGlobalEffect() {
        assertTrue(shouldEnableGlobalEffect(shouldApply = true, activeSessionCount = 0))
        assertEquals(
            EqAttachmentStatus.ACTIVE_GLOBAL,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = true,
                hasGlobalCreated = true,
                activeSessionCount = 0,
                globalFailed = false,
            ),
        )
    }

    @Test
    fun perSessionActiveWithGlobalStandbyResolvesActiveHybridAndBypassesGlobal() {
        // Anti-double-EQ: global mix must be bypassed whenever any per-session effect is active.
        assertFalse(shouldEnableGlobalEffect(shouldApply = true, activeSessionCount = 1))
        assertFalse(shouldEnableGlobalEffect(shouldApply = true, activeSessionCount = 4))
        assertEquals(
            EqAttachmentStatus.ACTIVE_HYBRID,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = true,
                hasGlobalCreated = true,
                activeSessionCount = 1,
                globalFailed = false,
            ),
        )
    }

    @Test
    fun perSessionActiveWhenGlobalHalFailedResolvesActiveSession() {
        assertEquals(
            EqAttachmentStatus.ACTIVE_SESSION,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = true,
                hasGlobalCreated = false,
                activeSessionCount = 2,
                globalFailed = true,
            ),
        )
        assertEquals(
            EqAttachmentStatus.ACTIVE_SESSION,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = true,
                hasGlobalCreated = false,
                activeSessionCount = 1,
                globalFailed = false,
            ),
        )
    }

    @Test
    fun globalHalUnavailableWithNoSessionsResolvesUnavailable() {
        assertEquals(
            EqAttachmentStatus.UNAVAILABLE,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = true,
                hasGlobalCreated = false,
                activeSessionCount = 0,
                globalFailed = true,
            ),
        )
        assertEquals(
            EqAttachmentStatus.UNAVAILABLE,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = true,
                hasGlobalCreated = false,
                activeSessionCount = 0,
                globalFailed = false,
            ),
        )
        assertEquals(
            EqAttachmentStatus.UNAVAILABLE,
            resolveAttachmentStatus(
                enabled = true,
                shouldApply = true,
                hasGlobalCreated = true,
                activeSessionCount = 0,
                globalFailed = true,
            ),
        )
    }

    @Test
    fun globalEffectAlwaysDisabledWhenShouldApplyIsFalse() {
        assertFalse(shouldEnableGlobalEffect(shouldApply = false, activeSessionCount = 0))
        assertFalse(shouldEnableGlobalEffect(shouldApply = false, activeSessionCount = 2))
    }

    @Test
    fun sessionTrackingIgnoresInvalidIdsAndOwnPackage() {
        val ownPackage = "com.pixelpods.app"
        assertFalse(shouldTrackAudioSession(sessionId = 0, packageName = "com.spotify.music", ownPackageName = ownPackage))
        assertFalse(shouldTrackAudioSession(sessionId = -1, packageName = "com.spotify.music", ownPackageName = ownPackage))
        assertFalse(shouldTrackAudioSession(sessionId = -2, packageName = "com.spotify.music", ownPackageName = ownPackage))
        // FindBudsPlayer chime in our own package must never be tracked or EQ'd.
        assertFalse(shouldTrackAudioSession(sessionId = 42, packageName = ownPackage, ownPackageName = ownPackage))

        assertTrue(shouldTrackAudioSession(sessionId = 42, packageName = "com.spotify.music", ownPackageName = ownPackage))
        assertTrue(shouldTrackAudioSession(sessionId = 99, packageName = null, ownPackageName = ownPackage))
    }

    @Test
    fun shouldApplyEffectMatrixIntegratesWithStatusResolution() {
        val onlyAirPodsConfig = EqConfig(enabled = true, onlyWhenAirPodsConnected = true)
        val alwaysOnConfig = EqConfig(enabled = true, onlyWhenAirPodsConnected = false)

        // AirPods disconnected + onlyWhenAirPodsConnected=true -> WAITING_FOR_AIRPODS
        assertEquals(
            EqAttachmentStatus.WAITING_FOR_AIRPODS,
            resolveAttachmentStatus(
                enabled = onlyAirPodsConfig.enabled,
                shouldApply = EqEngine.shouldApplyEffect(onlyAirPodsConfig, isAirPodsConnected = false),
                hasGlobalCreated = false,
                activeSessionCount = 0,
                globalFailed = false,
            ),
        )

        // AirPods connected + onlyWhenAirPodsConnected=true -> ACTIVE_GLOBAL
        assertEquals(
            EqAttachmentStatus.ACTIVE_GLOBAL,
            resolveAttachmentStatus(
                enabled = onlyAirPodsConfig.enabled,
                shouldApply = EqEngine.shouldApplyEffect(onlyAirPodsConfig, isAirPodsConnected = true),
                hasGlobalCreated = true,
                activeSessionCount = 0,
                globalFailed = false,
            ),
        )

        // AirPods disconnected + onlyWhenAirPodsConnected=false -> ACTIVE_HYBRID when player session open
        assertEquals(
            EqAttachmentStatus.ACTIVE_HYBRID,
            resolveAttachmentStatus(
                enabled = alwaysOnConfig.enabled,
                shouldApply = EqEngine.shouldApplyEffect(alwaysOnConfig, isAirPodsConnected = false),
                hasGlobalCreated = true,
                activeSessionCount = 1,
                globalFailed = false,
            ),
        )
    }
}
