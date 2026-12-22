package com.pixelpods.app.bluetooth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Thread-safe process-wide registry of external app audio effect control sessions.
 *
 * Fed both by the manifest-registered [AudioEffectSessionReceiver] and the always-active dynamic
 * receiver inside [AndroidDynamicsEqController], so music apps that started playing before the
 * user enabled EQ are still tracked accurately.
 */
object AudioEffectSessionRegistry {
    private val sessions = ConcurrentHashMap<Int, String>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun onSessionOpened(sessionId: Int, packageName: String?): Boolean {
        if (sessionId <= 0) return false
        val normalized = packageName?.trim().orEmpty()
        val previous = sessions.put(sessionId, normalized)
        if (previous == normalized) return false
        notifyListeners()
        return true
    }

    fun onSessionClosed(sessionId: Int): Boolean {
        if (sessionId <= 0) return false
        sessions.remove(sessionId) ?: return false
        notifyListeners()
        return true
    }

    fun snapshot(): Map<Int, String> = HashMap(sessions)

    fun clear() {
        val hadEntries = sessions.isNotEmpty()
        sessions.clear()
        if (hadEntries) {
            notifyListeners()
        }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    internal fun clearForTesting() {
        sessions.clear()
        listeners.clear()
    }

    private fun notifyListeners() {
        listeners.forEach { listener ->
            runCatching { listener() }
        }
    }
}

/**
 * Manifest-registered receiver for system-wide audio effect control session broadcasts.
 * Keeps [AudioEffectSessionRegistry] up to date for media players such as Spotify, YouTube Music,
 * Poweramp, and Tidal.
 */
class AudioEffectSessionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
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
