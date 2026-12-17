package com.pixelpods.app.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.IntentSender
import com.pixelpods.app.bluetooth.AapConnectionManager
import com.pixelpods.app.bluetooth.AapListener
import com.pixelpods.app.bluetooth.BluetoothPermissions
import com.pixelpods.app.bluetooth.CompanionLinkManager
import com.pixelpods.app.bluetooth.PixelPodsService
import com.pixelpods.app.model.BondedDeviceSummary
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.LogDirection
import com.pixelpods.app.model.PodsState
import com.pixelpods.app.model.ProtocolLogEntry
import com.pixelpods.app.protocol.AapEvent
import com.pixelpods.app.protocol.AapPackets
import com.pixelpods.app.protocol.BleContinuitySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PodsRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<PodsState> = _state.asStateFlow()

    private val aapListener = object : AapListener {
        override fun onConnecting() {
            _state.update { it.copy(status = ConnectionStatus.CONNECTING_L2CAP, lastError = null) }
        }

        override fun onConnected(strategy: String) {
            _state.update {
                it.copy(
                    status = ConnectionStatus.CONNECTED_AAP,
                    l2capStrategy = strategy,
                    lastError = null,
                )
            }
        }

        override fun onDisconnected(error: String?) {
            _state.update { current ->
                val nextStatus = if (error != null) ConnectionStatus.ERROR else ConnectionStatus.DISCONNECTED
                current.copy(
                    status = nextStatus,
                    lastError = error,
                )
            }
        }

        override fun onEvent(event: AapEvent) {
            handleAapEvent(event)
        }

        override fun onLog(direction: LogDirection, summary: String, hex: String) {
            appendLog(direction, summary, hex)
        }
    }

    private val aapManager = AapConnectionManager(context, aapListener)

    private fun loadInitialState(): PodsState {
        val address = prefs.getString(KEY_ADDRESS, null)
        val name = prefs.getString(KEY_NAME, null)
        return PodsState(
            hasBluetoothPermissions = BluetoothPermissions.hasAllBluetooth(context),
            hasNotificationPermission = BluetoothPermissions.hasNotifications(context),
            associatedAddress = address,
            associatedName = name,
            isCdmAssociated = CompanionLinkManager.isAssociated(context, address),
            oneBudAncEnabled = prefs.getBoolean(KEY_ONE_BUD_ANC, true),
            autoPauseEnabled = prefs.getBoolean(KEY_AUTO_PAUSE, true),
            autoResumeGraceSeconds = prefs.getInt(KEY_AUTO_RESUME_GRACE, 60),
            autoConnectOnLidOpen = prefs.getBoolean(KEY_AUTO_CONNECT_LID, true),
        )
    }

    fun refreshPermissionsAndDevices() {
        val hasBt = BluetoothPermissions.hasAllBluetooth(context)
        val hasNotif = BluetoothPermissions.hasNotifications(context)
        _state.update {
            it.copy(
                hasBluetoothPermissions = hasBt,
                hasNotificationPermission = hasNotif,
                isCdmAssociated = CompanionLinkManager.isAssociated(context, it.associatedAddress),
            )
        }
        if (hasBt) {
            refreshBondedDevices()
            PixelPodsService.startIfPermitted(context)
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshBondedDevices() {
        if (!BluetoothPermissions.hasConnect(context)) return
        val adapter = bluetoothManager?.adapter ?: return
        val bonded = adapter.bondedDevices
            .orEmpty()
            .map { device ->
                val name = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio"
                BondedDeviceSummary(
                    name = name,
                    address = device.address,
                    isLikelyAppleAudio = name.contains("AirPods", ignoreCase = true) ||
                        name.contains("Beats", ignoreCase = true),
                )
            }
            .sortedByDescending { it.isLikelyAppleAudio }

        val currentAddress = _state.value.associatedAddress
        val autoPicked = if (currentAddress == null) bonded.firstOrNull { it.isLikelyAppleAudio } else null
        if (autoPicked != null) {
            saveAssociatedDevice(autoPicked.address, autoPicked.name)
        }

        _state.update { current ->
            current.copy(
                bondedDevices = bonded,
                associatedAddress = current.associatedAddress ?: autoPicked?.address,
                associatedName = current.associatedName ?: autoPicked?.name,
                isCdmAssociated = CompanionLinkManager.isAssociated(
                    context,
                    current.associatedAddress ?: autoPicked?.address,
                ),
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun selectDeviceAndConnect(address: String, name: String) {
        saveAssociatedDevice(address, name)
        _state.update {
            it.copy(
                associatedAddress = address,
                associatedName = name,
                isCdmAssociated = CompanionLinkManager.isAssociated(context, address),
            )
        }
        if (!BluetoothPermissions.hasConnect(context)) return
        val device = bluetoothManager?.adapter?.getRemoteDevice(address) ?: return
        PixelPodsService.startIfPermitted(context)
        aapManager.connect(device)
    }

    fun connectAssociatedDevice() {
        val address = _state.value.associatedAddress ?: return
        val name = _state.value.associatedName ?: "AirPods Pro 3"
        selectDeviceAndConnect(address, name)
    }

    fun disconnect() {
        aapManager.disconnect(reason = null)
    }

    fun requestCompanionAssociation(
        address: String,
        onIntentSender: (IntentSender) -> Unit,
    ) {
        CompanionLinkManager.requestAssociation(
            context = context,
            deviceAddress = address,
            onIntentSender = onIntentSender,
            onAlreadyAssociated = {
                _state.update { it.copy(isCdmAssociated = true) }
                appendLog(LogDirection.SYS, "Already associated via CompanionDeviceManager")
            },
            onFailure = { err ->
                appendLog(LogDirection.ERR, "CDM association failed: $err")
            },
        )
    }

    fun onCompanionAssociated(address: String) {
        _state.update {
            it.copy(isCdmAssociated = CompanionLinkManager.isAssociated(context, address))
        }
        appendLog(LogDirection.SYS, "CompanionDeviceManager association confirmed")
    }

    fun onAclConnected(device: BluetoothDevice?) {
        val address = device?.address ?: return
        if (address.equals(_state.value.associatedAddress, ignoreCase = true) && !aapManager.isConnected) {
            appendLog(LogDirection.SYS, "ACL connected for associated AirPods; opening AAP L2CAP")
            aapManager.connect(device)
        }
    }

    fun onAclDisconnected(device: BluetoothDevice?) {
        val address = device?.address ?: return
        if (address.equals(_state.value.associatedAddress, ignoreCase = true)) {
            appendLog(LogDirection.SYS, "ACL disconnected")
            aapManager.disconnect(reason = null)
        }
    }

    fun onBleSnapshot(snapshot: BleContinuitySnapshot, hex: String) {
        _state.update { current ->
            val useBleTelemetry = !current.isAapConnected
            val nextStatus = if (current.status == ConnectionStatus.DISCONNECTED) {
                ConnectionStatus.BLE_NEARBY
            } else {
                current.status
            }
            current.copy(
                model = snapshot.model,
                detectedBleModelHex = snapshot.modelIdHex,
                status = nextStatus,
                isLidOpen = snapshot.isLidOpen,
                leftBattery = if (useBleTelemetry) snapshot.leftBattery else current.leftBattery,
                rightBattery = if (useBleTelemetry) snapshot.rightBattery else current.rightBattery,
                caseBattery = if (useBleTelemetry) snapshot.caseBattery else current.caseBattery,
                leftPlacement = if (useBleTelemetry) snapshot.leftPlacement else current.leftPlacement,
                rightPlacement = if (useBleTelemetry) snapshot.rightPlacement else current.rightPlacement,
            )
        }
        appendLog(
            LogDirection.BLE,
            "${snapshot.model.displayName} (${snapshot.modelIdHex}) lid=${if (snapshot.isLidOpen) "open" else "closed"} rssi=${snapshot.rssi}",
            hex,
        )
    }

    fun setListeningMode(mode: ListeningMode) {
        _state.update { it.copy(listeningMode = mode) }
        scope.launch {
            aapManager.sendPacket(AapPackets.setListeningMode(mode), "Set Mode: ${mode.label}")
        }
    }

    fun setOneBudAnc(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONE_BUD_ANC, enabled).apply()
        _state.update { it.copy(oneBudAncEnabled = enabled) }
        scope.launch {
            aapManager.sendPacket(AapPackets.setOneBudAnc(enabled), "Set One-Bud ANC: $enabled")
        }
    }

    fun setConversationAwareness(enabled: Boolean) {
        _state.update { it.copy(conversationAwarenessEnabled = enabled) }
        scope.launch {
            aapManager.sendPacket(
                AapPackets.setConversationAwareness(enabled),
                "Set Conversation Awareness: $enabled",
            )
        }
    }

    fun setAdaptiveNoiseLevel(level: Int) {
        val clamped = level.coerceIn(0, 100)
        _state.update { it.copy(adaptiveNoiseLevel = clamped) }
        scope.launch {
            aapManager.sendPacket(
                AapPackets.setAdaptiveNoiseLevel(clamped),
                "Set Adaptive Level: $clamped",
            )
        }
    }

    fun setAutoPauseEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PAUSE, enabled).apply()
        _state.update { it.copy(autoPauseEnabled = enabled) }
    }

    fun setAutoResumeGraceSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_AUTO_RESUME_GRACE, seconds).apply()
        _state.update { it.copy(autoResumeGraceSeconds = seconds) }
    }

    fun setAutoConnectOnLidOpen(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CONNECT_LID, enabled).apply()
        _state.update { it.copy(autoConnectOnLidOpen = enabled) }
    }

    fun resendHandshake() {
        scope.launch {
            aapManager.sendInitSequence()
        }
    }

    fun clearLogs() {
        _state.update { it.copy(protocolLog = emptyList()) }
    }

    fun copyableLogsText(): String =
        _state.value.protocolLog.joinToString("\n") { entry ->
            val hexSuffix = if (entry.hex.isNotEmpty()) " [${entry.hex}]" else ""
            "${entry.direction.name}: ${entry.summary}$hexSuffix"
        }

    private fun handleAapEvent(event: AapEvent) {
        when (event) {
            AapEvent.HandshakeAck -> {
                if (_state.value.oneBudAncEnabled) {
                    scope.launch {
                        aapManager.sendPacket(
                            AapPackets.setOneBudAnc(true),
                            "Apply default One-Bud ANC",
                        )
                    }
                }
            }

            is AapEvent.BatteryUpdate -> _state.update { current ->
                current.copy(
                    leftBattery = event.left ?: current.leftBattery,
                    rightBattery = event.right ?: current.rightBattery,
                    caseBattery = event.case ?: current.caseBattery,
                )
            }

            is AapEvent.EarDetectionUpdate -> _state.update { current ->
                current.copy(
                    leftPlacement = event.primary,
                    rightPlacement = event.secondary,
                )
            }

            is AapEvent.ControlSettingUpdate.Mode -> _state.update {
                it.copy(listeningMode = event.listeningMode)
            }

            is AapEvent.ControlSettingUpdate.OneBudAnc -> _state.update {
                it.copy(oneBudAncEnabled = event.enabled)
            }

            is AapEvent.ControlSettingUpdate.ConversationAwareness -> _state.update {
                it.copy(conversationAwarenessEnabled = event.enabled)
            }

            is AapEvent.ControlSettingUpdate.AdaptiveNoiseLevel -> _state.update {
                it.copy(adaptiveNoiseLevel = event.level)
            }

            is AapEvent.MetadataUpdate,
            is AapEvent.RawUnknown,
            -> Unit
        }
    }

    private fun appendLog(direction: LogDirection, summary: String, hex: String = "") {
        val entry = ProtocolLogEntry(
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            summary = summary,
            hex = hex,
        )
        _state.update { current ->
            val next = (listOf(entry) + current.protocolLog).take(MAX_LOG_ENTRIES)
            current.copy(protocolLog = next)
        }
    }

    private fun saveAssociatedDevice(address: String, name: String) {
        prefs.edit()
            .putString(KEY_ADDRESS, address)
            .putString(KEY_NAME, name)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "pixelpods_prefs"
        private const val KEY_ADDRESS = "associated_address"
        private const val KEY_NAME = "associated_name"
        private const val KEY_ONE_BUD_ANC = "one_bud_anc"
        private const val KEY_AUTO_PAUSE = "auto_pause"
        private const val KEY_AUTO_RESUME_GRACE = "auto_resume_grace_seconds"
        private const val KEY_AUTO_CONNECT_LID = "auto_connect_lid"
        private const val MAX_LOG_ENTRIES = 200
    }
}
