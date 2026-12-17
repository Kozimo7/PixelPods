package com.pixelpods.app.bluetooth

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.pixelpods.app.model.FindBudsTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.sin

interface FindBudsPort {
    fun play(target: FindBudsTarget, onFinished: () -> Unit)
    fun stop()
}

/**
 * Generates a gentle, localized stereo sonar chime (Left-only, Right-only, or Both)
 * over the active Bluetooth audio stream to help locate misplaced AirPods.
 */
class AndroidFindBudsPlayer : FindBudsPort {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val playSeq = AtomicLong(0)

    @Volatile
    private var playJob: Job? = null

    override fun play(target: FindBudsTarget, onFinished: () -> Unit) {
        val mySeq = playSeq.incrementAndGet()
        playJob?.cancel()
        playJob = scope.launch {
            val sampleRate = 44_100
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(4096)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuffer)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: run {
                if (playSeq.get() == mySeq) onFinished()
                return@launch
            }

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                if (playSeq.get() == mySeq) onFinished()
                return@launch
            }

            try {
                track.play()
                val leftGain = if (target == FindBudsTarget.LEFT || target == FindBudsTarget.BOTH) 0.55f else 0f
                val rightGain = if (target == FindBudsTarget.RIGHT || target == FindBudsTarget.BOTH) 0.55f else 0f
                val pcmChunk = ShortArray(2048 * 2) // 2048 stereo frames per chunk (~46 ms)
                val totalDurationFrames = sampleRate * 15
                var frameIndex = 0

                while (isActive && frameIndex < totalDurationFrames) {
                    for (i in 0 until 2048) {
                        val tFrame = frameIndex + i
                        val cycleFrame = tFrame % sampleRate // 1.0s cadence
                        val freq = when {
                            cycleFrame < (sampleRate * 0.14).toInt() -> 1760.0
                            cycleFrame in (sampleRate * 0.22).toInt() until (sampleRate * 0.38).toInt() -> 2349.0
                            else -> 0.0
                        }
                        val sample = if (freq > 0.0) {
                            (sin(2.0 * PI * freq * tFrame / sampleRate) * Short.MAX_VALUE).toInt()
                        } else {
                            0
                        }
                        pcmChunk[i * 2] = (sample * leftGain).toInt().toShort()
                        pcmChunk[i * 2 + 1] = (sample * rightGain).toInt().toShort()
                    }
                    track.write(pcmChunk, 0, pcmChunk.size)
                    frameIndex += 2048
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: RuntimeException) {
                // Audio HAL or focus loss during playback must not crash the app process.
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
                if (playSeq.get() == mySeq) {
                    onFinished()
                }
            }
        }
    }

    override fun stop() {
        playSeq.incrementAndGet()
        playJob?.cancel()
        playJob = null
    }
}
