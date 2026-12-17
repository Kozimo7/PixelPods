package com.pixelpods.app.bluetooth

import com.pixelpods.app.model.LogDirection
import kotlinx.coroutines.flow.SharedFlow

sealed interface AapTransportEvent {
    data object Connecting : AapTransportEvent
    data class Connected(val strategy: String) : AapTransportEvent
    data class Frame(val bytes: ByteArray) : AapTransportEvent
    data class Disconnected(val error: String?) : AapTransportEvent
    data class Log(
        val direction: LogDirection,
        val summary: String,
        val hex: String = "",
    ) : AapTransportEvent
}

interface AapTransport {
    val events: SharedFlow<AapTransportEvent>
    val isActiveOrConnecting: Boolean

    fun connect(address: String)
    fun disconnect()
    suspend fun send(bytes: ByteArray, description: String): Boolean
    fun close()
}
