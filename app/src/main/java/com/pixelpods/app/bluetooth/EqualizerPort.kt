package com.pixelpods.app.bluetooth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.pixelpods.app.model.EQ_BAND_COUNT
import com.pixelpods.app.model.EQ_CENTER_FREQUENCIES_HZ
import com.pixelpods.app.model.EQ_UPPER_CUTOFFS_HZ
import com.pixelpods.app.model.EqAttachmentStatus
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.protocol.EqEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executor
import kotlin.math.log10
import kotlin.math.roundToInt

data class EqualizerRuntimeStatus(
    val attachmentStatus: EqAttachmentStatus = EqAttachmentStatus.INACTIVE,
    val activeSessionCount: Int = 0,
    val hasControl: Boolean = false,
    val preEqVerified: Boolean = false,
    val routedOutputLabel: String = "",
    val activeSessionPackages: List<String> = emptyList(),
    val isBluetoothMediaRouted: Boolean = false,
)

interface EqualizerPort {
    val status: StateFlow<EqualizerRuntimeStatus>
    fun sync(config: EqConfig, isAirPodsConnected: Boolean)
    fun reattach() = Unit
    fun release()
}

object NoOpEqualizerPort : EqualizerPort {
    private val _status = MutableStateFlow(EqualizerRuntimeStatus())
    override val status: StateFlow<EqualizerRuntimeStatus> = _status.asStateFlow()
    override fun sync(config: EqConfig, isAirPodsConnected: Boolean) = Unit
    override fun reattach() = Unit
    override fun release() = Unit
}

internal const val EQ_EFFECT_PRIORITY: Int = Int.MAX_VALUE
internal const val EQ_GLOBAL_SESSION_ID: Int = 0
internal const val EQ_STEREO_CHANNEL_COUNT: Int = 2
internal const val EQ_PREFERRED_FRAME_DURATION_MS: Float = 10f
internal const val EQ_MAX_CONCURRENT_SESSIONS: Int = 8
internal const val EQ_SLIDER_COALESCE_MS: Long = 35L
internal const val EQ_ROUTE_DEBOUNCE_MS: Long = 350L
internal const val EQ_PLAYBACK_VERIFY_FIRST_MS: Long = 300L
internal const val EQ_PLAYBACK_VERIFY_SECOND_MS: Long = 1_200L
internal const val EQ_CALL_END_RECREATE_MS: Long = 300L
internal const val EQ_CONTROL_RECLAIM_COOLDOWN_MS: Long = 2_000L

internal data class RoutedMediaOutput(
    val deviceId: Int = -1,
    val deviceType: Int = AudioDeviceInfo.TYPE_UNKNOWN,
    val label: String = "",
    val isBluetoothMedia: Boolean = false,
)

internal data class EqApplyResult(
    val success: Boolean,
    val hasControl: Boolean,
    val preEqVerified: Boolean,
)

internal interface ManagedEqEffect {
    val sessionId: Int
    var lastHasControl: Boolean
    var lastPreEqVerified: Boolean
    fun apply(config: EqConfig, shouldBeEnabled: Boolean): EqApplyResult
    fun verify(shouldBeEnabled: Boolean): Pair<Boolean, Boolean>
    fun release()
}

internal fun interface EqEffectFactory {
    fun create(
        sessionId: Int,
        config: EqConfig,
        shouldBeEnabled: Boolean,
        onControlOrEnableLost: (Int) -> Unit,
    ): ManagedEqEffect?
}

internal fun resolveAttachmentStatus(
    enabled: Boolean,
    shouldApply: Boolean,
    hasGlobalCreated: Boolean,
    activeSessionCount: Int,
    globalFailed: Boolean = false,
): EqAttachmentStatus = when {
    !enabled -> EqAttachmentStatus.INACTIVE
    !shouldApply -> EqAttachmentStatus.WAITING_FOR_AIRPODS
    activeSessionCount > 0 && hasGlobalCreated && !globalFailed -> EqAttachmentStatus.ACTIVE_HYBRID
    activeSessionCount > 0 -> EqAttachmentStatus.ACTIVE_SESSION
    hasGlobalCreated && !globalFailed -> EqAttachmentStatus.ACTIVE_GLOBAL
    else -> EqAttachmentStatus.UNAVAILABLE
}

internal fun shouldEnableGlobalEffect(
    shouldApply: Boolean,
    activeSessionCount: Int,
): Boolean = shouldApply && activeSessionCount == 0

internal fun shouldTrackAudioSession(
    sessionId: Int,
    packageName: String?,
    ownPackageName: String,
): Boolean = sessionId > 0 && packageName != ownPackageName

internal fun classifyAudioDeviceType(deviceType: Int): Pair<String, Boolean> = when (deviceType) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP" to true
    AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE Audio" to true
    AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE Audio" to true
    AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE Audio" to true
    AudioDeviceInfo.TYPE_HEARING_AID -> "Bluetooth Hearing Aid" to true
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO" to false
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_ACCESSORY,
    -> "USB Audio" to false
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_LINE_ANALOG,
    AudioDeviceInfo.TYPE_LINE_DIGITAL,
    AudioDeviceInfo.TYPE_AUX_LINE,
    -> "Wired" to false
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
    -> "Speaker" to false
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece" to false
    AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_HDMI_ARC,
    AudioDeviceInfo.TYPE_HDMI_EARC,
    -> "HDMI" to false
    else -> "" to false
}

internal fun shouldRecreateGlobalForRouteChange(
    previous: RoutedMediaOutput?,
    current: RoutedMediaOutput,
): Boolean {
    if (previous == null) return false
    return previous.deviceId != current.deviceId || previous.deviceType != current.deviceType
}

internal fun isCallAudioMode(mode: Int): Boolean = when (mode) {
    AudioManager.MODE_IN_CALL,
    AudioManager.MODE_IN_COMMUNICATION,
    AudioManager.MODE_RINGTONE,
    AudioManager.MODE_CALL_SCREENING,
    AudioManager.MODE_CALL_REDIRECT,
    AudioManager.MODE_COMMUNICATION_REDIRECT,
    -> true
    else -> false
}

internal fun shouldApplyControlReclaim(
    nowMs: Long,
    lastReclaimMs: Long,
    cooldownMs: Long = EQ_CONTROL_RECLAIM_COOLDOWN_MS,
): Boolean = lastReclaimMs == Long.MIN_VALUE || (nowMs - lastReclaimMs) >= cooldownMs

/**
 * Interpolates our 10-band EQ curve onto an arbitrary N-band legacy [Equalizer] (typically 5 bands)
 * in log10-frequency space, returning millibel levels clamped to `[minLevelMb, maxLevelMb]`.
 */
internal fun map10BandGainsToLegacyBands(
    gains10: List<Float>,
    centerFreqsMilliHz: IntArray,
    minLevelMb: Short,
    maxLevelMb: Short,
): ShortArray {
    val sanitized = EqEngine.sanitizeGains(gains10)
    val logCenters = DoubleArray(EQ_BAND_COUNT) { idx -> log10(EQ_CENTER_FREQUENCIES_HZ[idx].toDouble()) }
    val minMb = minLevelMb.toInt()
    val maxMb = maxLevelMb.toInt()

    return ShortArray(centerFreqsMilliHz.size) { idx ->
        val freqHz = (centerFreqsMilliHz[idx].toDouble() / 1000.0).coerceAtLeast(1.0)
        val targetLog = log10(freqHz)
        val gainDb = when {
            targetLog <= logCenters.first() -> sanitized.first().toDouble()
            targetLog >= logCenters.last() -> sanitized.last().toDouble()
            else -> {
                var lo = 0
                var hi = logCenters.lastIndex
                while (lo + 1 < hi) {
                    val mid = (lo + hi) ushr 1
                    if (logCenters[mid] <= targetLog) lo = mid else hi = mid
                }
                val span = logCenters[hi] - logCenters[lo]
                if (span <= 0.0) {
                    sanitized[lo].toDouble()
                } else {
                    val t = (targetLog - logCenters[lo]) / span
                    sanitized[lo] + t * (sanitized[hi] - sanitized[lo])
                }
            }
        }
        (gainDb * 100.0).roundToInt().coerceIn(minMb, maxMb).toShort()
    }
}

/**
 * Single-threaded state machine for EQ attachment, anti-double-EQ, route-change recreation,
 * transient-failure recovery (no sticky failure latch), and diagnostic status projection.
 * Must only be invoked from one serialized thread (e.g. [AndroidDynamicsEqController]'s HandlerThread).
 */
internal class EqAttachmentEngine(
    private val ownPackageName: String,
    private val effectFactory: EqEffectFactory,
    private val onDeadSession: (Int) -> Unit = {},
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private val openSessions = LinkedHashMap<Int, String>()
    private val sessionEffects = LinkedHashMap<Int, ManagedEqEffect>()
    private var globalEffect: ManagedEqEffect? = null
    private var globalCreatedRoute: RoutedMediaOutput? = null

    private var currentRoute: RoutedMediaOutput = RoutedMediaOutput()
    private var latestConfig: EqConfig = EqConfig()
    private var latestAirPodsConnected: Boolean = false
    private var lastControlReclaimMs: Long = Long.MIN_VALUE

    fun syncSessions(
        registrySnapshot: Map<Int, String>,
        route: RoutedMediaOutput,
        onControlOrEnableLost: (Int) -> Unit,
    ): EqualizerRuntimeStatus {
        currentRoute = route
        updateTrackedSessions(registrySnapshot)
        return evaluateAndApply(onControlOrEnableLost)
    }

    fun sync(
        config: EqConfig,
        isAirPodsConnected: Boolean,
        route: RoutedMediaOutput,
        onControlOrEnableLost: (Int) -> Unit,
    ): EqualizerRuntimeStatus {
        latestConfig = config
        latestAirPodsConnected = isAirPodsConnected
        currentRoute = route
        return evaluateAndApply(onControlOrEnableLost)
    }

    fun onRouteChanged(
        newRoute: RoutedMediaOutput,
        onControlOrEnableLost: (Int) -> Unit,
    ): EqualizerRuntimeStatus {
        currentRoute = newRoute
        val shouldApply = EqEngine.shouldApplyEffect(latestConfig, latestAirPodsConnected)
        if (!shouldApply) {
            releaseAllEffects()
            return buildStatus(shouldApply = false, globalAttemptFailed = false)
        }
        if (shouldRecreateGlobalForRouteChange(globalCreatedRoute, newRoute)) {
            releaseGlobalEffect()
        }
        return applyActiveEffects(onControlOrEnableLost)
    }

    fun onPlaybackVerify(
        route: RoutedMediaOutput,
        onControlOrEnableLost: (Int) -> Unit,
    ): EqualizerRuntimeStatus {
        currentRoute = route
        val shouldApply = EqEngine.shouldApplyEffect(latestConfig, latestAirPodsConnected)
        if (!shouldApply) {
            releaseAllEffects()
            return buildStatus(shouldApply = false, globalAttemptFailed = false)
        }

        val routeChanged = shouldRecreateGlobalForRouteChange(globalCreatedRoute, route)
        val enableGlobal = shouldEnableGlobalEffect(shouldApply = true, activeSessionCount = sessionEffects.size)
        var needsGlobalRecreate = routeChanged || globalEffect == null

        if (!needsGlobalRecreate && enableGlobal) {
            val global = globalEffect
            if (global != null) {
                val (hasControl, preEqVerified) = global.verify(shouldBeEnabled = true)
                if (!hasControl || !preEqVerified) {
                    needsGlobalRecreate = true
                }
            }
        }

        if (needsGlobalRecreate) {
            releaseGlobalEffect()
        }

        // Also check per-session effects that lost control or verification.
        val sessionsToRecreate = mutableListOf<Int>()
        for ((sessionId, effect) in sessionEffects) {
            val (hasControl, preEqVerified) = effect.verify(shouldBeEnabled = true)
            if (!hasControl || !preEqVerified) {
                sessionsToRecreate += sessionId
            }
        }
        sessionsToRecreate.forEach { sessionId ->
            sessionEffects.remove(sessionId)?.release()
        }

        return applyActiveEffects(onControlOrEnableLost)
    }

    fun onCallModeEnded(
        route: RoutedMediaOutput,
        onControlOrEnableLost: (Int) -> Unit,
    ): EqualizerRuntimeStatus {
        currentRoute = route
        val shouldApply = EqEngine.shouldApplyEffect(latestConfig, latestAirPodsConnected)
        if (!shouldApply) {
            releaseAllEffects()
            return buildStatus(shouldApply = false, globalAttemptFailed = false)
        }
        releaseGlobalEffect()
        return applyActiveEffects(onControlOrEnableLost)
    }

    fun reattach(
        config: EqConfig = latestConfig,
        isAirPodsConnected: Boolean = latestAirPodsConnected,
        route: RoutedMediaOutput,
        onControlOrEnableLost: (Int) -> Unit,
    ): EqualizerRuntimeStatus {
        latestConfig = config
        latestAirPodsConnected = isAirPodsConnected
        currentRoute = route
        openSessions.clear()
        releaseAllEffects()
        return evaluateAndApply(onControlOrEnableLost)
    }

    fun onControlOrEnableLost(
        sessionId: Int,
        route: RoutedMediaOutput,
        onControlOrEnableLost: (Int) -> Unit,
    ): EqualizerRuntimeStatus? {
        currentRoute = route
        val shouldApply = EqEngine.shouldApplyEffect(latestConfig, latestAirPodsConnected)
        if (!shouldApply) return null

        val shouldBeEnabled = if (sessionId == EQ_GLOBAL_SESSION_ID) {
            shouldEnableGlobalEffect(shouldApply = true, activeSessionCount = sessionEffects.size)
        } else {
            sessionId in sessionEffects
        }
        if (!shouldBeEnabled) return null

        val now = clockMs()
        if (!shouldApplyControlReclaim(now, lastControlReclaimMs)) {
            return null
        }
        lastControlReclaimMs = now

        if (sessionId == EQ_GLOBAL_SESSION_ID) {
            val existing = globalEffect
            val reclaimedInPlace = existing != null && run {
                val res = existing.apply(latestConfig, shouldBeEnabled = true)
                res.success && res.hasControl && res.preEqVerified
            }
            if (!reclaimedInPlace) {
                releaseGlobalEffect()
            }
        } else {
            val existing = sessionEffects[sessionId]
            val reclaimedInPlace = existing != null && run {
                val res = existing.apply(latestConfig, shouldBeEnabled = true)
                res.success && res.hasControl && res.preEqVerified
            }
            if (!reclaimedInPlace) {
                sessionEffects.remove(sessionId)?.release()
            }
        }

        return applyActiveEffects(onControlOrEnableLost)
    }

    fun release(): EqualizerRuntimeStatus {
        openSessions.clear()
        releaseAllEffects()
        latestConfig = latestConfig.copy(enabled = false)
        return buildStatus(shouldApply = false, globalAttemptFailed = false)
    }

    private fun updateTrackedSessions(snapshot: Map<Int, String>) {
        val validIds = LinkedHashSet<Int>()
        for ((sessionId, pkg) in snapshot) {
            if (!shouldTrackAudioSession(sessionId, pkg, ownPackageName)) continue
            validIds.add(sessionId)
            if (sessionId !in openSessions) {
                while (openSessions.size >= EQ_MAX_CONCURRENT_SESSIONS) {
                    val oldestId = openSessions.keys.first()
                    openSessions.remove(oldestId)
                    sessionEffects.remove(oldestId)?.release()
                }
            }
            openSessions[sessionId] = pkg
        }
        val closedIds = openSessions.keys.filter { it !in validIds }
        closedIds.forEach { closedId ->
            openSessions.remove(closedId)
            sessionEffects.remove(closedId)?.release()
        }
    }

    private fun evaluateAndApply(onControlOrEnableLost: (Int) -> Unit): EqualizerRuntimeStatus {
        val shouldApply = EqEngine.shouldApplyEffect(latestConfig, latestAirPodsConnected)
        if (!shouldApply) {
            releaseAllEffects()
            return buildStatus(shouldApply = false, globalAttemptFailed = false)
        }
        return applyActiveEffects(onControlOrEnableLost)
    }

    private fun applyActiveEffects(onControlOrEnableLost: (Int) -> Unit): EqualizerRuntimeStatus {
        val staleIds = sessionEffects.keys.filter { it !in openSessions }
        staleIds.forEach { staleId ->
            sessionEffects.remove(staleId)?.release()
        }

        val deadSessions = mutableListOf<Int>()
        for (sessionId in openSessions.keys.toList()) {
            val existing = sessionEffects[sessionId]
            if (existing != null) {
                val res = existing.apply(latestConfig, shouldBeEnabled = true)
                if (!res.success) {
                    sessionEffects.remove(sessionId)?.release()
                    val recreated = effectFactory.create(
                        sessionId = sessionId,
                        config = latestConfig,
                        shouldBeEnabled = true,
                        onControlOrEnableLost = onControlOrEnableLost,
                    )
                    if (recreated != null) {
                        sessionEffects[sessionId] = recreated
                    } else {
                        deadSessions += sessionId
                    }
                }
            } else {
                val created = effectFactory.create(
                    sessionId = sessionId,
                    config = latestConfig,
                    shouldBeEnabled = true,
                    onControlOrEnableLost = onControlOrEnableLost,
                )
                if (created != null) {
                    sessionEffects[sessionId] = created
                } else {
                    deadSessions += sessionId
                }
            }
        }
        deadSessions.forEach { deadId ->
            openSessions.remove(deadId)
            onDeadSession(deadId)
        }

        val activeSessionCount = sessionEffects.size
        val enableGlobal = shouldEnableGlobalEffect(
            shouldApply = true,
            activeSessionCount = activeSessionCount,
        )

        // Anti-double-EQ: global mix effect stays bypassed whenever any per-session effect is active.
        // Never stick a permanent global failure flag; retry cleanly on every apply/route/playback event.
        var globalAttemptFailed = false
        val existingGlobal = globalEffect
        if (existingGlobal != null) {
            val res = existingGlobal.apply(latestConfig, shouldBeEnabled = enableGlobal)
            if (!res.success) {
                releaseGlobalEffect()
                val recreated = effectFactory.create(
                    sessionId = EQ_GLOBAL_SESSION_ID,
                    config = latestConfig,
                    shouldBeEnabled = enableGlobal,
                    onControlOrEnableLost = onControlOrEnableLost,
                )
                if (recreated != null) {
                    globalEffect = recreated
                    globalCreatedRoute = currentRoute
                } else {
                    globalAttemptFailed = true
                }
            }
        } else {
            val createdGlobal = effectFactory.create(
                sessionId = EQ_GLOBAL_SESSION_ID,
                config = latestConfig,
                shouldBeEnabled = enableGlobal,
                onControlOrEnableLost = onControlOrEnableLost,
            )
            if (createdGlobal != null) {
                globalEffect = createdGlobal
                globalCreatedRoute = currentRoute
            } else {
                globalAttemptFailed = true
            }
        }

        return buildStatus(
            shouldApply = true,
            globalAttemptFailed = globalAttemptFailed,
        )
    }

    private fun releaseGlobalEffect() {
        globalEffect?.release()
        globalEffect = null
        globalCreatedRoute = null
    }

    private fun releaseAllEffects() {
        releaseGlobalEffect()
        sessionEffects.values.forEach { it.release() }
        sessionEffects.clear()
    }

    private fun buildStatus(
        shouldApply: Boolean,
        globalAttemptFailed: Boolean,
    ): EqualizerRuntimeStatus {
        val activeSessionCount = sessionEffects.size
        val status = resolveAttachmentStatus(
            enabled = latestConfig.enabled,
            shouldApply = shouldApply,
            hasGlobalCreated = globalEffect != null,
            activeSessionCount = activeSessionCount,
            globalFailed = globalAttemptFailed,
        )
        val hasControl = when {
            !shouldApply -> false
            activeSessionCount > 0 -> sessionEffects.values.any { it.lastHasControl }
            else -> globalEffect?.lastHasControl == true
        }
        val preEqVerified = when {
            !shouldApply -> false
            activeSessionCount > 0 -> sessionEffects.values.any { it.lastPreEqVerified }
            else -> globalEffect?.lastPreEqVerified == true
        }
        val activePackages = sessionEffects.keys
            .mapNotNull { id -> openSessions[id]?.takeIf { it.isNotBlank() } }
            .distinct()

        return EqualizerRuntimeStatus(
            attachmentStatus = status,
            activeSessionCount = activeSessionCount,
            hasControl = hasControl,
            preEqVerified = preEqVerified,
            routedOutputLabel = currentRoute.label,
            activeSessionPackages = activePackages,
            isBluetoothMediaRouted = currentRoute.isBluetoothMedia,
        )
    }
}

/**
 * Auto Hybrid Android [DynamicsProcessing] 10-band equalizer controller tuned for Pixel Android 15–17
 * AIDL audio HAL and Bluetooth A2DP output routing.
 *
 * - Always-on session tracking via [AudioEffectSessionRegistry] + dynamic receiver from `init`.
 * - All DSP lifecycle and parameter calls serialized off the main thread on `HandlerThread("PixelPodsEq")`.
 * - Priority `Int.MAX_VALUE`, 10-band Pre-EQ + neutral 1-band MBC passthrough + limiter + 10 ms frame duration.
 * - Automatic session-0 recreation on Bluetooth route changes, media playback start, call end, and control loss.
 * - No sticky global failure latch; falls back to legacy [Equalizer] only if [DynamicsProcessing] construction throws.
 */
class AndroidDynamicsEqController(
    context: Context,
) : EqualizerPort {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val requestLock = Any()

    private val workerThread = HandlerThread("PixelPodsEq").apply { start() }
    private val workerHandler = Handler(workerThread.looper)
    private val workerExecutor = Executor { runnable ->
        if (!released) {
            workerHandler.post(runnable)
        }
    }

    private val _status = MutableStateFlow(EqualizerRuntimeStatus())
    override val status: StateFlow<EqualizerRuntimeStatus> = _status.asStateFlow()

    @Volatile
    private var released: Boolean = false

    private var pendingConfig: EqConfig = EqConfig()
    private var pendingAirPodsConnected: Boolean = false
    private var lastRequestedEnabled: Boolean = false
    private var lastRequestedConnected: Boolean = false
    private var lastRequestedOnlyAirPods: Boolean = true
    private var lastAudioMode: Int = audioManager?.mode ?: AudioManager.MODE_NORMAL

    private val mediaAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val effectFactory = EqEffectFactory { sessionId, config, shouldBeEnabled, onLost ->
        createManagedEffect(sessionId, config, shouldBeEnabled, onLost)
    }

    private val engine = EqAttachmentEngine(
        ownPackageName = appContext.packageName,
        effectFactory = effectFactory,
        onDeadSession = { deadId -> AudioEffectSessionRegistry.onSessionClosed(deadId) },
    )

    private val onControlOrEnableLost: (Int) -> Unit = { sessionId ->
        if (!released) {
            workerHandler.post {
                if (released) return@post
                val updated = engine.onControlOrEnableLost(
                    sessionId = sessionId,
                    route = queryRoutedMediaOutput(),
                    onControlOrEnableLost = onControlOrEnableLost,
                )
                if (updated != null) {
                    publishStatus(updated)
                }
            }
        }
    }

    private val syncRunnable = Runnable {
        if (released) return@Runnable
        val (config, connected) = synchronized(requestLock) {
            pendingConfig to pendingAirPodsConnected
        }
        val next = engine.sync(
            config = config,
            isAirPodsConnected = connected,
            route = queryRoutedMediaOutput(),
            onControlOrEnableLost = onControlOrEnableLost,
        )
        publishStatus(next)
    }

    private val registrySyncRunnable = Runnable {
        if (released) return@Runnable
        val next = engine.syncSessions(
            registrySnapshot = AudioEffectSessionRegistry.snapshot(),
            route = queryRoutedMediaOutput(),
            onControlOrEnableLost = onControlOrEnableLost,
        )
        publishStatus(next)
    }

    private val routeChangeRunnable = Runnable {
        if (released) return@Runnable
        val next = engine.onRouteChanged(
            newRoute = queryRoutedMediaOutput(),
            onControlOrEnableLost = onControlOrEnableLost,
        )
        publishStatus(next)
    }

    private val playbackVerifyFirstRunnable = Runnable {
        if (released) return@Runnable
        val next = engine.onPlaybackVerify(
            route = queryRoutedMediaOutput(),
            onControlOrEnableLost = onControlOrEnableLost,
        )
        publishStatus(next)
    }

    private val playbackVerifySecondRunnable = Runnable {
        if (released) return@Runnable
        val next = engine.onPlaybackVerify(
            route = queryRoutedMediaOutput(),
            onControlOrEnableLost = onControlOrEnableLost,
        )
        publishStatus(next)
    }

    private val callEndRecreateRunnable = Runnable {
        if (released) return@Runnable
        val next = engine.onCallModeEnded(
            route = queryRoutedMediaOutput(),
            onControlOrEnableLost = onControlOrEnableLost,
        )
        publishStatus(next)
    }

    private val reattachRunnable = Runnable {
        if (released) return@Runnable
        val (config, connected) = synchronized(requestLock) {
            pendingConfig to pendingAirPodsConnected
        }
        AudioEffectSessionRegistry.clear()
        workerHandler.removeCallbacks(registrySyncRunnable)
        val next = engine.reattach(
            config = config,
            isAirPodsConnected = connected,
            route = queryRoutedMediaOutput(),
            onControlOrEnableLost = onControlOrEnableLost,
        )
        publishStatus(next)
    }

    private val registryListener: () -> Unit = {
        if (!released) {
            workerHandler.removeCallbacks(registrySyncRunnable)
            workerHandler.post(registrySyncRunnable)
        }
    }

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            val sessionId = intent.getIntExtra(
                AudioEffect.EXTRA_AUDIO_SESSION,
                AudioEffect.ERROR_BAD_VALUE,
            )
            if (sessionId <= 0) return
            val packageName = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            when (action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                    AudioEffectSessionRegistry.onSessionOpened(sessionId, packageName)
                }

                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                    AudioEffectSessionRegistry.onSessionClosed(sessionId)
                }
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            scheduleRouteRefresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            scheduleRouteRefresh()
        }
    }

    private val audioPlaybackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            val hasMediaOrGame = configs.any { cfg ->
                val usage = cfg.audioAttributes.usage
                usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
            }
            if (hasMediaOrGame && !released) {
                workerHandler.removeCallbacks(playbackVerifyFirstRunnable)
                workerHandler.removeCallbacks(playbackVerifySecondRunnable)
                workerHandler.postDelayed(playbackVerifyFirstRunnable, EQ_PLAYBACK_VERIFY_FIRST_MS)
                workerHandler.postDelayed(playbackVerifySecondRunnable, EQ_PLAYBACK_VERIFY_SECOND_MS)
            }
        }
    }

    private val modeChangedListener = AudioManager.OnModeChangedListener { newMode ->
        val previous = lastAudioMode
        lastAudioMode = newMode
        if (newMode == AudioManager.MODE_NORMAL && isCallAudioMode(previous) && !released) {
            workerHandler.removeCallbacks(callEndRecreateRunnable)
            workerHandler.postDelayed(callEndRecreateRunnable, EQ_CALL_END_RECREATE_MS)
        }
    }

    private var receiverRegistered: Boolean = false
    private var callbacksRegistered: Boolean = false

    init {
        AudioEffectSessionRegistry.addListener(registryListener)
        registerDynamicSessionReceiver()
        registerAudioSystemCallbacks()

        // Seed initial route & any pre-existing sessions off the main thread.
        workerHandler.post(registrySyncRunnable)
    }

    override fun sync(config: EqConfig, isAirPodsConnected: Boolean) {
        if (released) return
        val urgent = synchronized(requestLock) {
            val structuralChange =
                config.enabled != lastRequestedEnabled ||
                    isAirPodsConnected != lastRequestedConnected ||
                    config.onlyWhenAirPodsConnected != lastRequestedOnlyAirPods
            pendingConfig = config
            pendingAirPodsConnected = isAirPodsConnected
            lastRequestedEnabled = config.enabled
            lastRequestedConnected = isAirPodsConnected
            lastRequestedOnlyAirPods = config.onlyWhenAirPodsConnected
            structuralChange
        }

        workerHandler.removeCallbacks(syncRunnable)
        if (urgent) {
            workerHandler.post(syncRunnable)
        } else {
            workerHandler.postDelayed(syncRunnable, EQ_SLIDER_COALESCE_MS)
        }
    }

    override fun reattach() {
        if (released) return
        workerHandler.removeCallbacks(syncRunnable)
        workerHandler.removeCallbacks(reattachRunnable)
        workerHandler.post(reattachRunnable)
    }

    override fun release() {
        if (released) return
        released = true
        AudioEffectSessionRegistry.removeListener(registryListener)
        unregisterDynamicSessionReceiver()
        unregisterAudioSystemCallbacks()

        workerHandler.removeCallbacksAndMessages(null)
        workerHandler.post {
            val status = engine.release()
            publishStatus(status)
            workerThread.quitSafely()
        }
    }

    private fun scheduleRouteRefresh() {
        if (released) return
        workerHandler.removeCallbacks(routeChangeRunnable)
        workerHandler.postDelayed(routeChangeRunnable, EQ_ROUTE_DEBOUNCE_MS)
    }

    private fun queryRoutedMediaOutput(): RoutedMediaOutput {
        val devices = runCatching {
            audioManager?.getAudioDevicesForAttributes(mediaAttributes).orEmpty()
        }.getOrDefault(emptyList())
        if (devices.isEmpty()) return RoutedMediaOutput()

        // Prefer a Bluetooth media output if multiple sink descriptors are returned.
        val chosen = devices.firstOrNull { classifyAudioDeviceType(it.type).second } ?: devices.first()
        val (label, isBluetoothMedia) = classifyAudioDeviceType(chosen.type)
        return RoutedMediaOutput(
            deviceId = chosen.id,
            deviceType = chosen.type,
            label = label,
            isBluetoothMedia = isBluetoothMedia,
        )
    }

    private fun createManagedEffect(
        sessionId: Int,
        config: EqConfig,
        shouldBeEnabled: Boolean,
        onControlOrEnableLost: (Int) -> Unit,
    ): ManagedEqEffect? {
        val dpResult = runCatching {
            DynamicsProcessing(EQ_EFFECT_PRIORITY, sessionId, buildDynamicsConfig(config))
        }
        val dp = dpResult.getOrNull()
        if (dp != null) {
            val handle = DynamicsProcessingHandle(sessionId, dp, onControlOrEnableLost)
            val applyResult = handle.apply(config, shouldBeEnabled)
            if (applyResult.success) {
                return handle
            }
            handle.release()
            return null
        }

        // Only fall back to legacy Equalizer when DynamicsProcessing constructor itself threw.
        val legacyEq = runCatching {
            Equalizer(EQ_EFFECT_PRIORITY, sessionId)
        }.getOrNull() ?: return null

        val fallback = LegacyEqualizerHandle(sessionId, legacyEq, onControlOrEnableLost)
        val applyResult = fallback.apply(config, shouldBeEnabled)
        if (applyResult.success) {
            return fallback
        }
        fallback.release()
        return null
    }

    private fun registerDynamicSessionReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        receiverRegistered = runCatching {
            ContextCompat.registerReceiver(
                appContext,
                sessionReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            true
        }.getOrDefault(false)
    }

    private fun unregisterDynamicSessionReceiver() {
        if (!receiverRegistered) return
        receiverRegistered = false
        runCatching { appContext.unregisterReceiver(sessionReceiver) }
    }

    private fun registerAudioSystemCallbacks() {
        if (callbacksRegistered) return
        val manager = audioManager ?: return
        runCatching { manager.registerAudioDeviceCallback(audioDeviceCallback, workerHandler) }
        runCatching { manager.registerAudioPlaybackCallback(audioPlaybackCallback, workerHandler) }
        runCatching { manager.addOnModeChangedListener(workerExecutor, modeChangedListener) }
        callbacksRegistered = true
    }

    private fun unregisterAudioSystemCallbacks() {
        if (!callbacksRegistered) return
        callbacksRegistered = false
        val manager = audioManager ?: return
        runCatching { manager.unregisterAudioDeviceCallback(audioDeviceCallback) }
        runCatching { manager.unregisterAudioPlaybackCallback(audioPlaybackCallback) }
        runCatching { manager.removeOnModeChangedListener(modeChangedListener) }
    }

    private fun publishStatus(next: EqualizerRuntimeStatus) {
        if (_status.value != next) {
            _status.value = next
        }
    }

    private class DynamicsProcessingHandle(
        override val sessionId: Int,
        private val dp: DynamicsProcessing,
        onControlOrEnableLost: (Int) -> Unit,
    ) : ManagedEqEffect {
        override var lastHasControl: Boolean = false
        override var lastPreEqVerified: Boolean = false

        init {
            runCatching {
                dp.setControlStatusListener { _, controlGranted ->
                    if (!controlGranted) {
                        onControlOrEnableLost(sessionId)
                    }
                }
                dp.setEnableStatusListener { _, enabled ->
                    if (!enabled) {
                        onControlOrEnableLost(sessionId)
                    }
                }
            }
        }

        override fun apply(config: EqConfig, shouldBeEnabled: Boolean): EqApplyResult =
            runCatching {
                val gains = EqEngine.sanitizeGains(config.bandGainsDb)
                val preampDb = EqEngine.effectivePreampDb(config)
                val limiter = buildLimiter(config.limiterEnabled)
                val mbc = buildNeutralMbc()

                for (ch in 0 until EQ_STEREO_CHANNEL_COUNT) {
                    dp.setInputGainbyChannel(ch, preampDb)
                    val preEq = DynamicsProcessing.Eq(true, true, EQ_BAND_COUNT).apply {
                        for (i in 0 until EQ_BAND_COUNT) {
                            setBand(i, DynamicsProcessing.EqBand(true, EQ_UPPER_CUTOFFS_HZ[i], gains[i]))
                        }
                    }
                    dp.setPreEqByChannelIndex(ch, preEq)
                    dp.setMbcByChannelIndex(ch, mbc)
                    dp.setLimiterByChannelIndex(ch, limiter)
                }

                val enabledResult = dp.setEnabled(shouldBeEnabled)
                val hasControl = runCatching { dp.hasControl() }.getOrDefault(false)
                val preEqVerified = if (shouldBeEnabled) {
                    runCatching { dp.getPreEqByChannelIndex(0).isEnabled }.getOrDefault(false)
                } else {
                    false
                }
                lastHasControl = hasControl
                lastPreEqVerified = preEqVerified
                EqApplyResult(
                    success = enabledResult == AudioEffect.SUCCESS,
                    hasControl = hasControl,
                    preEqVerified = preEqVerified,
                )
            }.getOrElse {
                lastHasControl = false
                lastPreEqVerified = false
                EqApplyResult(success = false, hasControl = false, preEqVerified = false)
            }

        override fun verify(shouldBeEnabled: Boolean): Pair<Boolean, Boolean> {
            val hasControl = runCatching { dp.hasControl() }.getOrDefault(false)
            val preEqVerified = if (shouldBeEnabled) {
                runCatching {
                    dp.enabled && dp.getPreEqByChannelIndex(0).isEnabled
                }.getOrDefault(false)
            } else {
                false
            }
            lastHasControl = hasControl
            lastPreEqVerified = preEqVerified
            return hasControl to preEqVerified
        }

        override fun release() {
            runCatching { dp.setControlStatusListener(null) }
            runCatching { dp.setEnableStatusListener(null) }
            runCatching { dp.enabled = false }
            runCatching { dp.release() }
        }
    }

    private class LegacyEqualizerHandle(
        override val sessionId: Int,
        private val eq: Equalizer,
        onControlOrEnableLost: (Int) -> Unit,
    ) : ManagedEqEffect {
        override var lastHasControl: Boolean = false
        override var lastPreEqVerified: Boolean = false

        init {
            runCatching {
                eq.setControlStatusListener { _, controlGranted ->
                    if (!controlGranted) {
                        onControlOrEnableLost(sessionId)
                    }
                }
                eq.setEnableStatusListener { _, enabled ->
                    if (!enabled) {
                        onControlOrEnableLost(sessionId)
                    }
                }
            }
        }

        override fun apply(config: EqConfig, shouldBeEnabled: Boolean): EqApplyResult =
            runCatching {
                val bandCount = eq.numberOfBands.toInt().coerceAtLeast(0)
                val range = eq.bandLevelRange
                if (bandCount > 0 && range.size >= 2) {
                    val centerFreqsMilliHz = IntArray(bandCount) { idx ->
                        eq.getCenterFreq(idx.toShort())
                    }
                    val mappedLevels = map10BandGainsToLegacyBands(
                        gains10 = config.bandGainsDb,
                        centerFreqsMilliHz = centerFreqsMilliHz,
                        minLevelMb = range[0],
                        maxLevelMb = range[1],
                    )
                    for (i in 0 until bandCount) {
                        eq.setBandLevel(i.toShort(), mappedLevels[i])
                    }
                }
                val enabledResult = eq.setEnabled(shouldBeEnabled)
                val hasControl = runCatching { eq.hasControl() }.getOrDefault(false)
                val verified = if (shouldBeEnabled) {
                    runCatching { eq.enabled }.getOrDefault(false)
                } else {
                    false
                }
                lastHasControl = hasControl
                lastPreEqVerified = verified
                EqApplyResult(
                    success = enabledResult == AudioEffect.SUCCESS,
                    hasControl = hasControl,
                    preEqVerified = verified,
                )
            }.getOrElse {
                lastHasControl = false
                lastPreEqVerified = false
                EqApplyResult(success = false, hasControl = false, preEqVerified = false)
            }

        override fun verify(shouldBeEnabled: Boolean): Pair<Boolean, Boolean> {
            val hasControl = runCatching { eq.hasControl() }.getOrDefault(false)
            val verified = if (shouldBeEnabled) {
                runCatching { eq.enabled }.getOrDefault(false)
            } else {
                false
            }
            lastHasControl = hasControl
            lastPreEqVerified = verified
            return hasControl to verified
        }

        override fun release() {
            runCatching { eq.setControlStatusListener(null) }
            runCatching { eq.setEnableStatusListener(null) }
            runCatching { eq.enabled = false }
            runCatching { eq.release() }
        }
    }

    private companion object {
        const val LIMITER_LINK_GROUP = 0
        const val LIMITER_ATTACK_MS = 1.0f
        const val LIMITER_RELEASE_MS = 60.0f
        const val LIMITER_RATIO = 10.0f
        const val LIMITER_THRESHOLD_DB = -0.5f
        const val LIMITER_POST_GAIN_DB = 0.0f

        const val MBC_PASSTHROUGH_CUTOFF_HZ = 20_000f
        const val MBC_PASSTHROUGH_ATTACK_MS = 1f
        const val MBC_PASSTHROUGH_RELEASE_MS = 100f
        const val MBC_PASSTHROUGH_RATIO = 1f
        const val MBC_PASSTHROUGH_THRESHOLD_DB = 0f
        const val MBC_PASSTHROUGH_KNEE_DB = 0f
        const val MBC_PASSTHROUGH_NOISE_GATE_DB = -120f
        const val MBC_PASSTHROUGH_EXPANDER_RATIO = 1f
        const val MBC_PASSTHROUGH_PRE_GAIN_DB = 0f
        const val MBC_PASSTHROUGH_POST_GAIN_DB = 0f

        fun buildDynamicsConfig(config: EqConfig): DynamicsProcessing.Config {
            val gains = EqEngine.sanitizeGains(config.bandGainsDb)
            val preEq = DynamicsProcessing.Eq(true, true, EQ_BAND_COUNT).apply {
                for (i in 0 until EQ_BAND_COUNT) {
                    setBand(i, DynamicsProcessing.EqBand(true, EQ_UPPER_CUTOFFS_HZ[i], gains[i]))
                }
            }
            return DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                EQ_STEREO_CHANNEL_COUNT,
                true,
                EQ_BAND_COUNT,
                true,
                1,
                false,
                0,
                true,
            )
                .setPreferredFrameDuration(EQ_PREFERRED_FRAME_DURATION_MS)
                .setInputGainAllChannelsTo(EqEngine.effectivePreampDb(config))
                .setPreEqAllChannelsTo(preEq)
                .setMbcAllChannelsTo(buildNeutralMbc())
                .setLimiterAllChannelsTo(buildLimiter(config.limiterEnabled))
                .build()
        }

        fun buildNeutralMbcBand(): DynamicsProcessing.MbcBand =
            DynamicsProcessing.MbcBand(
                false,
                MBC_PASSTHROUGH_CUTOFF_HZ,
                MBC_PASSTHROUGH_ATTACK_MS,
                MBC_PASSTHROUGH_RELEASE_MS,
                MBC_PASSTHROUGH_RATIO,
                MBC_PASSTHROUGH_THRESHOLD_DB,
                MBC_PASSTHROUGH_KNEE_DB,
                MBC_PASSTHROUGH_NOISE_GATE_DB,
                MBC_PASSTHROUGH_EXPANDER_RATIO,
                MBC_PASSTHROUGH_PRE_GAIN_DB,
                MBC_PASSTHROUGH_POST_GAIN_DB,
            )

        fun buildNeutralMbc(): DynamicsProcessing.Mbc =
            DynamicsProcessing.Mbc(true, false, 1).apply {
                setBand(0, buildNeutralMbcBand())
            }

        fun buildLimiter(enabled: Boolean): DynamicsProcessing.Limiter =
            DynamicsProcessing.Limiter(
                true,
                enabled,
                LIMITER_LINK_GROUP,
                LIMITER_ATTACK_MS,
                LIMITER_RELEASE_MS,
                LIMITER_RATIO,
                LIMITER_THRESHOLD_DB,
                LIMITER_POST_GAIN_DB,
            )
    }
}
