package com.pixelpods.app.bluetooth

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.pixelpods.app.BuildConfig
import com.pixelpods.app.model.LogDirection
import com.pixelpods.app.protocol.AapEvent
import com.pixelpods.app.protocol.AapPackets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

interface AapListener {
    fun onConnecting()
    fun onConnected(strategy: String)
    fun onDisconnected(error: String?)
    fun onEvent(event: AapEvent)
    fun onLog(direction: LogDirection, summary: String, hex: String = "")
}

/**
 * Owns the Classic L2CAP (PSM 0x1001) socket lifecycle, serialized writes, and Android 17-safe
 * InputStream read loop (-1 EOF check).
 */
class AapConnectionManager(
    private val context: Context,
    private val listener: AapListener,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    @Volatile
    private var socket: BluetoothSocket? = null
    private var connectionJob: Job? = null

    val isConnected: Boolean
        get() = socket?.isConnected == true

    fun connect(device: BluetoothDevice) {
        if (!BluetoothPermissions.hasConnect(context)) {
            listener.onDisconnected("Missing BLUETOOTH_CONNECT permission")
            return
        }
        connectionJob?.cancel()
        closeSocketQuietly()

        connectionJob = scope.launch {
            listener.onConnecting()
            val masked = BluetoothPermissions.redactAddress(device.address, BuildConfig.DEBUG)
            listener.onLog(LogDirection.SYS, "Opening Classic L2CAP PSM 0x1001 to $masked")

            when (val opened = L2capSocketOpener.openClassicL2cap(context, device)) {
                is L2capOpenResult.Failure -> {
                    listener.onLog(LogDirection.ERR, "L2CAP open failed: ${opened.reason}")
                    listener.onDisconnected(opened.reason)
                }

                is L2capOpenResult.Success -> {
                    socket = opened.socket
                    listener.onLog(LogDirection.SYS, "Connected via ${opened.strategy}")
                    listener.onConnected(opened.strategy)
                    sendInitSequence()
                    readLoop(opened.socket)
                }
            }
        }
    }

    fun disconnect(reason: String? = null) {
        connectionJob?.cancel()
        connectionJob = null
        closeSocketQuietly()
        listener.onDisconnected(reason)
    }

    suspend fun sendPacket(bytes: ByteArray, description: String): Boolean = withContext(Dispatchers.IO) {
        val activeSocket = socket ?: return@withContext false
        if (!activeSocket.isConnected) return@withContext false

        writeMutex.withLock {
            try {
                activeSocket.outputStream.write(bytes)
                activeSocket.outputStream.flush()
                listener.onLog(LogDirection.TX, description, AapPackets.toHexString(bytes))
                true
            } catch (e: IOException) {
                listener.onLog(LogDirection.ERR, "Write failed ($description): ${e.message}")
                false
            }
        }
    }

    suspend fun sendInitSequence() {
        sendPacket(AapPackets.handshake(), "Handshake")
        delay(150)
        sendPacket(AapPackets.enableFeatures(), "Enable Features")
        delay(100)
        sendPacket(AapPackets.requestNotifications(), "Request Notifications")
    }

    private suspend fun readLoop(activeSocket: BluetoothSocket) {
        val buffer = ByteArray(1024)
        var disconnectError: String? = null
        try {
            val input = activeSocket.inputStream
            while (scope.isActive && activeSocket.isConnected) {
                val bytesRead = input.read(buffer)
                // Android 17 returns -1 cleanly on socket close instead of only throwing IOException.
                if (bytesRead == -1) {
                    listener.onLog(LogDirection.SYS, "L2CAP stream reached EOF (-1)")
                    break
                }
                if (bytesRead > 0) {
                    val frame = buffer.copyOf(bytesRead)
                    val hex = AapPackets.toHexString(frame)
                    val event = AapPackets.parseInbound(frame)
                    listener.onLog(LogDirection.RX, describeEvent(event), hex)
                    listener.onEvent(event)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (ioe: IOException) {
            disconnectError = ioe.message ?: "L2CAP stream closed"
            listener.onLog(LogDirection.ERR, "L2CAP read ended: $disconnectError")
        } finally {
            closeSocketQuietly()
            listener.onDisconnected(disconnectError)
        }
    }

    private fun closeSocketQuietly() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun describeEvent(event: AapEvent): String = when (event) {
        AapEvent.HandshakeAck -> "Handshake Ack"
        is AapEvent.BatteryUpdate -> buildString {
            append("Battery L:")
            append(event.left?.level ?: "--")
            append("% R:")
            append(event.right?.level ?: "--")
            append("% C:")
            append(event.case?.level ?: "--")
            append('%')
        }
        is AapEvent.EarDetectionUpdate ->
            "Ear Detect primary=${event.primary.label}, secondary=${event.secondary.label}"
        is AapEvent.ControlSettingUpdate.Mode ->
            "Mode=${event.listeningMode.label}"
        is AapEvent.ControlSettingUpdate.OneBudAnc ->
            "One-Bud ANC=${event.enabled}"
        is AapEvent.ControlSettingUpdate.ConversationAwareness ->
            "Conversation Awareness=${event.enabled}"
        is AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel ->
            "Adaptive Level=${event.level}"
        is AapEvent.MetadataUpdate ->
            "Metadata (${event.strings.joinToString(", ")})"
        is AapEvent.RawUnknown -> "Unknown frame"
    }
}
