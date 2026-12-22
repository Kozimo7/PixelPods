package com.pixelpods.app.bluetooth

import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.pixelpods.app.model.EqAttachmentStatus
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.protocol.EqEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerAttachmentTest {

    @After
    fun tearDown() {
        AudioEffectSessionRegistry.clearForTesting()
    }

    @Test
    fun pixelDynamicsProcessingConstantsUseMaxPriorityAndTenMsFrame() {
        assertEquals(Int.MAX_VALUE, EQ_EFFECT_PRIORITY)
        assertEquals(10f, EQ_PREFERRED_FRAME_DURATION_MS)
        assertEquals(2, EQ_STEREO_CHANNEL_COUNT)
        assertEquals(0, EQ_GLOBAL_SESSION_ID)
    }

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
    fun audioDeviceClassificationAndRouteChangeDetection() {
        assertEquals("Bluetooth A2DP" to true, classifyAudioDeviceType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals("Bluetooth LE Audio" to true, classifyAudioDeviceType(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertEquals("Speaker" to false, classifyAudioDeviceType(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertEquals("USB Audio" to false, classifyAudioDeviceType(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertEquals("Wired" to false, classifyAudioDeviceType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))

        val speaker = RoutedMediaOutput(deviceId = 1, deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, label = "Speaker", isBluetoothMedia = false)
        val a2dp = RoutedMediaOutput(deviceId = 7, deviceType = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, label = "Bluetooth A2DP", isBluetoothMedia = true)

        assertFalse(shouldRecreateGlobalForRouteChange(null, speaker))
        assertFalse(shouldRecreateGlobalForRouteChange(speaker, speaker))
        assertTrue(shouldRecreateGlobalForRouteChange(speaker, a2dp))
    }

    @Test
    fun routeChangeDestroysAndRecreatesGlobalEffectOnNewBluetoothRoute() {
        val factory = FakeEqEffectFactory()
        var nowMs = 1_000L
        val engine = EqAttachmentEngine(
            ownPackageName = "com.pixelpods.app",
            effectFactory = factory,
            clockMs = { nowMs },
        )
        val speaker = RoutedMediaOutput(1, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker", false)
        val a2dp = RoutedMediaOutput(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Bluetooth A2DP", true)
        val config = EqConfig(enabled = true, onlyWhenAirPodsConnected = false)

        val initialStatus = engine.sync(config, isAirPodsConnected = false, route = speaker, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, initialStatus.attachmentStatus)
        assertEquals("Speaker", initialStatus.routedOutputLabel)
        assertFalse(initialStatus.isBluetoothMediaRouted)
        assertTrue(initialStatus.hasControl)
        assertTrue(initialStatus.preEqVerified)

        val firstGlobal = factory.createdBySession[0]!!.single()
        assertFalse(firstGlobal.released)

        // Switching to Bluetooth A2DP must destroy the speaker-bound session-0 effect and recreate it.
        val btStatus = engine.onRouteChanged(a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, btStatus.attachmentStatus)
        assertEquals("Bluetooth A2DP", btStatus.routedOutputLabel)
        assertTrue(btStatus.isBluetoothMediaRouted)
        assertTrue(btStatus.hasControl)
        assertTrue(btStatus.preEqVerified)
        assertEquals(2, factory.createdBySession[0]!!.size)
        assertTrue(firstGlobal.released)

        val secondGlobal = factory.createdBySession[0]!!.last()
        assertNotSame(firstGlobal, secondGlobal)
        assertFalse(secondGlobal.released)
        assertTrue(secondGlobal.lastEnabledArg)

        // Same route again should NOT recreate session 0.
        engine.onRouteChanged(a2dp, onControlOrEnableLost = {})
        assertEquals(2, factory.createdBySession[0]!!.size)
        assertSame(secondGlobal, factory.createdBySession[0]!!.last())
    }

    @Test
    fun antiDoubleEqAndAlwaysOnSessionTrackingWorkAcrossToggles() {
        val factory = FakeEqEffectFactory()
        val engine = EqAttachmentEngine(
            ownPackageName = "com.pixelpods.app",
            effectFactory = factory,
            clockMs = { 5_000L },
        )
        val a2dp = RoutedMediaOutput(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Bluetooth A2DP", true)

        // Music app opens session BEFORE user turns EQ ON.
        val beforeEnable = engine.syncSessions(
            registrySnapshot = mapOf(42 to "com.spotify.music", 99 to "com.pixelpods.app"),
            route = a2dp,
            onControlOrEnableLost = {},
        )
        assertEquals(EqAttachmentStatus.INACTIVE, beforeEnable.attachmentStatus)
        assertTrue(factory.createdBySession.isEmpty())

        // Enabling EQ immediately attaches to Spotify session 42 and bypasses global session 0.
        val enabledConfig = EqConfig(enabled = true, onlyWhenAirPodsConnected = true)
        val hybridStatus = engine.sync(enabledConfig, isAirPodsConnected = true, route = a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_HYBRID, hybridStatus.attachmentStatus)
        assertEquals(1, hybridStatus.activeSessionCount)
        assertEquals(listOf("com.spotify.music"), hybridStatus.activeSessionPackages)
        assertTrue(hybridStatus.hasControl)
        assertTrue(hybridStatus.preEqVerified)
        assertEquals("Bluetooth A2DP", hybridStatus.routedOutputLabel)

        val spotifyEffect = factory.createdBySession[42]!!.single()
        val globalEffect = factory.createdBySession[0]!!.single()
        assertTrue(spotifyEffect.lastEnabledArg)
        assertFalse(globalEffect.lastEnabledArg) // Anti-double-EQ!

        // Closing Spotify session cleanly releases session 42 and activates global session 0.
        val globalOnlyStatus = engine.syncSessions(emptyMap(), route = a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, globalOnlyStatus.attachmentStatus)
        assertEquals(0, globalOnlyStatus.activeSessionCount)
        assertTrue(globalOnlyStatus.activeSessionPackages.isEmpty())
        assertTrue(spotifyEffect.released)
        assertTrue(globalEffect.lastEnabledArg)
    }

    @Test
    fun transientGlobalFailureDoesNotStickAndRecoversOnNextRetry() {
        val factory = FakeEqEffectFactory(failNextGlobalCreations = 1)
        val engine = EqAttachmentEngine(
            ownPackageName = "com.pixelpods.app",
            effectFactory = factory,
            clockMs = { 1_000L },
        )
        val a2dp = RoutedMediaOutput(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Bluetooth A2DP", true)
        val config = EqConfig(enabled = true, onlyWhenAirPodsConnected = true)

        // First attempt fails transiently -> UNAVAILABLE.
        val failed = engine.sync(config, isAirPodsConnected = true, route = a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.UNAVAILABLE, failed.attachmentStatus)
        assertFalse(failed.hasControl)
        assertFalse(failed.preEqVerified)

        // Next playback verify / sync retries cleanly (no sticky globalFailed latch!) and succeeds.
        val recovered = engine.onPlaybackVerify(route = a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, recovered.attachmentStatus)
        assertTrue(recovered.hasControl)
        assertTrue(recovered.preEqVerified)
        assertEquals(1, factory.createdBySession[0]!!.size)
    }

    @Test
    fun controlLossReclaimRespectsCooldownAndReattachForcesFreshEffects() {
        val factory = FakeEqEffectFactory()
        var nowMs = 10_000L
        val engine = EqAttachmentEngine(
            ownPackageName = "com.pixelpods.app",
            effectFactory = factory,
            clockMs = { nowMs },
        )
        val a2dp = RoutedMediaOutput(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Bluetooth A2DP", true)
        val config = EqConfig(enabled = true, onlyWhenAirPodsConnected = true)

        engine.sync(config, isAirPodsConnected = true, route = a2dp, onControlOrEnableLost = {})
        val firstGlobal = factory.createdBySession[0]!!.single()
        firstGlobal.hasControlToReturn = false
        firstGlobal.preEqVerifiedToReturn = false

        // First control-loss callback reclaims by recreating global effect.
        val reclaimed = engine.onControlOrEnableLost(0, route = a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, reclaimed?.attachmentStatus)
        assertTrue(firstGlobal.released)
        assertEquals(2, factory.createdBySession[0]!!.size)

        // Immediate second callback within 2 s cooldown is ignored.
        nowMs += 500L
        val throttled = engine.onControlOrEnableLost(0, route = a2dp, onControlOrEnableLost = {})
        assertNull(throttled)
        assertEquals(2, factory.createdBySession[0]!!.size)

        // Manual reattach always destroys and recreates fresh instances regardless of cooldown.
        val reattached = engine.reattach(route = a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, reattached.attachmentStatus)
        assertTrue(reattached.hasControl)
        assertTrue(reattached.preEqVerified)
        assertEquals(3, factory.createdBySession[0]!!.size)

        // Call mode ended also recreates session 0.
        assertTrue(isCallAudioMode(AudioManager.MODE_IN_CALL))
        assertTrue(isCallAudioMode(AudioManager.MODE_IN_COMMUNICATION))
        assertFalse(isCallAudioMode(AudioManager.MODE_NORMAL))
        engine.onCallModeEnded(route = a2dp, onControlOrEnableLost = {})
        assertEquals(4, factory.createdBySession[0]!!.size)
    }

    @Test
    fun legacyFiveBandMappingInterpolatesAndClampsMillibels() {
        val gains10 = listOf(6f, 4f, 2f, 0f, -2f, 0f, 2f, 4f, 6f, 12f)
        val legacyCentersMilliHz = intArrayOf(60_000, 230_000, 910_000, 3_600_000, 14_000_000)
        val mapped = map10BandGainsToLegacyBands(
            gains10 = gains10,
            centerFreqsMilliHz = legacyCentersMilliHz,
            minLevelMb = -1000,
            maxLevelMb = 1000,
        )
        assertEquals(5, mapped.size)
        // 60 Hz sits near 62 Hz (+4.0 dB = ~400 mB)
        assertTrue(mapped[0] in 380..440)
        // 14 kHz sits between 8 kHz (+6 dB) and 16 kHz (+12 dB), clamped to max +1000 mB.
        assertEquals(1000.toShort(), mapped[4])
    }

    @Test
    fun sessionRegistryTracksValidSessionsAndIgnoresInvalidIds() {
        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        AudioEffectSessionRegistry.addListener(listener)

        assertFalse(AudioEffectSessionRegistry.onSessionOpened(0, "com.spotify.music"))
        assertFalse(AudioEffectSessionRegistry.onSessionOpened(-5, "com.spotify.music"))
        assertEquals(0, notifications)

        assertTrue(AudioEffectSessionRegistry.onSessionOpened(77, "com.spotify.music"))
        assertEquals(mapOf(77 to "com.spotify.music"), AudioEffectSessionRegistry.snapshot())
        assertEquals(1, notifications)

        // Duplicate identical open does not churn listeners.
        assertFalse(AudioEffectSessionRegistry.onSessionOpened(77, "com.spotify.music"))
        assertEquals(1, notifications)

        assertTrue(AudioEffectSessionRegistry.onSessionClosed(77))
        assertTrue(AudioEffectSessionRegistry.snapshot().isEmpty())
        assertEquals(2, notifications)

        // clear() wipes all open sessions and notifies listeners once when non-empty.
        AudioEffectSessionRegistry.onSessionOpened(88, "com.spotify.music")
        AudioEffectSessionRegistry.onSessionOpened(99, "com.google.android.apps.youtube.music")
        assertEquals(4, notifications)
        AudioEffectSessionRegistry.clear()
        assertTrue(AudioEffectSessionRegistry.snapshot().isEmpty())
        assertEquals(5, notifications)
        // Calling clear() when already empty does not churn listeners.
        AudioEffectSessionRegistry.clear()
        assertEquals(5, notifications)

        AudioEffectSessionRegistry.removeListener(listener)
    }

    @Test
    fun reattachClearsStalePausedSessionsReengagesGlobalAndDoesSinglePass() {
        val factory = FakeEqEffectFactory()
        val engine = EqAttachmentEngine(
            ownPackageName = "com.pixelpods.app",
            effectFactory = factory,
            clockMs = { 5_000L },
        )
        val a2dp = RoutedMediaOutput(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Bluetooth A2DP", true)
        val initialConfig = EqConfig(enabled = true, onlyWhenAirPodsConnected = true)

        // Spotify opened a session (paused without sending CLOSE), bypassing global session 0.
        engine.syncSessions(mapOf(42 to "com.spotify.music"), route = a2dp, onControlOrEnableLost = {})
        val hybrid = engine.sync(initialConfig, isAirPodsConnected = true, route = a2dp, onControlOrEnableLost = {})
        assertEquals(EqAttachmentStatus.ACTIVE_HYBRID, hybrid.attachmentStatus)
        val staleSpotify = factory.createdBySession[42]!!.single()
        val oldGlobal = factory.createdBySession[0]!!.single()
        assertFalse(oldGlobal.lastEnabledArg)

        // User switches to YouTube and taps Reattach with an updated config:
        // must clear stale session 42, release both old effects, and create global session 0 ONCE.
        val updatedConfig = initialConfig.copy(bandGainsDb = listOf(3f, 2f, 1f, 0f, 0f, 0f, 0f, 1f, 2f, 3f))
        val reattached = engine.reattach(
            config = updatedConfig,
            isAirPodsConnected = true,
            route = a2dp,
            onControlOrEnableLost = {},
        )
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, reattached.attachmentStatus)
        assertEquals(0, reattached.activeSessionCount)
        assertTrue(reattached.activeSessionPackages.isEmpty())
        assertTrue(reattached.hasControl)
        assertTrue(reattached.preEqVerified)
        assertTrue(staleSpotify.released)
        assertTrue(oldGlobal.released)
        assertEquals(1, factory.createdBySession[42]!!.size) // stale session was NOT recreated!
        assertEquals(2, factory.createdBySession[0]!!.size) // single recreate, no double-apply!
        val freshGlobal = factory.createdBySession[0]!!.last()
        assertTrue(freshGlobal.lastEnabledArg)
        assertEquals(1, freshGlobal.applyCount)
    }

    @Test
    fun transientPerSessionApplyFailureRetriesOnceBeforeDropping() {
        val deadSessions = mutableListOf<Int>()
        val factory = FakeEqEffectFactory()
        val engine = EqAttachmentEngine(
            ownPackageName = "com.pixelpods.app",
            effectFactory = factory,
            onDeadSession = { deadSessions += it },
            clockMs = { 5_000L },
        )
        val a2dp = RoutedMediaOutput(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Bluetooth A2DP", true)
        val config = EqConfig(enabled = true, onlyWhenAirPodsConnected = true)

        engine.syncSessions(mapOf(42 to "com.spotify.music"), route = a2dp, onControlOrEnableLost = {})
        engine.sync(config, isAirPodsConnected = true, route = a2dp, onControlOrEnableLost = {})
        val firstSessionEffect = factory.createdBySession[42]!!.single()

        // Transient apply() failure on session 42 -> should release old handle and recreate ONCE.
        firstSessionEffect.failNextApply = true
        val recovered = engine.sync(
            config.copy(manualPreampDb = -1f),
            isAirPodsConnected = true,
            route = a2dp,
            onControlOrEnableLost = {},
        )
        assertEquals(EqAttachmentStatus.ACTIVE_HYBRID, recovered.attachmentStatus)
        assertEquals(1, recovered.activeSessionCount)
        assertEquals(listOf("com.spotify.music"), recovered.activeSessionPackages)
        assertTrue(firstSessionEffect.released)
        assertEquals(2, factory.createdBySession[42]!!.size)
        assertTrue(deadSessions.isEmpty())

        // If BOTH apply() AND recreate fail, session 42 is dropped and global session 0 takes over.
        val secondSessionEffect = factory.createdBySession[42]!!.last()
        secondSessionEffect.failNextApply = true
        factory.failNextSessionCreations[42] = 1
        val fallbackGlobal = engine.sync(
            config.copy(manualPreampDb = -2f),
            isAirPodsConnected = true,
            route = a2dp,
            onControlOrEnableLost = {},
        )
        assertEquals(EqAttachmentStatus.ACTIVE_GLOBAL, fallbackGlobal.attachmentStatus)
        assertEquals(0, fallbackGlobal.activeSessionCount)
        assertTrue(secondSessionEffect.released)
        assertEquals(listOf(42), deadSessions)
        assertTrue(factory.createdBySession[0]!!.last().lastEnabledArg)
    }

    @Test
    fun shouldApplyEffectMatrixIntegratesWithStatusResolution() {
        val onlyAirPodsConfig = EqConfig(enabled = true, onlyWhenAirPodsConnected = true)
        val alwaysOnConfig = EqConfig(enabled = true, onlyWhenAirPodsConnected = false)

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

    private class FakeManagedEffect(
        override val sessionId: Int,
        var hasControlToReturn: Boolean = true,
        var preEqVerifiedToReturn: Boolean = true,
    ) : ManagedEqEffect {
        override var lastHasControl: Boolean = false
        override var lastPreEqVerified: Boolean = false
        var lastEnabledArg: Boolean = false
        var released: Boolean = false
        var failNextApply: Boolean = false
        var applyCount: Int = 0

        override fun apply(config: EqConfig, shouldBeEnabled: Boolean): EqApplyResult {
            applyCount++
            if (failNextApply) {
                failNextApply = false
                lastHasControl = false
                lastPreEqVerified = false
                return EqApplyResult(success = false, hasControl = false, preEqVerified = false)
            }
            lastEnabledArg = shouldBeEnabled
            lastHasControl = hasControlToReturn
            lastPreEqVerified = if (shouldBeEnabled) preEqVerifiedToReturn else false
            return EqApplyResult(
                success = true,
                hasControl = lastHasControl,
                preEqVerified = lastPreEqVerified,
            )
        }

        override fun verify(shouldBeEnabled: Boolean): Pair<Boolean, Boolean> {
            lastHasControl = hasControlToReturn
            lastPreEqVerified = if (shouldBeEnabled) preEqVerifiedToReturn else false
            return lastHasControl to lastPreEqVerified
        }

        override fun release() {
            released = true
        }
    }

    private class FakeEqEffectFactory(
        private var failNextGlobalCreations: Int = 0,
    ) : EqEffectFactory {
        val createdBySession = LinkedHashMap<Int, MutableList<FakeManagedEffect>>()
        val failNextSessionCreations = LinkedHashMap<Int, Int>()

        override fun create(
            sessionId: Int,
            config: EqConfig,
            shouldBeEnabled: Boolean,
            onControlOrEnableLost: (Int) -> Unit,
        ): ManagedEqEffect? {
            if (sessionId == EQ_GLOBAL_SESSION_ID && failNextGlobalCreations > 0) {
                failNextGlobalCreations--
                return null
            }
            val remainingSessionFails = failNextSessionCreations[sessionId] ?: 0
            if (remainingSessionFails > 0) {
                failNextSessionCreations[sessionId] = remainingSessionFails - 1
                return null
            }
            val effect = FakeManagedEffect(sessionId = sessionId)
            effect.apply(config, shouldBeEnabled)
            createdBySession.getOrPut(sessionId) { mutableListOf() }.add(effect)
            return effect
        }
    }
}
