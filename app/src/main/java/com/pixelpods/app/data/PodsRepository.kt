package com.pixelpods.app.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.IntentSender
import android.os.SystemClock
import com.pixelpods.app.bluetooth.AapTransport
import com.pixelpods.app.bluetooth.AapTransportEvent
import com.pixelpods.app.bluetooth.AndroidAudioMediaAdapter
import com.pixelpods.app.bluetooth.AndroidBluetoothProfileAdapter
import com.pixelpods.app.bluetooth.AndroidFindBudsPlayer
import com.pixelpods.app.bluetooth.AndroidL2capAapTransport
import com.pixelpods.app.bluetooth.BluetoothPermissions
import com.pixelpods.app.bluetooth.BluetoothProfilePort
import com.pixelpods.app.bluetooth.CompanionLinkManager
import com.pixelpods.app.bluetooth.FindBudsPort
import com.pixelpods.app.bluetooth.MediaControlPort
import com.pixelpods.app.bluetooth.PixelPodsService
import com.pixelpods.app.model.BondedDeviceSummary
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.FindBudsTarget
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.LogDirection
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsPreferences
import com.pixelpods.app.model.PodsTelemetry
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.model.ProtocolLogEntry
import com.pixelpods.app.protocol.AapEvent
import com.pixelpods.app.protocol.AapPackets
import com.pixelpods.app.protocol.AutomationEffect
import com.pixelpods.app.protocol.AutomationEngine
import com.pixelpods.app.protocol.BatteryAlertEngine
import com.pixelpods.app.protocol.BatteryAlertState
import com.pixelpods.app.protocol.BleContinuitySnapshot
import com.pixelpods.app.protocol.EarAutomationState
import com.pixelpods.app.protocol.LidAutomationState
import com.pixelpods.app.protocol.LowBatteryAlert
import com.pixelpods.app.protocol.PodsSessionEngine
import com.pixelpods.app.protocol.SessionEffect
import com.pixelpods.app.protocol.SessionInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class PodsRepository(
    private val context: Context,
    private val preferencesStore: PreferencesStore = SharedPrefsStore(context),
    private val aapTransport: AapTransport = AndroidL2capAapTransport(context),
    private val mediaControlPort: MediaControlPort = AndroidAudioMediaAdapter(context),
    private val bluetoothProfilePort: BluetoothProfilePort = AndroidBluetoothProfileAdapter(context),
    private val findBudsPort: FindBudsPort = AndroidFindBudsPlayer(),
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    hiddenApiBypassStatus: String = "Active",
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val logIdSeq = AtomicLong(0)

    private val initialPrefs = preferencesStore.load()

    private val _uiState = MutableStateFlow(
        PodsUiState(
            hasBluetoothPermissions = BluetoothPermissions.hasAllBluetooth(context),
            isCdmAssociated = CompanionLinkManager.isAssociated(context, initialPrefs.associatedAddress),
            telemetry = PodsTelemetry(
                hiddenApiBypassStatus = hiddenApiBypassStatus,
                oneBudAncEnabled = initialPrefs.oneBudAncEnabled,
            ),
            preferences = initialPrefs,
        ),
    )
    val uiState: StateFlow<PodsUiState> = _uiState.asStateFlow()

    private val _protocolLog = MutableStateFlow<List<ProtocolLogEntry>>(emptyList())
    val protocolLog: StateFlow<List<ProtocolLogEntry>> = _protocolLog.asStateFlow()

    private val _lowBatteryAlerts = MutableSharedFlow<LowBatteryAlert>(extraBufferCapacity = 16)
    val lowBatteryAlerts: SharedFlow<LowBatteryAlert> = _lowBatteryAlerts.asSharedFlow()

    private val _caseOpenEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val caseOpenEvents: SharedFlow<Unit> = _caseOpenEvents.asSharedFlow()

    private var earAutomationState = EarAutomationState()
    private var lidAutomationState = LidAutomationState()
    private var batteryAlertState = BatteryAlertState()

    init {
        scope.launch {
            aapTransport.events.collect { event ->
                handleTransportEvent(event)
            }
        }
    }

    fun dispatch(action: PodsAction) {
        when (action) {
            is PodsAction.SelectAndConnect -> selectDeviceAndConnect(action.address, action.name)
            PodsAction.ConnectAssociated -> connectAssociatedDevice()
            PodsAction.Disconnect -> aapTransport.disconnect()
            is PodsAction.SetListeningMode -> sendAapCommand(
                bytes = AapPackets.setListeningMode(action.mode),
                description = "Set Mode: ${action.mode.label}",
                optimisticUpdate = { copy(listeningMode = action.mode) },
            )
            PodsAction.CycleListeningMode -> dispatch(PodsAction.SetListeningMode(nextListeningMode()))
            is PodsAction.SetOneBudAnc -> {
                updatePreferences { it.copy(oneBudAncEnabled = action.enabled) }
                if (_uiState.value.telemetry.isAapConnected) {
                    sendAapCommand(
                        bytes = AapPackets.setOneBudAnc(action.enabled),
                        description = "Set One-Bud ANC: ${action.enabled}",
                        optimisticUpdate = { copy(oneBudAncEnabled = action.enabled) },
                    )
                } else {
                    _uiState.update {
                        it.copy(telemetry = it.telemetry.copy(oneBudAncEnabled = action.enabled))
                    }
                }
            }
            is PodsAction.SetPersonalizedVolume -> sendAapCommand(
                bytes = AapPackets.setPersonalizedVolume(action.enabled),
                description = "Set Personalized Volume: ${action.enabled}",
                optimisticUpdate = { copy(personalizedVolumeEnabled = action.enabled) },
            )
            is PodsAction.SetConversationAwareness -> sendAapCommand(
                bytes = AapPackets.setConversationAwareness(action.enabled),
                description = "Set Conversation Awareness: ${action.enabled}",
                optimisticUpdate = { copy(conversationAwarenessEnabled = action.enabled) },
            )
            is PodsAction.SetAdaptiveNoiseLevel -> {
                val clamped = action.level.coerceIn(0, 100)
                sendAapCommand(
                    bytes = AapPackets.setAdaptiveNoiseLevel(clamped),
                    description = "Set Adaptive Level: $clamped",
                    optimisticUpdate = { copy(adaptiveNoiseLevel = clamped) },
                )
            }
            is PodsAction.SetLoudSoundReduction -> sendAapCommand(
                bytes = AapPackets.setLoudSoundReduction(action.enabled),
                description = "Set Loud Sound Reduction: ${action.enabled}",
                optimisticUpdate = { copy(loudSoundReductionEnabled = action.enabled) },
            )
            is PodsAction.SetAutoPause -> updatePreferences { it.copy(autoPauseEnabled = action.enabled) }
            is PodsAction.SetAutoResumeGrace -> updatePreferences { it.copy(autoResumeGrace = action.grace) }
            is PodsAction.SetAutoConnectOnLidOpen -> updatePreferences {
                it.copy(autoConnectOnLidOpen = action.enabled)
            }
            is PodsAction.SetCaseOpenPopup -> updatePreferences {
                it.copy(caseOpenPopupEnabled = action.enabled)
            }
            is PodsAction.SetPressHoldModes -> {
                if (action.modes.size >= 2) {
                    sendAapCommand(
                        bytes = AapPackets.setPressHoldModes(action.modes),
                        description = "Set Press & Hold: ${action.modes.joinToString("/") { it.label }}",
                        optimisticUpdate = { copy(pressHoldModes = action.modes) },
                    )
                }
            }
            is PodsAction.SetSwipeVolume -> sendAapCommand(
                bytes = AapPackets.setSwipeVolume(action.enabled),
                description = "Set Swipe Volume: ${action.enabled}",
                optimisticUpdate = { copy(swipeVolumeEnabled = action.enabled) },
            )
            is PodsAction.SetPressSpeed -> sendAapCommand(
                bytes = AapPackets.setPressSpeed(action.speed),
                description = "Set Press Speed: ${action.speed.label}",
                optimisticUpdate = { copy(pressSpeed = action.speed) },
            )
            is PodsAction.SetHoldDuration -> sendAapCommand(
                bytes = AapPackets.setHoldDuration(action.duration),
                description = "Set Hold Duration: ${action.duration.label}",
                optimisticUpdate = { copy(holdDuration = action.duration) },
            )
            is PodsAction.SetCallControls -> sendAapCommand(
                bytes = AapPackets.setCallControls(action.muteAction, action.endAction),
                description = "Set Call Controls: Mute=${action.muteAction.label}, End=${action.endAction.label}",
                optimisticUpdate = {
                    copy(muteCallAction = action.muteAction, endCallAction = action.endAction)
                },
            )
            is PodsAction.SetMicMode -> sendAapCommand(
                bytes = AapPackets.setMicMode(action.mode),
                description = "Set Mic Mode: ${action.mode.label}",
                optimisticUpdate = { copy(micMode = action.mode) },
            )
            is PodsAction.SetToneVolume -> {
                val clamped = action.level.coerceIn(AapPackets.MIN_TONE_VOLUME, 100)
                sendAapCommand(
                    bytes = AapPackets.setToneVolume(clamped),
                    description = "Set Tone Volume: $clamped%",
                    optimisticUpdate = { copy(toneVolume = clamped) },
                )
            }
            is PodsAction.SetCaseSounds -> sendAapCommand(
                bytes = AapPackets.setCaseSounds(action.enabled),
                description = "Set Case Sounds: ${action.enabled}",
                optimisticUpdate = { copy(caseSoundsEnabled = action.enabled) },
            )
            is PodsAction.SetLowBatteryAlerts -> {
                updatePreferences { it.copy(lowBatteryAlertsEnabled = action.enabled) }
                if (!action.enabled) {
                    batteryAlertState = BatteryAlertState()
                }
            }
            is PodsAction.RenameAirPods -> {
                val trimmed = action.newName.trim()
                val packet = AapPackets.renameDevice(trimmed)
                if (packet != null) {
                    updatePreferences { it.copy(associatedName = trimmed) }
                    sendAapCommand(
                        bytes = packet,
                        description = "Rename AirPods: $trimmed",
                    )
                }
            }
            is PodsAction.PlayFindSound -> startSafeFindSound(action.target)
            PodsAction.StopFindSound -> stopFindSound()
            PodsAction.DismissFindSoundNotice -> _uiState.update {
                it.copy(telemetry = it.telemetry.copy(findSoundNotice = null))
            }
            PodsAction.ResendHandshake -> sendHandshakeSequence()
            is PodsAction.SendAllowOff -> sendAapCommand(
                bytes = AapPackets.setAllowOff(action.enabled),
                description = "Set Allow Off: ${action.enabled}",
            )
            is PodsAction.SendRawHex -> {
                val parsed = AapPackets.parseHexString(action.hex)
                if (parsed == null) {
                    appendLog(LogDirection.ERR, "Invalid hex input: ${action.hex}")
                } else {
                    sendAapCommand(bytes = parsed, description = "Raw TX")
                }
            }
            PodsAction.ClearLogs -> _protocolLog.value = emptyList()
        }
    }

    fun nextListeningMode(): ListeningMode {
        val state = _uiState.value.telemetry
        val caps = state.model.capabilities
        val supported = buildList {
            if (caps.supportsAnc) add(ListeningMode.ANC)
            if (caps.supportsTransparency) add(ListeningMode.TRANSPARENCY)
            if (caps.supportsAdaptiveAudio) add(ListeningMode.ADAPTIVE)
            add(ListeningMode.OFF)
        }
        val idx = supported.indexOf(state.listeningMode)
        return if (idx == -1) supported.first() else supported[(idx + 1) % supported.size]
    }

    fun refreshPermissionsAndDevices() {
        val hasBt = BluetoothPermissions.hasAllBluetooth(context)
        val address = _uiState.value.preferences.associatedAddress
        _uiState.update {
            it.copy(
                hasBluetoothPermissions = hasBt,
                isCdmAssociated = CompanionLinkManager.isAssociated(context, address),
            )
        }
        if (hasBt) {
            refreshBondedDevices()
            if (address != null && CompanionLinkManager.isAssociated(context, address)) {
                CompanionLinkManager.startObservingPresence(context, address)
            }
            PixelPodsService.startIfPermitted(context)
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshBondedDevices() {
        if (!BluetoothPermissions.hasConnect(context)) return
        val adapter = bluetoothManager?.adapter ?: return
        val bonded = runCatching {
            adapter.bondedDevices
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
        }.getOrNull() ?: return

        val currentPrefs = _uiState.value.preferences
        val autoPicked = if (currentPrefs.associatedAddress == null) {
            bonded.firstOrNull { it.isLikelyAppleAudio }
        } else {
            null
        }

        if (autoPicked != null) {
            updatePreferences {
                it.copy(associatedAddress = autoPicked.address, associatedName = autoPicked.name)
            }
        }

        val activeAddress = autoPicked?.address ?: currentPrefs.associatedAddress
        _uiState.update {
            it.copy(
                bondedDevices = bonded,
                isCdmAssociated = CompanionLinkManager.isAssociated(context, activeAddress),
            )
        }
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
                val isForSelected = address.equals(_uiState.value.preferences.associatedAddress, ignoreCase = true)
                _uiState.update {
                    it.copy(isCdmAssociated = if (isForSelected) true else it.isCdmAssociated)
                }
                appendLog(LogDirection.SYS, "Already associated via CompanionDeviceManager")
            },
            onFailure = { err ->
                appendLog(LogDirection.ERR, "CDM association failed: $err")
            },
        )
    }

    fun onCompanionAssociated(address: String) {
        CompanionLinkManager.startObservingPresence(context, address)
        val selected = _uiState.value.preferences.associatedAddress
        _uiState.update {
            it.copy(isCdmAssociated = CompanionLinkManager.isAssociated(context, selected))
        }
        appendLog(LogDirection.SYS, "CompanionDeviceManager association & presence active")
    }

    fun onCompanionDevicePresenceChanged(address: String?, appeared: Boolean) {
        appendLog(
            LogDirection.SYS,
            "CDM presence ${if (appeared) "appeared" else "disappeared"}",
        )
        if (appeared &&
            address != null &&
            address.equals(_uiState.value.preferences.associatedAddress, ignoreCase = true) &&
            !aapTransport.isActiveOrConnecting
        ) {
            aapTransport.connect(address)
        }
    }

    fun onAclConnected(device: BluetoothDevice?) {
        val address = device?.address ?: return
        val selected = _uiState.value.preferences.associatedAddress ?: return
        if (address.equals(selected, ignoreCase = true) && !aapTransport.isActiveOrConnecting) {
            appendLog(LogDirection.SYS, "Classic ACL connected for associated AirPods; opening AAP L2CAP")
            aapTransport.connect(address)
        }
    }

    fun onAclDisconnected(device: BluetoothDevice?) {
        val address = device?.address ?: return
        val selected = _uiState.value.preferences.associatedAddress ?: return
        if (address.equals(selected, ignoreCase = true)) {
            appendLog(LogDirection.SYS, "Classic ACL disconnected")
            aapTransport.disconnect()
        }
    }

    fun onBleSnapshot(snapshot: BleContinuitySnapshot, rssi: Int, hex: String) {
        val changed = applySessionInput(SessionInput.BleSnapshot(snapshot, rssi))
        if (changed || rssi >= PodsSessionEngine.MIN_BLE_RSSI_DBM) {
            appendLog(
                LogDirection.BLE,
                "${snapshot.model.displayName} (${snapshot.modelIdHex}) lid=${if (snapshot.isLidOpen) "open" else "closed"} rssi=$rssi",
                hex,
            )
        }

        val current = _uiState.value
        evaluateBatteryAlerts(current.telemetry, current.preferences.lowBatteryAlertsEnabled)

        val lidResult = AutomationEngine.onBleLidState(
            state = lidAutomationState,
            isLidOpen = snapshot.isLidOpen,
            rssi = rssi,
            isAapConnected = current.telemetry.isAapConnected,
            prefs = current.preferences,
            nowMs = clockMs(),
        )
        lidAutomationState = lidResult.state
        lidResult.effect?.let { effect ->
            appendLog(LogDirection.SYS, "Auto-connect triggered (lid opened)")
            bluetoothProfilePort.connectAudioProfiles(effect.address)
            if (!aapTransport.isActiveOrConnecting) {
                aapTransport.connect(effect.address)
            }
        }
        if (lidResult.showPopup) {
            appendLog(LogDirection.SYS, "Case-open sheet triggered")
            _caseOpenEvents.tryEmit(Unit)
        }
    }

    fun copyableLogsText(): String =
        _protocolLog.value.joinToString("\n") { entry ->
            val hexSuffix = if (entry.hex.isNotEmpty()) " [${entry.hex}]" else ""
            "${entry.direction.name}: ${entry.summary}$hexSuffix"
        }

    private fun startSafeFindSound(target: FindBudsTarget) {
        val telemetry = _uiState.value.telemetry
        val leftInEar = telemetry.leftPlacement == EarPlacement.IN_EAR
        val rightInEar = telemetry.rightPlacement == EarPlacement.IN_EAR
        val targetInEar = when (target) {
            FindBudsTarget.LEFT -> leftInEar
            FindBudsTarget.RIGHT -> rightInEar
            FindBudsTarget.BOTH -> leftInEar || rightInEar
        }

        if (targetInEar) {
            _uiState.update {
                it.copy(
                    telemetry = it.telemetry.copy(
                        findSoundNotice = "Remove your AirPod from your ear before playing a chime",
                    ),
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                telemetry = it.telemetry.copy(
                    activeFindSoundTarget = target,
                    findSoundNotice = null,
                ),
            )
        }
        appendLog(LogDirection.SYS, "Playing Find Buds chime (${target.label})")
        findBudsPort.play(target) {
            scope.launch {
                _uiState.update {
                    it.copy(telemetry = it.telemetry.copy(activeFindSoundTarget = null))
                }
            }
        }
    }

    private fun stopFindSound() {
        findBudsPort.stop()
        _uiState.update {
            it.copy(telemetry = it.telemetry.copy(activeFindSoundTarget = null))
        }
    }

    private fun selectDeviceAndConnect(address: String, name: String) {
        updatePreferences { it.copy(associatedAddress = address, associatedName = name) }
        _uiState.update {
            it.copy(isCdmAssociated = CompanionLinkManager.isAssociated(context, address))
        }
        if (!BluetoothPermissions.hasConnect(context)) return
        PixelPodsService.startIfPermitted(context)
        aapTransport.connect(address)
    }

    private fun connectAssociatedDevice() {
        val prefs = _uiState.value.preferences
        val address = prefs.associatedAddress ?: return
        val name = prefs.associatedName ?: "AirPods Pro 3"
        selectDeviceAndConnect(address, name)
    }

    private fun handleTransportEvent(event: AapTransportEvent) {
        when (event) {
            AapTransportEvent.Connecting -> applySessionInput(SessionInput.TransportConnecting)
            is AapTransportEvent.Connected -> applySessionInput(SessionInput.TransportConnected(event.strategy))
            is AapTransportEvent.Disconnected -> {
                stopFindSound()
                earAutomationState = AutomationEngine.onDisconnected(earAutomationState)
                applySessionInput(SessionInput.TransportDisconnected(event.error))
            }
            is AapTransportEvent.Log -> appendLog(event.direction, event.summary, event.hex)
            is AapTransportEvent.Frame -> {
                val parsed = AapPackets.parseInbound(event.bytes)
                appendLog(LogDirection.RX, parsed.summary(), AapPackets.toHexString(event.bytes))
                applySessionInput(SessionInput.InboundAapEvent(parsed))
            }
        }
    }

    private fun applySessionInput(input: SessionInput): Boolean {
        val currentState = _uiState.value
        val transition = PodsSessionEngine.reduce(
            current = currentState.telemetry,
            prefs = currentState.preferences,
            input = input,
        )
        val changed = transition.telemetry != currentState.telemetry
        if (changed) {
            _uiState.update { it.copy(telemetry = transition.telemetry) }
        }
        if (input is SessionInput.InboundAapEvent) {
            when (val event = input.event) {
                is AapEvent.ControlSettingUpdate.OneBudAnc -> {
                    updatePreferences { it.copy(oneBudAncEnabled = event.enabled) }
                }

                is AapEvent.BatteryUpdate -> {
                    evaluateBatteryAlerts(
                        transition.telemetry,
                        currentState.preferences.lowBatteryAlertsEnabled,
                    )
                }

                is AapEvent.EarDetectionUpdate -> {
                    // Auto-stop chime immediately if user places a bud in their ear.
                    val activeTarget = transition.telemetry.activeFindSoundTarget
                    if (activeTarget != null) {
                        val inEarConflict = when (activeTarget) {
                            FindBudsTarget.LEFT -> transition.telemetry.leftPlacement == EarPlacement.IN_EAR
                            FindBudsTarget.RIGHT -> transition.telemetry.rightPlacement == EarPlacement.IN_EAR
                            FindBudsTarget.BOTH -> transition.telemetry.leftPlacement == EarPlacement.IN_EAR ||
                                transition.telemetry.rightPlacement == EarPlacement.IN_EAR
                        }
                        if (inEarConflict) stopFindSound()
                    }

                    val result = AutomationEngine.onEarPlacementChanged(
                        state = earAutomationState,
                        left = transition.telemetry.leftPlacement,
                        right = transition.telemetry.rightPlacement,
                        prefs = currentState.preferences,
                        isMusicActive = mediaControlPort.isMusicActive(),
                        isInCall = mediaControlPort.isInCall(),
                        nowMs = clockMs(),
                    )
                    earAutomationState = result.state
                    when (result.effect) {
                        AutomationEffect.PauseMedia -> {
                            mediaControlPort.pauseMedia()
                            appendLog(LogDirection.SYS, "Auto-paused media (bud removed)")
                        }
                        AutomationEffect.ResumeMedia -> {
                            mediaControlPort.resumeMedia()
                            appendLog(LogDirection.SYS, "Auto-resumed media (within grace)")
                        }
                        is AutomationEffect.AutoConnectAudio,
                        null,
                        -> Unit
                    }
                }

                else -> Unit
            }
        }
        if (transition.effects.isNotEmpty()) {
            scope.launch {
                transition.effects.forEachIndexed { index, effect ->
                    when (effect) {
                        is SessionEffect.SendAapPacket -> {
                            if (index > 0) delay(90)
                            val ok = aapTransport.send(effect.bytes, effect.description)
                            if (!ok) {
                                applySessionInput(SessionInput.CommandWriteFailed(effect.description))
                            }
                        }
                    }
                }
            }
        }
        return changed
    }

    private fun evaluateBatteryAlerts(telemetry: PodsTelemetry, enabled: Boolean) {
        val result = BatteryAlertEngine.evaluate(
            state = batteryAlertState,
            left = telemetry.leftBattery,
            right = telemetry.rightBattery,
            case = telemetry.caseBattery,
            enabled = enabled,
        )
        batteryAlertState = result.state
        result.alerts.forEach { alert ->
            appendLog(LogDirection.SYS, "Low battery alert: ${alert.component.label} (${alert.level}%)")
            _lowBatteryAlerts.tryEmit(alert)
        }
    }

    private fun sendHandshakeSequence() {
        scope.launch {
            aapTransport.send(AapPackets.handshake(), "Handshake")
            delay(150)
            aapTransport.send(AapPackets.enableFeatures(), "Enable Features")
            delay(100)
            aapTransport.send(AapPackets.requestNotifications(), "Request Notifications")
            delay(90)
            aapTransport.send(AapPackets.setAllowOff(true), "Allow Off Mode")
        }
    }

    private fun sendAapCommand(
        bytes: ByteArray,
        description: String,
        optimisticUpdate: (PodsTelemetry.() -> PodsTelemetry)? = null,
    ) {
        val previous = _uiState.value.telemetry
        if (optimisticUpdate != null) {
            _uiState.update { it.copy(telemetry = it.telemetry.optimisticUpdate()) }
        }
        scope.launch {
            val sent = aapTransport.send(bytes, description)
            if (!sent) {
                _uiState.update { current ->
                    val restored = if (current.telemetry.isAapConnected) previous else current.telemetry
                    current.copy(
                        telemetry = restored.copy(lastError = "Write failed: $description"),
                    )
                }
            }
        }
    }

    private fun updatePreferences(transform: (PodsPreferences) -> PodsPreferences) {
        val next = transform(_uiState.value.preferences)
        preferencesStore.save(next)
        _uiState.update { it.copy(preferences = next) }
    }

    private fun appendLog(direction: LogDirection, summary: String, hex: String = "") {
        val entry = ProtocolLogEntry(
            id = logIdSeq.incrementAndGet(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            summary = summary,
            hex = hex,
        )
        _protocolLog.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    private companion object {
        const val MAX_LOG_ENTRIES = 200
    }
}
