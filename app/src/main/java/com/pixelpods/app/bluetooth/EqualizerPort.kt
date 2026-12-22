package com.pixelpods.app.bluetooth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import com.pixelpods.app.model.EQ_BAND_COUNT
import com.pixelpods.app.model.EQ_UPPER_CUTOFFS_HZ
import com.pixelpods.app.model.EqAttachmentStatus
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.protocol.EqEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EqualizerRuntimeStatus(
    val attachmentStatus: EqAttachmentStatus = EqAttachmentStatus.INACTIVE,
    val activeSessionCount: Int = 0,
)

interface EqualizerPort {
    val status: StateFlow<EqualizerRuntimeStatus>
    fun sync(config: EqConfig, isAirPodsConnected: Boolean)
    fun release()
}

internal fun resolveAttachmentStatus(
    enabled: Boolean,
    shouldApply: Boolean,
    hasGlobalCreated: Boolean,
    activeSessionCount: Int,
    globalFailed: Boolean,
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

/**
 * Auto Hybrid Android [DynamicsProcessing] equalizer controller.
 *
 * - Zero extra manifest permissions required.
 * - Registers the audio-session [BroadcastReceiver] only while EQ is enabled.
 * - Releases all DSP instances immediately whenever [EqEngine.shouldApplyEffect] is false
 *   so Pixel speakers and battery incur zero overhead.
 * - Anti-double-EQ: when one or more external app audio sessions are active, per-session
 *   effects are enabled while the global output-mix effect (session 0) is bypassed (`enabled = false`);
 *   when no external sessions are open, the global mix effect takes over seamlessly.
 */
class AndroidDynamicsEqController(
    context: Context,
) : EqualizerPort {

    private val appContext = context.applicationContext
    private val lock = Any()

    private val _status = MutableStateFlow(EqualizerRuntimeStatus())
    override val status: StateFlow<EqualizerRuntimeStatus> = _status.asStateFlow()

    private var latestConfig: EqConfig = EqConfig()
    private var latestAirPodsConnected: Boolean = false
    private var receiverRegistered: Boolean = false

    private val openSessionIds = LinkedHashSet<Int>()
    private val sessionEffects = LinkedHashMap<Int, DynamicsProcessing>()
    private var globalEffect: DynamicsProcessing? = null
    private var globalFailed: Boolean = false

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action ?: return
            val sessionId = intent.getIntExtra(
                AudioEffect.EXTRA_AUDIO_SESSION,
                AudioEffect.ERROR_BAD_VALUE,
            )
            val packageName = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            if (!shouldTrackAudioSession(sessionId, packageName, appContext.packageName)) {
                return
            }

            synchronized(lock) {
                if (!latestConfig.enabled) return
                when (action) {
                    AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                        if (sessionId !in openSessionIds) {
                            while (openSessionIds.size >= MAX_CONCURRENT_SESSIONS) {
                                val oldestId = openSessionIds.first()
                                openSessionIds.remove(oldestId)
                                sessionEffects.remove(oldestId)?.let(::releaseSafely)
                            }
                            openSessionIds.add(sessionId)
                        }
                        if (EqEngine.shouldApplyEffect(latestConfig, latestAirPodsConnected)) {
                            applyActiveEffectsLocked(latestConfig)
                        }
                    }

                    AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                        openSessionIds.remove(sessionId)
                        sessionEffects.remove(sessionId)?.let(::releaseSafely)
                        if (EqEngine.shouldApplyEffect(latestConfig, latestAirPodsConnected)) {
                            applyActiveEffectsLocked(latestConfig)
                        }
                    }
                }
            }
        }
    }

    override fun sync(config: EqConfig, isAirPodsConnected: Boolean) {
        synchronized(lock) {
            latestConfig = config
            latestAirPodsConnected = isAirPodsConnected

            if (config.enabled) {
                registerSessionReceiverLocked()
            } else {
                unregisterSessionReceiverLocked()
                openSessionIds.clear()
            }

            val shouldApply = EqEngine.shouldApplyEffect(config, isAirPodsConnected)
            if (!shouldApply) {
                releaseAllEffectsLocked()
                publishStatusLocked(
                    enabled = config.enabled,
                    shouldApply = false,
                    hasGlobalCreated = false,
                    activeSessionCount = 0,
                    globalFailed = false,
                )
                return
            }

            applyActiveEffectsLocked(config)
        }
    }

    override fun release() {
        synchronized(lock) {
            unregisterSessionReceiverLocked()
            openSessionIds.clear()
            releaseAllEffectsLocked()
            latestConfig = latestConfig.copy(enabled = false)
            _status.value = EqualizerRuntimeStatus(
                attachmentStatus = EqAttachmentStatus.INACTIVE,
                activeSessionCount = 0,
            )
        }
    }

    private fun applyActiveEffectsLocked(config: EqConfig) {
        // Release any per-session effect whose session has already closed.
        val staleIds = sessionEffects.keys.filter { it !in openSessionIds }
        staleIds.forEach { staleId ->
            sessionEffects.remove(staleId)?.let(::releaseSafely)
        }

        // Attach or update in-place for every open external app session.
        val deadSessions = mutableListOf<Int>()
        for (sessionId in openSessionIds) {
            val existing = sessionEffects[sessionId]
            if (existing != null) {
                if (!applyParametersInPlace(existing, config, shouldBeEnabled = true)) {
                    sessionEffects.remove(sessionId)?.let(::releaseSafely)
                    deadSessions += sessionId
                }
            } else {
                val created = createEffect(sessionId, config, shouldBeEnabled = true)
                if (created != null) {
                    sessionEffects[sessionId] = created
                } else {
                    deadSessions += sessionId
                }
            }
        }
        deadSessions.forEach { openSessionIds.remove(it) }

        val activeSessionCount = sessionEffects.size
        val enableGlobal = shouldEnableGlobalEffect(
            shouldApply = true,
            activeSessionCount = activeSessionCount,
        )

        // Anti-double-EQ: global mix effect stays bypassed whenever any per-session effect is active.
        val existingGlobal = globalEffect
        if (existingGlobal != null) {
            if (!applyParametersInPlace(existingGlobal, config, shouldBeEnabled = enableGlobal)) {
                releaseSafely(existingGlobal)
                globalEffect = null
                globalFailed = true
            }
        } else if (!globalFailed) {
            val createdGlobal = createEffect(GLOBAL_SESSION_ID, config, shouldBeEnabled = enableGlobal)
            if (createdGlobal != null) {
                globalEffect = createdGlobal
            } else {
                globalFailed = true
            }
        }

        publishStatusLocked(
            enabled = config.enabled,
            shouldApply = true,
            hasGlobalCreated = globalEffect != null,
            activeSessionCount = activeSessionCount,
            globalFailed = globalFailed,
        )
    }

    private fun createEffect(
        sessionId: Int,
        config: EqConfig,
        shouldBeEnabled: Boolean,
    ): DynamicsProcessing? {
        val effect = runCatching {
            DynamicsProcessing(EFFECT_PRIORITY, sessionId, buildConfig(config))
        }.getOrNull() ?: return null

        val applied = applyParametersInPlace(effect, config, shouldBeEnabled)
        if (!applied) {
            releaseSafely(effect)
            return null
        }
        return effect
    }

    private fun buildConfig(config: EqConfig): DynamicsProcessing.Config {
        val gains = EqEngine.sanitizeGains(config.bandGainsDb)
        val preEq = DynamicsProcessing.Eq(true, true, EQ_BAND_COUNT).apply {
            for (i in 0 until EQ_BAND_COUNT) {
                setBand(i, DynamicsProcessing.EqBand(true, EQ_UPPER_CUTOFFS_HZ[i], gains[i]))
            }
        }
        val limiter = buildLimiter(config.limiterEnabled)
        return DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            STEREO_CHANNEL_COUNT,
            true,
            EQ_BAND_COUNT,
            false,
            0,
            false,
            0,
            true,
        )
            .setInputGainAllChannelsTo(EqEngine.effectivePreampDb(config))
            .setPreEqAllChannelsTo(preEq)
            .setLimiterAllChannelsTo(limiter)
            .build()
    }

    private fun applyParametersInPlace(
        effect: DynamicsProcessing,
        config: EqConfig,
        shouldBeEnabled: Boolean,
    ): Boolean = runCatching {
        val gains = EqEngine.sanitizeGains(config.bandGainsDb)
        effect.setInputGainAllChannelsTo(EqEngine.effectivePreampDb(config))
        for (i in 0 until EQ_BAND_COUNT) {
            effect.setPreEqBandAllChannelsTo(
                i,
                DynamicsProcessing.EqBand(true, EQ_UPPER_CUTOFFS_HZ[i], gains[i]),
            )
        }
        effect.setLimiterAllChannelsTo(buildLimiter(config.limiterEnabled))
        effect.setEnabled(shouldBeEnabled) == AudioEffect.SUCCESS
    }.getOrDefault(false)

    private fun buildLimiter(enabled: Boolean): DynamicsProcessing.Limiter =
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

    private fun registerSessionReceiverLocked() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        val registered = runCatching {
            appContext.registerReceiver(sessionReceiver, filter, Context.RECEIVER_EXPORTED)
            true
        }.getOrDefault(false)
        receiverRegistered = registered
    }

    private fun unregisterSessionReceiverLocked() {
        if (!receiverRegistered) return
        receiverRegistered = false
        runCatching { appContext.unregisterReceiver(sessionReceiver) }
    }

    private fun releaseAllEffectsLocked() {
        globalEffect?.let(::releaseSafely)
        globalEffect = null
        globalFailed = false
        sessionEffects.values.forEach(::releaseSafely)
        sessionEffects.clear()
    }

    private fun releaseSafely(effect: DynamicsProcessing) {
        runCatching { effect.enabled = false }
        runCatching { effect.release() }
    }

    private fun publishStatusLocked(
        enabled: Boolean,
        shouldApply: Boolean,
        hasGlobalCreated: Boolean,
        activeSessionCount: Int,
        globalFailed: Boolean,
    ) {
        val next = EqualizerRuntimeStatus(
            attachmentStatus = resolveAttachmentStatus(
                enabled = enabled,
                shouldApply = shouldApply,
                hasGlobalCreated = hasGlobalCreated,
                activeSessionCount = activeSessionCount,
                globalFailed = globalFailed,
            ),
            activeSessionCount = activeSessionCount,
        )
        if (_status.value != next) {
            _status.value = next
        }
    }

    private companion object {
        const val EFFECT_PRIORITY = 0
        const val GLOBAL_SESSION_ID = 0
        const val STEREO_CHANNEL_COUNT = 2
        const val MAX_CONCURRENT_SESSIONS = 8
        const val LIMITER_LINK_GROUP = 0
        const val LIMITER_ATTACK_MS = 1.0f
        const val LIMITER_RELEASE_MS = 60.0f
        const val LIMITER_RATIO = 10.0f
        const val LIMITER_THRESHOLD_DB = -0.5f
        const val LIMITER_POST_GAIN_DB = 0.0f
    }
}
