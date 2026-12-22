package com.pixelpods.app.bluetooth

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.pixelpods.app.BuildConfig
import com.pixelpods.app.model.LogDirection
import com.pixelpods.app.protocol.AapPackets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

internal val L2CAP_RETRY_DELAYS_MS: LongArray = longArrayOf(450L, 900L)

internal suspend fun readL2capFrames(
    input: InputStream,
    shouldContinue: () -> Boolean,
    onFrame: suspend (ByteArray) -> Unit,
    onEof: suspend () -> Unit,
) {
    val buffer = ByteArray(1024)
    while (shouldContinue()) {
        val bytesRead = input.read(buffer)
        // Android 17 returns -1 cleanly on socket close instead of only throwing IOException.
        if (bytesRead == -1) {
            onEof()
            break
        }
        if (bytesRead > 0) {
            onFrame(buffer.copyOf(bytesRead))
        }
    }
}

internal suspend fun <T> openL2capWithRetry(
    retryDelaysMs: LongArray = L2CAP_RETRY_DELAYS_MS,
    shouldContinue: () -> Boolean,
    isSuccess: (T) -> Boolean,
    onRetryScheduled: suspend (attemptNumber: Int, delayMs: Long, lastResult: T) -> Unit = { _, _, _ -> },
    delayFn: suspend (Long) -> Unit = { delay(it) },
    attemptOpen: suspend () -> T,
): T {
    var result = attemptOpen()
    if (isSuccess(result)) return result

    for (index in retryDelaysMs.indices) {
        if (!shouldContinue()) return result
        val delayMs = retryDelaysMs[index]
        onRetryScheduled(index + 1, delayMs, result)
        delayFn(delayMs)
        if (!shouldContinue()) return result
        result = attemptOpen()
        if (isSuccess(result)) return result
    }
    return result
}

/**
 * Android Classic L2CAP (PSM 0x1001) transport adapter with generation-scoped socket lifecycle,
 * bounded cancellable open retry, serialized writes, and Android 17-safe InputStream read loop (-1 EOF exit).
 */
class AndroidL2capAapTransport(
    private val context: Context,
) : AapTransport {

    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val attemptSeq = AtomicLong(0)

    @Volatile
    private var currentSocket: BluetoothSocket? = null

    @Volatile
    private var currentJob: Job? = null

    @Volatile
    private var userCancelledAttempt: Long = -1L

    private val _events = MutableSharedFlow<AapTransportEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<AapTransportEvent> = _events.asSharedFlow()

    override val isActiveOrConnecting: Boolean
        get() = currentJob?.isActive == true || currentSocket?.isConnected == true

    override fun connect(address: String) {
        if (!BluetoothPermissions.hasConnect(context)) {
            _events.tryEmit(AapTransportEvent.Disconnected("Missing BLUETOOTH_CONNECT permission"))
            return
        }

        val device = runCatching { bluetoothManager?.adapter?.getRemoteDevice(address) }.getOrNull()
        if (device == null) {
            _events.tryEmit(AapTransportEvent.Disconnected("Invalid Bluetooth address"))
            return
        }

        val myAttempt = attemptSeq.incrementAndGet()
        userCancelledAttempt = myAttempt - 1
        currentJob?.cancel()
        closeSocketIfOwned(currentSocket)

        currentJob = scope.launch {
            _events.emit(AapTransportEvent.Connecting)
            val masked = BluetoothPermissions.redactAddress(address, BuildConfig.DEBUG)
            _events.emit(
                AapTransportEvent.Log(LogDirection.SYS, "Opening Classic L2CAP PSM 0x1001 to $masked"),
            )

            val shouldContinueAttempt = {
                isActive &&
                    attemptSeq.get() == myAttempt &&
                    userCancelledAttempt != myAttempt &&
                    BluetoothPermissions.hasConnect(context)
            }

            val result = openL2capWithRetry(
                shouldContinue = shouldContinueAttempt,
                isSuccess = { it is L2capOpenResult.Success },
                onRetryScheduled = { attemptNumber, delayMs, _ ->
                    _events.emit(
                        AapTransportEvent.Log(
                            LogDirection.SYS,
                            "L2CAP open attempt $attemptNumber failed; retrying in ${delayMs}ms",
                        ),
                    )
                },
                attemptOpen = {
                    L2capSocketOpener.openClassicL2cap(
                        context = context,
                        device = device,
                        isCancelled = { !shouldContinueAttempt() },
                    )
                },
            )

            when (result) {
                is L2capOpenResult.Failure -> {
                    if (isActive && attemptSeq.get() == myAttempt && userCancelledAttempt != myAttempt) {
                        _events.emit(AapTransportEvent.Log(LogDirection.ERR, "L2CAP open failed: ${result.reason}"))
                        _events.emit(AapTransportEvent.Disconnected(result.reason))
                    }
                }

                is L2capOpenResult.Success -> {
                    val openedSocket = result.socket
                    if (!isActive || attemptSeq.get() != myAttempt || userCancelledAttempt == myAttempt) {
                        runCatching { openedSocket.close() }
                        return@launch
                    }

                    currentSocket = openedSocket
                    _events.emit(AapTransportEvent.Log(LogDirection.SYS, "Connected via ${result.strategy}"))
                    // Start reading before emitting Connected so HandshakeAck is never missed.
                    val reader = launch { readLoop(openedSocket, myAttempt) }
                    _events.emit(AapTransportEvent.Connected(result.strategy))
                    reader.join()
                }
            }
        }
    }

    override fun disconnect() {
        val myAttempt = attemptSeq.get()
        userCancelledAttempt = myAttempt
        attemptSeq.incrementAndGet()
        currentJob?.cancel()
        currentJob = null
        closeSocketIfOwned(currentSocket)
        _events.tryEmit(AapTransportEvent.Log(LogDirection.SYS, "Disconnected L2CAP socket"))
        _events.tryEmit(AapTransportEvent.Disconnected(error = null))
    }

    override suspend fun send(bytes: ByteArray, description: String): Boolean = withContext(Dispatchers.IO) {
        val activeSocket = currentSocket ?: return@withContext false
        if (!activeSocket.isConnected) return@withContext false

        writeMutex.withLock {
            try {
                activeSocket.outputStream.write(bytes)
                activeSocket.outputStream.flush()
                _events.emit(AapTransportEvent.Log(LogDirection.TX, description, AapPackets.toHexString(bytes)))
                true
            } catch (e: IOException) {
                _events.emit(AapTransportEvent.Log(LogDirection.ERR, "Write failed ($description): ${e.message}"))
                false
            }
        }
    }

    override fun close() {
        disconnect()
        scope.cancel()
    }

    private suspend fun readLoop(activeSocket: BluetoothSocket, myAttempt: Long) {
        var disconnectError: String? = null
        try {
            val input = activeSocket.inputStream
            readL2capFrames(
                input = input,
                shouldContinue = { scope.isActive && attemptSeq.get() == myAttempt && activeSocket.isConnected },
                onFrame = { frame -> _events.emit(AapTransportEvent.Frame(frame)) },
                onEof = { _events.emit(AapTransportEvent.Log(LogDirection.SYS, "L2CAP stream reached EOF (-1)")) },
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (ioe: IOException) {
            val wasIntentional = userCancelledAttempt == myAttempt || attemptSeq.get() != myAttempt
            if (!wasIntentional) {
                disconnectError = ioe.message ?: "L2CAP stream closed"
                _events.emit(AapTransportEvent.Log(LogDirection.ERR, "L2CAP read ended: $disconnectError"))
            }
        } finally {
            closeSocketIfOwned(activeSocket)
            val isStillCurrentAttempt = attemptSeq.get() == myAttempt && userCancelledAttempt != myAttempt
            if (isStillCurrentAttempt) {
                _events.emit(AapTransportEvent.Disconnected(disconnectError))
            }
        }
    }

    private fun closeSocketIfOwned(target: BluetoothSocket?) {
        if (target == null) return
        runCatching { target.close() }
        if (currentSocket === target) {
            currentSocket = null
        }
    }
}
