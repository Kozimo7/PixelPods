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
import com.pixelpods.app.bluetooth.AndroidDynamicsEqController
import com.pixelpods.app.bluetooth.AndroidFindBudsPlayer
import com.pixelpods.app.bluetooth.AndroidL2capAapTransport
import com.pixelpods.app.bluetooth.BleContinuityScanner
import com.pixelpods.app.bluetooth.BluetoothPermissions
import com.pixelpods.app.bluetooth.BluetoothProfilePort
import com.pixelpods.app.bluetooth.CompanionLinkManager
import com.pixelpods.app.bluetooth.EqualizerPort
import com.pixelpods.app.bluetooth.FindBudsPort
import com.pixelpods.app.bluetooth.MediaControlPort
import com.pixelpods.app.bluetooth.PixelPodsService
import com.pixelpods.app.model.BondedDeviceSummary
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.EqAction
import com.pixelpods.app.model.EqUiState
import com.pixelpods.app.model.FindBudsTarget
import com.pixelpods.app.model.HeadphoneModel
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
import com.pixelpods.app.protocol.BleContinuityParser
import com.pixelpods.app.protocol.BleContinuitySnapshot
import com.pixelpods.app.protocol.EarAutomationState
import com.pixelpods.app.protocol.EqEngine
import com.pixelpods.app.protocol.LidAutomationState
import com.pixelpods.app.protocol.LowBatteryAlert
import com.pixelpods.app.protocol.PodsSessionEngine
import com.pixelpods.app.protocol.ProximityCrypto
import com.pixelpods.app.protocol.SessionEffect
import com.pixelpods.app.protocol.SessionInput
import com.pixelpods.app.ui.CaseOpenOverlayController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class BleScanOutcome(
    val autoConnectTriggered: Boolean = false,
    val popupTriggered: Boolean = false,
    val closePopupTriggered: Boolean = false,
)

class PodsRepository(
    private val context: Context,
    private val preferencesStore: PreferencesStore = SharedPrefsStore(context),
    private val aapTransport: AapTransport = AndroidL2capAapTransport(context),
    private val mediaControlPort: MediaControlPort = AndroidAudioMediaAdapter(context),
    private val bluetoothProfilePort: BluetoothProfilePort = AndroidBluetoothProfileAdapter(context),
    private val findBudsPort: FindBudsPort = AndroidFindBudsPlayer(),
    private val equalizerPort: EqualizerPort = AndroidDynamicsEqController(context),
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    hiddenApiBypassStatus: String = "Active",
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val logIdSeq = AtomicLong(0)
    private val stateLock = Any()
    private val logLock = Any()
    private val logBuffer = ArrayDeque<ProtocolLogEntry>(MAX_LOG_ENTRIES)

    private val initialPrefs = preferencesStore.load()
    private val initialEqConfig = preferencesStore.loadEqConfig()

    private val _uiState = MutableStateFlow(
        PodsUiState(
            hasBluetoothPermissions = BluetoothPermissions.hasAllBluetooth(context),
            isCdmAssociated = CompanionLinkManager.isAssociated(context, initialPrefs.associatedAddress),
            telemetry = PodsTelemetry(
                hiddenApiBypassStatus = hiddenApiBypassStatus,
                oneBudAncEnabled = initialPrefs.oneBudAncEnabled,
            ),
            preferences = initialPrefs,
            eq = EqUiState(
                config = initialEqConfig,
                attachmentStatus = equalizerPort.status.value.attachmentStatus,
                activeSessionCount = equalizerPort.status.value.activeSessionCount,
            ),
        ),
    )
    val uiState: StateFlow<PodsUiState> = _uiState.asStateFlow()

    private val _protocolLog = MutableStateFlow<List<ProtocolLogEntry>>(emptyList())
    val protocolLog: StateFlow<List<ProtocolLogEntry>> = _protocolLog.asStateFlow()

    private val _lowBatteryAlerts = MutableSharedFlow<LowBatteryAlert>(extraBufferCapacity = 16)
    val lowBatteryAlerts: SharedFlow<LowBatteryAlert> = _lowBatteryAlerts.asSharedFlow()

    private val _caseOpenEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val caseOpenEvents: SharedFlow<Unit> = _caseOpenEvents.asSharedFlow()

    private val _caseCloseEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val caseCloseEvents: SharedFlow<Unit> = _caseCloseEvents.asSharedFlow()

    private val _isAppForeground = MutableStateFlow(false)
    val isAppForeground: StateFlow<Boolean> = _isAppForeground.asStateFlow()

    @Volatile
    private var protocolLabVisible: Boolean = false

    @Volatile
    private var cachedIrk: ByteArray? = null

    @Volatile
    private var cachedEncKey: ByteArray? = null

    private var earAutomationState = EarAutomationState()
    private var lidAutomationState = LidAutomationState()
    private var batteryAlertState = BatteryAlertState()
    private var lidTimeoutJob: Job? = null
    private var lidTimeoutToken: Long = 0L

    init {
        val (loadedIrk, loadedEncKey) = preferencesStore.loadProximityKeys()
        synchronized(stateLock) {
            cachedIrk = loadedIrk
            cachedEncKey = loadedEncKey
        }
        applySessionInput(
            SessionInput.ProximityKeysLoaded(hasKeys = loadedIrk != null || loadedEncKey != null),
        )

        scope.launch {
            aapTransport.events.collect { event ->
                handleTransportEvent(event)
            }
        }

        scope.launch {
            equalizerPort.status.collect { runtimeStatus ->
                updateUiState { current ->
                    if (current.eq.attachmentStatus == runtimeStatus.attachmentStatus &&
                        current.eq.activeSessionCount == runtimeStatus.activeSessionCount
                    ) {
                        current
                    } else {
                        current.copy(
                            eq = current.eq.copy(
                                attachmentStatus = runtimeStatus.attachmentStatus,
                                activeSessionCount = runtimeStatus.activeSessionCount,
                            ),
                        )
                    }
                }
            }
        }

        syncEqualizer()
    }

    fun setAppForeground(foreground: Boolean) {
        if (_isAppForeground.value == foreground) return
        _isAppForeground.value = foreground
        if (foreground) {
            if (BluetoothPermissions.hasConnect(context)) {
                PixelPodsService.startIfPermitted(context)
            }
        } else {
            syncIdleBleWatchIfServiceStopped()
        }
    }

    fun setProtocolLabVisible(visible: Boolean) {
        protocolLabVisible = visible
        if (visible) {
            val snapshot = synchronized(logLock) { logBuffer.toList() }
            _protocolLog.value = snapshot
        }
    }

    fun triggerCaseOpenPopupPreview() {
        appendLog(LogDirection.SYS, "Case-open popup preview triggered")
        if (PixelPodsService.isRunning) {
            _caseOpenEvents.tryEmit(Unit)
        } else {
            val shown = runCatching {
                CaseOpenOverlayController.show(context, this)
            }.getOrDefault(false)
            if (!shown) {
                PixelPodsService.showCaseOpenFallbackNotification(context, _uiState.value)
            }
        }
    }

    fun dispatch(action: PodsAction) {
        when (action) {
            is PodsAction.SelectAndConnect -> selectDeviceAndConnect(action.address, action.name)
            PodsAction.ConnectAssociated -> connectAssociatedDevice()
            PodsAction.Disconnect -> {
                synchronized(stateLock) {
                    lidAutomationState = AutomationEngine.onDisconnected(lidAutomationState)
                }
                cancelLidTimeout()
                aapTransport.disconnect()
            }
            is PodsAction.SetListeningMode -> {
                val prev = _uiState.value.telemetry.listeningMode
                sendAapCommand(
                    bytes = AapPackets.setListeningMode(action.mode),
                    description = "Set Mode: ${action.mode.label}",
                    optimisticUpdate = { copy(listeningMode = action.mode) },
                    revertUpdate = { copy(listeningMode = prev) },
                )
            }
            PodsAction.CycleListeningMode -> dispatch(PodsAction.SetListeningMode(nextListeningMode()))
            is PodsAction.SetOneBudAnc -> {
                val prev = _uiState.value.telemetry.oneBudAncEnabled
                updatePreferences { it.copy(oneBudAncEnabled = action.enabled) }
                if (_uiState.value.telemetry.isAapConnected) {
                    sendAapCommand(
                        bytes = AapPackets.setOneBudAnc(action.enabled),
                        description = "Set One-Bud ANC: ${action.enabled}",
                        optimisticUpdate = { copy(oneBudAncEnabled = action.enabled) },
                        revertUpdate = { copy(oneBudAncEnabled = prev) },
                    )
                } else {
                    updateUiState {
                        it.copy(telemetry = it.telemetry.copy(oneBudAncEnabled = action.enabled))
                    }
                }
            }
            is PodsAction.SetPersonalizedVolume -> {
                val prev = _uiState.value.telemetry.personalizedVolumeEnabled
                sendAapCommand(
                    bytes = AapPackets.setPersonalizedVolume(action.enabled),
                    description = "Set Personalized Volume: ${action.enabled}",
                    optimisticUpdate = { copy(personalizedVolumeEnabled = action.enabled) },
                    revertUpdate = { copy(personalizedVolumeEnabled = prev) },
                )
            }
            is PodsAction.SetConversationAwareness -> {
                val prev = _uiState.value.telemetry.conversationAwarenessEnabled
                sendAapCommand(
                    bytes = AapPackets.setConversationAwareness(action.enabled),
                    description = "Set Conversation Awareness: ${action.enabled}",
                    optimisticUpdate = { copy(conversationAwarenessEnabled = action.enabled) },
                    revertUpdate = { copy(conversationAwarenessEnabled = prev) },
                )
            }
            is PodsAction.SetAdaptiveNoiseLevel -> {
                val prev = _uiState.value.telemetry.adaptiveNoiseLevel
                val clamped = action.level.coerceIn(0, 100)
                sendAapCommand(
                    bytes = AapPackets.setAdaptiveNoiseLevel(clamped),
                    description = "Set Adaptive Level: $clamped",
                    optimisticUpdate = { copy(adaptiveNoiseLevel = clamped) },
                    revertUpdate = { copy(adaptiveNoiseLevel = prev) },
                )
            }
            is PodsAction.SetLoudSoundReduction -> {
                val prev = _uiState.value.telemetry.loudSoundReductionEnabled
                sendAapCommand(
                    bytes = AapPackets.setLoudSoundReduction(action.enabled),
                    description = "Set Loud Sound Reduction: ${action.enabled}",
                    optimisticUpdate = { copy(loudSoundReductionEnabled = action.enabled) },
                    revertUpdate = { copy(loudSoundReductionEnabled = prev) },
                )
            }
            is PodsAction.SetAutoPause -> updatePreferences { it.copy(autoPauseEnabled = action.enabled) }
            is PodsAction.SetAutoResumeGrace -> updatePreferences { it.copy(autoResumeGrace = action.grace) }
            is PodsAction.SetAutoConnectOnLidOpen -> {
                updatePreferences { it.copy(autoConnectOnLidOpen = action.enabled) }
                syncIdleBleWatchIfServiceStopped()
            }
            is PodsAction.SetCaseOpenPopup -> {
                updatePreferences { it.copy(caseOpenPopupEnabled = action.enabled) }
                syncIdleBleWatchIfServiceStopped()
            }
            is PodsAction.SetPressHoldModes -> {
                if (action.modes.size >= 2) {
                    val prev = _uiState.value.telemetry.pressHoldModes
                    sendAapCommand(
                        bytes = AapPackets.setPressHoldModes(action.modes),
                        description = "Set Press & Hold: ${action.modes.joinToString("/") { it.label }}",
                        optimisticUpdate = { copy(pressHoldModes = action.modes) },
                        revertUpdate = { copy(pressHoldModes = prev) },
                    )
                }
            }
            is PodsAction.SetSwipeVolume -> {
                val prev = _uiState.value.telemetry.swipeVolumeEnabled
                sendAapCommand(
                    bytes = AapPackets.setSwipeVolume(action.enabled),
                    description = "Set Swipe Volume: ${action.enabled}",
                    optimisticUpdate = { copy(swipeVolumeEnabled = action.enabled) },
                    revertUpdate = { copy(swipeVolumeEnabled = prev) },
                )
            }
            is PodsAction.SetPressSpeed -> {
                val prev = _uiState.value.telemetry.pressSpeed
                sendAapCommand(
                    bytes = AapPackets.setPressSpeed(action.speed),
                    description = "Set Press Speed: ${action.speed.label}",
                    optimisticUpdate = { copy(pressSpeed = action.speed) },
                    revertUpdate = { copy(pressSpeed = prev) },
                )
            }
            is PodsAction.SetHoldDuration -> {
                val prev = _uiState.value.telemetry.holdDuration
                sendAapCommand(
                    bytes = AapPackets.setHoldDuration(action.duration),
                    description = "Set Hold Duration: ${action.duration.label}",
                    optimisticUpdate = { copy(holdDuration = action.duration) },
                    revertUpdate = { copy(holdDuration = prev) },
                )
            }
            is PodsAction.SetCallControls -> {
                val prevMute = _uiState.value.telemetry.muteCallAction
                val prevEnd = _uiState.value.telemetry.endCallAction
                sendAapCommand(
                    bytes = AapPackets.setCallControls(action.muteAction, action.endAction),
                    description = "Set Call Controls: Mute=${action.muteAction.label}, End=${action.endAction.label}",
                    optimisticUpdate = {
                        copy(muteCallAction = action.muteAction, endCallAction = action.endAction)
                    },
                    revertUpdate = {
                        copy(muteCallAction = prevMute, endCallAction = prevEnd)
                    },
                )
            }
            is PodsAction.SetMicMode -> {
                val prev = _uiState.value.telemetry.micMode
                sendAapCommand(
                    bytes = AapPackets.setMicMode(action.mode),
                    description = "Set Mic Mode: ${action.mode.label}",
                    optimisticUpdate = { copy(micMode = action.mode) },
                    revertUpdate = { copy(micMode = prev) },
                )
            }
            is PodsAction.SetToneVolume -> {
                val prev = _uiState.value.telemetry.toneVolume
                val clamped = action.level.coerceIn(AapPackets.MIN_TONE_VOLUME, 100)
                sendAapCommand(
                    bytes = AapPackets.setToneVolume(clamped),
                    description = "Set Tone Volume: $clamped%",
                    optimisticUpdate = { copy(toneVolume = clamped) },
                    revertUpdate = { copy(toneVolume = prev) },
                )
            }
            is PodsAction.SetCaseSounds -> {
                val prev = _uiState.value.telemetry.caseSoundsEnabled
                sendAapCommand(
                    bytes = AapPackets.setCaseSounds(action.enabled),
                    description = "Set Case Sounds: ${action.enabled}",
                    optimisticUpdate = { copy(caseSoundsEnabled = action.enabled) },
                    revertUpdate = { copy(caseSoundsEnabled = prev) },
                )
            }
            is PodsAction.SetLowBatteryAlerts -> {
                updatePreferences { it.copy(lowBatteryAlertsEnabled = action.enabled) }
                if (!action.enabled) {
                    synchronized(stateLock) {
                        batteryAlertState = BatteryAlertState()
                    }
                }
            }
            is PodsAction.RenameAirPods -> {
                if (!_uiState.value.telemetry.isAapConnected) {
                    updateUiState {
                        it.copy(
                            telemetry = it.telemetry.copy(
                                lastError = "Connect AirPods before renaming",
                            ),
                        )
                    }
                    return
                }
                val trimmed = action.newName.trim()
                val packet = AapPackets.renameDevice(trimmed)
                if (packet != null) {
                    sendAapCommand(
                        bytes = packet,
                        description = "Rename AirPods: $trimmed",
                        onSuccess = {
                            updatePreferences { it.copy(associatedName = trimmed) }
                        },
                    )
                }
            }
            is PodsAction.PlayFindSound -> startSafeFindSound(action.target)
            PodsAction.StopFindSound -> stopFindSound()
            PodsAction.DismissFindSoundNotice -> updateUiState {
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
            PodsAction.ClearLogs -> {
                synchronized(logLock) { logBuffer.clear() }
                _protocolLog.value = emptyList()
            }
        }
    }

    fun dispatchEq(action: EqAction) {
        when (action) {
            is EqAction.SetHardwareEq -> {
                val prev = _uiState.value.telemetry
                val prevEnabled = prev.hardwareEqEnabled
                val prevLow = prev.hardwareEqLow
                val prevMid = prev.hardwareEqMid
                val prevHigh = prev.hardwareEqHigh
                val clampedLow = action.low.coerceIn(0, 100)
                val clampedMid = action.mid.coerceIn(0, 100)
                val clampedHigh = action.high.coerceIn(0, 100)
                sendAapCommand(
                    bytes = AapPackets.setCustomEq(action.enabled, clampedLow, clampedMid, clampedHigh),
                    description = "Set Hardware EQ: ${if (action.enabled) "On" else "Off"} ($clampedLow/$clampedMid/$clampedHigh)",
                    optimisticUpdate = {
                        copy(
                            hardwareEqEnabled = action.enabled,
                            hardwareEqLow = clampedLow,
                            hardwareEqMid = clampedMid,
                            hardwareEqHigh = clampedHigh,
                        )
                    },
                    revertUpdate = {
                        copy(
                            hardwareEqEnabled = prevEnabled,
                            hardwareEqLow = prevLow,
                            hardwareEqMid = prevMid,
                            hardwareEqHigh = prevHigh,
                        )
                    },
                )
            }

            is EqAction.SetSwapLeftRightTelemetry -> {
                val nextPrefs = synchronized(stateLock) {
                    val current = _uiState.value
                    val wasSwapped = current.preferences.swapLeftRightTelemetry
                    val updatedPrefs = current.preferences.copy(swapLeftRightTelemetry = action.enabled)
                    val reboundTelemetry = PodsSessionEngine.rebindLeftRightTelemetry(
                        current = current.telemetry,
                        wasSwapped = wasSwapped,
                        nowSwapped = action.enabled,
                    )
                    _uiState.value = current.copy(
                        telemetry = reboundTelemetry,
                        preferences = updatedPrefs,
                    )
                    updatedPrefs
                }
                preferencesStore.save(nextPrefs)
                appendLog(LogDirection.SYS, "L/R telemetry swap=${action.enabled}")
            }

            EqAction.DismissNotice -> {
                updateUiState { current ->
                    if (current.eq.lastNotice == null) {
                        current
                    } else {
                        current.copy(eq = current.eq.copy(lastNotice = null))
                    }
                }
            }

            else -> {
                val (configToPersist, configChanged) = synchronized(stateLock) {
                    val current = _uiState.value
                    val reduction = EqEngine.reduceAction(current.eq.config, action)
                    val changed = reduction.config != current.eq.config
                    val nextNotice = reduction.notice ?: if (changed) null else current.eq.lastNotice
                    if (changed || nextNotice != current.eq.lastNotice) {
                        _uiState.value = current.copy(
                            eq = current.eq.copy(
                                config = reduction.config,
                                lastNotice = nextNotice,
                            ),
                        )
                    }
                    reduction.config to changed
                }
                if (configChanged) {
                    preferencesStore.saveEqConfig(configToPersist)
                    syncEqualizer()
                }
            }
        }
    }

    private fun syncEqualizer() {
        val (config, isConnected) = synchronized(stateLock) {
            val state = _uiState.value
            state.eq.config to state.telemetry.isAapConnected
        }
        equalizerPort.sync(config, isConnected)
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
        val initialAddress = _uiState.value.preferences.associatedAddress
        val cdmAssociated = CompanionLinkManager.isAssociated(context, initialAddress)
        updateUiState {
            it.copy(
                hasBluetoothPermissions = hasBt,
                isCdmAssociated = cdmAssociated,
            )
        }
        if (!hasBt) {
            BleContinuityScanner.stopPendingIntentScan(context)
            return
        }

        refreshBondedDevices()

        val updatedState = _uiState.value
        val address = updatedState.preferences.associatedAddress
        if (address != null && CompanionLinkManager.isAssociated(context, address)) {
            CompanionLinkManager.startObservingPresence(context, address)
        }

        if (_isAppForeground.value || updatedState.telemetry.isAapConnected || aapTransport.isActiveOrConnecting) {
            PixelPodsService.startIfPermitted(context)
        }

        if (address != null && !aapTransport.isActiveOrConnecting) {
            bluetoothProfilePort.isDeviceAudioConnected(address) { connected ->
                if (connected) {
                    scope.launch {
                        val latestAddress = _uiState.value.preferences.associatedAddress
                        if (!aapTransport.isActiveOrConnecting &&
                            address.equals(latestAddress, ignoreCase = true)
                        ) {
                            appendLog(LogDirection.SYS, "AirPods already audio-connected; opening AAP L2CAP")
                            PixelPodsService.startIfPermitted(context)
                            aapTransport.connect(address)
                        }
                    }
                }
            }
        }

        syncIdleBleWatchIfServiceStopped()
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
        val cdmAssociated = CompanionLinkManager.isAssociated(context, activeAddress)
        updateUiState {
            it.copy(
                bondedDevices = bonded,
                isCdmAssociated = cdmAssociated,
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
                updateUiState { current ->
                    val isForSelected = address.equals(current.preferences.associatedAddress, ignoreCase = true)
                    current.copy(isCdmAssociated = if (isForSelected) true else current.isCdmAssociated)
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
        val cdmAssociated = CompanionLinkManager.isAssociated(context, selected)
        updateUiState {
            it.copy(isCdmAssociated = cdmAssociated)
        }
        appendLog(LogDirection.SYS, "CompanionDeviceManager association & presence active")
    }

    fun onCompanionDevicePresenceChanged(address: String?, appeared: Boolean) {
        appendLog(
            LogDirection.SYS,
            "CDM presence ${if (appeared) "appeared" else "disappeared"}",
        )
        val selected = _uiState.value.preferences.associatedAddress
        if (address == null || selected == null || !address.equals(selected, ignoreCase = true)) {
            return
        }
        if (appeared) {
            if (!aapTransport.isActiveOrConnecting) {
                aapTransport.connect(address)
            }
        } else {
            synchronized(stateLock) {
                lidAutomationState = AutomationEngine.onDisconnected(lidAutomationState)
            }
            cancelLidTimeout()
            if (aapTransport.isActiveOrConnecting) {
                aapTransport.disconnect()
            }
        }
    }

    fun onAclConnected(device: BluetoothDevice?) {
        val address = device?.address ?: return
        val prefs = _uiState.value.preferences
        val selected = prefs.associatedAddress ?: return
        if (!address.equals(selected, ignoreCase = true)) return

        PixelPodsService.startIfPermitted(context)
        if (!aapTransport.isActiveOrConnecting) {
            appendLog(LogDirection.SYS, "Classic ACL connected for associated AirPods; opening AAP L2CAP")
            aapTransport.connect(address)
        }

        val showPopup = synchronized(stateLock) {
            val latestPrefs = _uiState.value.preferences
            val popupResult = AutomationEngine.onAclConnectedForPopup(
                state = lidAutomationState,
                prefs = latestPrefs,
                nowMs = clockMs(),
            )
            lidAutomationState = popupResult.state
            popupResult.showPopup
        }
        if (showPopup) {
            appendLog(LogDirection.SYS, "Case-open popup triggered (Classic ACL)")
            _caseOpenEvents.tryEmit(Unit)
        }
    }

    fun onAclDisconnected(device: BluetoothDevice?) {
        val address = device?.address ?: return
        val selected = _uiState.value.preferences.associatedAddress ?: return
        if (address.equals(selected, ignoreCase = true)) {
            appendLog(LogDirection.SYS, "Classic ACL disconnected")
            synchronized(stateLock) {
                lidAutomationState = AutomationEngine.onDisconnected(lidAutomationState)
            }
            cancelLidTimeout()
            aapTransport.disconnect()
        }
    }

    fun onBleScanResult(
        deviceAddress: String?,
        manufacturerData: ByteArray,
        rssi: Int,
    ): BleScanOutcome {
        val irk = cachedIrk
        val encKey = cachedEncKey
        var isOwnerVerified = false
        if (irk != null && deviceAddress != null) {
            if (ProximityCrypto.verifyRpa(deviceAddress, irk)) {
                isOwnerVerified = true
            } else if (isResolvablePrivateAddress(deviceAddress)) {
                // Valid RPA that does not match our AirPods' IRK -> ignore stranger with zero allocations.
                return BleScanOutcome()
            }
        }

        val snapshot = BleContinuityParser.parse(
            data = manufacturerData,
            rssi = rssi,
            encKey = if (isOwnerVerified || irk == null) encKey else null,
        ) ?: return BleScanOutcome()

        return processBleSnapshot(
            snapshot = snapshot,
            rssi = rssi,
            isOwnerVerified = isOwnerVerified,
            hasIrk = irk != null,
            hexProvider = { AapPackets.toHexString(manufacturerData, minOf(12, manufacturerData.size)) },
        )
    }

    fun onBleSnapshot(snapshot: BleContinuitySnapshot, rssi: Int, hex: String) {
        processBleSnapshot(
            snapshot = snapshot,
            rssi = rssi,
            isOwnerVerified = false,
            hasIrk = cachedIrk != null,
            hexProvider = { hex },
        )
    }

    private fun processBleSnapshot(
        snapshot: BleContinuitySnapshot,
        rssi: Int,
        isOwnerVerified: Boolean,
        hasIrk: Boolean,
        hexProvider: () -> String,
    ): BleScanOutcome {
        val nowMs = clockMs()
        val result = synchronized(stateLock) {
            val previousState = _uiState.value
            val previousTelemetry = previousState.telemetry
            val previousLidState = previousTelemetry.lidState

            val isOwnerMatch = isOwnerVerified || (
                !hasIrk && (
                    previousTelemetry.model == HeadphoneModel.UNKNOWN ||
                        previousTelemetry.detectedBleModelHex == null ||
                        previousTelemetry.model == snapshot.model
                    )
                )

            val transition = PodsSessionEngine.reduce(
                current = previousTelemetry,
                prefs = previousState.preferences,
                input = SessionInput.BleSnapshot(snapshot, rssi, isOwnerVerified),
            )
            val changed = transition.telemetry != previousTelemetry
            if (changed) {
                _uiState.value = previousState.copy(telemetry = transition.telemetry)
            }

            val alerts = evaluateBatteryAlertsLocked(
                telemetry = transition.telemetry,
                enabled = previousState.preferences.lowBatteryAlertsEnabled,
            )

            val lidResult = AutomationEngine.onBleLidState(
                state = lidAutomationState,
                lidState = snapshot.lidState,
                isOwnerMatch = isOwnerMatch,
                rssi = rssi,
                isAapConnected = transition.telemetry.isAapConnected,
                prefs = previousState.preferences,
                nowMs = nowMs,
            )
            lidAutomationState = lidResult.state

            val currentLidState = transition.telemetry.lidState
            val timeoutAction = when {
                isOwnerMatch && snapshot.lidState == CaseLidState.OPEN && currentLidState == CaseLidState.OPEN ->
                    LidTimeoutAction.SCHEDULE
                isOwnerMatch && (currentLidState == CaseLidState.CLOSED || currentLidState == CaseLidState.NOT_IN_CASE) ->
                    LidTimeoutAction.CANCEL
                else -> LidTimeoutAction.NONE
            }
            val closePopupTriggered = isOwnerMatch &&
                previousLidState == CaseLidState.OPEN &&
                currentLidState == CaseLidState.CLOSED

            BleReductionResult(
                changed = changed,
                alerts = alerts,
                autoConnectEffect = lidResult.effect,
                popupTriggered = lidResult.showPopup,
                closePopupTriggered = closePopupTriggered,
                timeoutAction = timeoutAction,
            )
        }

        if (protocolLabVisible || result.changed) {
            val verifiedTag = if (isOwnerVerified) " [IRK]" else ""
            appendLog(
                LogDirection.BLE,
                "${snapshot.model.displayName} (${snapshot.modelIdHex}) lid=${snapshot.lidState.label} rssi=$rssi$verifiedTag",
                hexProvider(),
            )
        }

        emitBatteryAlerts(result.alerts)

        var autoConnectTriggered = false
        result.autoConnectEffect?.let { effect ->
            autoConnectTriggered = true
            appendLog(LogDirection.SYS, "Auto-connect triggered (lid opened)")
            bluetoothProfilePort.connectAudioProfiles(effect.address)
            if (!aapTransport.isActiveOrConnecting) {
                aapTransport.connect(effect.address)
            }
        }
        if (result.popupTriggered) {
            appendLog(LogDirection.SYS, "Case-open popup triggered")
            _caseOpenEvents.tryEmit(Unit)
        }

        when (result.timeoutAction) {
            LidTimeoutAction.SCHEDULE -> scheduleLidTimeout()
            LidTimeoutAction.CANCEL -> cancelLidTimeout()
            LidTimeoutAction.NONE -> Unit
        }
        if (result.closePopupTriggered) {
            _caseCloseEvents.tryEmit(Unit)
        }

        return BleScanOutcome(
            autoConnectTriggered = autoConnectTriggered,
            popupTriggered = result.popupTriggered,
            closePopupTriggered = result.closePopupTriggered,
        )
    }

    fun copyableLogsText(): String {
        val entries = synchronized(logLock) { logBuffer.toList() }
        return entries.joinToString("\n") { entry ->
            val hexSuffix = if (entry.hex.isNotEmpty()) " [${entry.hex}]" else ""
            "${entry.direction.name}: ${entry.summary}$hexSuffix"
        }
    }

    private fun scheduleLidTimeout() {
        synchronized(stateLock) {
            lidTimeoutJob?.cancel()
            val token = ++lidTimeoutToken
            val timeoutMs = lidOpenTimeoutMs(_uiState.value.telemetry)
            lidTimeoutJob = scope.launch {
                delay(timeoutMs)
                val shouldEmitClose = synchronized(stateLock) {
                    if (lidTimeoutToken != token) return@synchronized false
                    val currentState = _uiState.value
                    val transition = PodsSessionEngine.reduce(
                        current = currentState.telemetry,
                        prefs = currentState.preferences,
                        input = SessionInput.BleLidTimedOut,
                    )
                    val changed = transition.telemetry != currentState.telemetry
                    if (changed) {
                        _uiState.value = currentState.copy(telemetry = transition.telemetry)
                        if (currentState.telemetry.lidState == CaseLidState.OPEN &&
                            transition.telemetry.lidState != CaseLidState.OPEN
                        ) {
                            lidAutomationState = lidAutomationState.copy(lastLidOpen = false)
                        }
                    }
                    changed
                }
                if (shouldEmitClose) {
                    _caseCloseEvents.tryEmit(Unit)
                }
            }
        }
    }

    private fun lidOpenTimeoutMs(telemetry: PodsTelemetry): Long {
        val anyBudInCaseOrDisconnected =
            telemetry.leftPlacement == EarPlacement.IN_CASE ||
                telemetry.rightPlacement == EarPlacement.IN_CASE ||
                telemetry.leftPlacement == EarPlacement.DISCONNECTED ||
                telemetry.rightPlacement == EarPlacement.DISCONNECTED
        return if (anyBudInCaseOrDisconnected) {
            LID_OPEN_TIMEOUT_IN_CASE_MS
        } else {
            LID_OPEN_TIMEOUT_OUT_OF_CASE_MS
        }
    }

    private fun cancelLidTimeout() {
        synchronized(stateLock) {
            lidTimeoutToken++
            lidTimeoutJob?.cancel()
            lidTimeoutJob = null
        }
    }

    private fun syncIdleBleWatchIfServiceStopped() {
        if (PixelPodsService.isRunning) return
        val state = _uiState.value
        val prefs = state.preferences
        val wantsIdleScan = !state.telemetry.isAapConnected &&
            (prefs.caseOpenPopupEnabled || prefs.autoConnectOnLidOpen) &&
            BluetoothPermissions.hasScan(context)

        if (wantsIdleScan) {
            BleContinuityScanner.startPendingIntentScan(context)
        } else {
            BleContinuityScanner.stopPendingIntentScan(context)
        }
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
            updateUiState {
                it.copy(
                    telemetry = it.telemetry.copy(
                        findSoundNotice = "Remove your AirPod from your ear before playing a chime",
                    ),
                )
            }
            return
        }

        updateUiState {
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
                updateUiState {
                    it.copy(telemetry = it.telemetry.copy(activeFindSoundTarget = null))
                }
            }
        }
    }

    private fun stopFindSound() {
        findBudsPort.stop()
        updateUiState {
            it.copy(telemetry = it.telemetry.copy(activeFindSoundTarget = null))
        }
    }

    private fun selectDeviceAndConnect(address: String, name: String) {
        val switchedDevice = synchronized(stateLock) {
            val previousAddress = _uiState.value.preferences.associatedAddress
            if (previousAddress != null && !previousAddress.equals(address, ignoreCase = true)) {
                cachedIrk = null
                cachedEncKey = null
                true
            } else {
                false
            }
        }
        if (switchedDevice) {
            preferencesStore.saveProximityKeys(null, null)
            applySessionInput(SessionInput.ProximityKeysLoaded(hasKeys = false))
        }

        updatePreferences { it.copy(associatedAddress = address, associatedName = name) }
        val cdmAssociated = CompanionLinkManager.isAssociated(context, address)
        updateUiState {
            it.copy(isCdmAssociated = cdmAssociated)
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
                synchronized(stateLock) {
                    earAutomationState = AutomationEngine.onDisconnected(earAutomationState)
                    lidAutomationState = AutomationEngine.onDisconnected(lidAutomationState)
                }
                cancelLidTimeout()
                applySessionInput(SessionInput.TransportDisconnected(event.error))
                syncIdleBleWatchIfServiceStopped()
            }
            is AapTransportEvent.Log -> appendLog(event.direction, event.summary, event.hex)
            is AapTransportEvent.Frame -> {
                val parsed = AapPackets.parseInbound(event.bytes)
                val isProximityKeysFrame = parsed is AapEvent.ProximityKeysUpdate ||
                    (event.bytes.size >= 5 && (event.bytes[4].toInt() and 0xFF) == OPCODE_PROXIMITY_KEYS)
                val hex = if (isProximityKeysFrame) {
                    "[redacted]"
                } else {
                    AapPackets.toHexString(event.bytes)
                }
                appendLog(LogDirection.RX, parsed.summary(), hex)
                applySessionInput(SessionInput.InboundAapEvent(parsed))
            }
        }
    }

    private fun applySessionInput(input: SessionInput): Boolean {
        val reduced = synchronized(stateLock) {
            val currentState = _uiState.value
            val transition = PodsSessionEngine.reduce(
                current = currentState.telemetry,
                prefs = currentState.preferences,
                input = input,
            )
            val changed = transition.telemetry != currentState.telemetry
            var nextPreferences = currentState.preferences
            var preferencesToPersist: PodsPreferences? = null
            var keysToPersist: Pair<ByteArray?, ByteArray?>? = null
            var batteryAlerts: List<LowBatteryAlert> = emptyList()

            if (input is SessionInput.InboundAapEvent) {
                when (val event = input.event) {
                    is AapEvent.ProximityKeysUpdate -> {
                        if (event.irk != null || event.encKey != null) {
                            val nextIrk = event.irk?.copyOf() ?: cachedIrk
                            val nextEncKey = event.encKey?.copyOf() ?: cachedEncKey
                            cachedIrk = nextIrk
                            cachedEncKey = nextEncKey
                            keysToPersist = nextIrk to nextEncKey
                        }
                    }

                    is AapEvent.ControlSettingUpdate.OneBudAnc -> {
                        if (nextPreferences.oneBudAncEnabled != event.enabled) {
                            nextPreferences = nextPreferences.copy(oneBudAncEnabled = event.enabled)
                            preferencesToPersist = nextPreferences
                        }
                    }

                    is AapEvent.BatteryUpdate -> {
                        batteryAlerts = evaluateBatteryAlertsLocked(
                            telemetry = transition.telemetry,
                            enabled = nextPreferences.lowBatteryAlertsEnabled,
                        )
                    }

                    else -> Unit
                }
            }

            if (changed || preferencesToPersist != null) {
                _uiState.value = currentState.copy(
                    telemetry = transition.telemetry,
                    preferences = nextPreferences,
                )
            }

            val lidClosedByAap = input is SessionInput.InboundAapEvent &&
                (input.event is AapEvent.BatteryUpdate || input.event is AapEvent.EarDetectionUpdate) &&
                currentState.telemetry.lidState == CaseLidState.OPEN &&
                transition.telemetry.lidState == CaseLidState.CLOSED
            if (lidClosedByAap) {
                lidAutomationState = lidAutomationState.copy(lastLidOpen = false)
            }
            val aapConnectionChanged =
                currentState.telemetry.isAapConnected != transition.telemetry.isAapConnected

            SessionReductionResult(
                changed = changed,
                telemetry = transition.telemetry,
                effects = transition.effects,
                preferencesToPersist = preferencesToPersist,
                keysToPersist = keysToPersist,
                batteryAlerts = batteryAlerts,
                lidClosedByAap = lidClosedByAap,
                aapConnectionChanged = aapConnectionChanged,
            )
        }

        reduced.preferencesToPersist?.let { preferencesStore.save(it) }
        reduced.keysToPersist?.let { (irk, encKey) ->
            preferencesStore.saveProximityKeys(irk, encKey)
            appendLog(LogDirection.SYS, "Saved proximity keys (redacted)")
        }
        emitBatteryAlerts(reduced.batteryAlerts)
        if (reduced.lidClosedByAap) {
            cancelLidTimeout()
            _caseCloseEvents.tryEmit(Unit)
        }
        if (reduced.aapConnectionChanged) {
            syncEqualizer()
        }

        if (input is SessionInput.InboundAapEvent && input.event is AapEvent.EarDetectionUpdate) {
            // Auto-stop chime immediately if user places a bud in their ear.
            val activeTarget = reduced.telemetry.activeFindSoundTarget
            if (activeTarget != null) {
                val inEarConflict = when (activeTarget) {
                    FindBudsTarget.LEFT -> reduced.telemetry.leftPlacement == EarPlacement.IN_EAR
                    FindBudsTarget.RIGHT -> reduced.telemetry.rightPlacement == EarPlacement.IN_EAR
                    FindBudsTarget.BOTH -> reduced.telemetry.leftPlacement == EarPlacement.IN_EAR ||
                        reduced.telemetry.rightPlacement == EarPlacement.IN_EAR
                }
                if (inEarConflict) stopFindSound()
            }

            val isMusicActive = mediaControlPort.isMusicActive()
            val isInCall = mediaControlPort.isInCall()
            val nowMs = clockMs()
            val earEffect = synchronized(stateLock) {
                val earResult = AutomationEngine.onEarPlacementChanged(
                    state = earAutomationState,
                    left = reduced.telemetry.leftPlacement,
                    right = reduced.telemetry.rightPlacement,
                    prefs = _uiState.value.preferences,
                    isMusicActive = isMusicActive,
                    isInCall = isInCall,
                    nowMs = nowMs,
                )
                earAutomationState = earResult.state
                earResult.effect
            }
            when (earEffect) {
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

        if (reduced.effects.isNotEmpty()) {
            scope.launch {
                reduced.effects.forEachIndexed { index, effect ->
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
        return reduced.changed
    }

    private fun evaluateBatteryAlertsLocked(
        telemetry: PodsTelemetry,
        enabled: Boolean,
    ): List<LowBatteryAlert> {
        val result = BatteryAlertEngine.evaluate(
            state = batteryAlertState,
            left = telemetry.leftBattery,
            right = telemetry.rightBattery,
            case = telemetry.caseBattery,
            enabled = enabled,
        )
        batteryAlertState = result.state
        return result.alerts
    }

    private fun emitBatteryAlerts(alerts: List<LowBatteryAlert>) {
        alerts.forEach { alert ->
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
            delay(90)
            aapTransport.send(AapPackets.requestProximityKeys(), "Request Proximity Keys")
        }
    }

    private fun sendAapCommand(
        bytes: ByteArray,
        description: String,
        optimisticUpdate: (PodsTelemetry.() -> PodsTelemetry)? = null,
        revertUpdate: (PodsTelemetry.() -> PodsTelemetry)? = null,
        onSuccess: (() -> Unit)? = null,
    ) {
        if (optimisticUpdate != null) {
            updateUiState { it.copy(telemetry = it.telemetry.optimisticUpdate()) }
        }
        scope.launch {
            val sent = aapTransport.send(bytes, description)
            if (sent) {
                onSuccess?.invoke()
            } else {
                updateUiState { current ->
                    val reverted = if (current.telemetry.isAapConnected && revertUpdate != null) {
                        current.telemetry.revertUpdate()
                    } else {
                        current.telemetry
                    }
                    current.copy(
                        telemetry = reverted.copy(lastError = "Write failed: $description"),
                    )
                }
            }
        }
    }

    private fun updateUiState(transform: (PodsUiState) -> PodsUiState) {
        synchronized(stateLock) {
            _uiState.value = transform(_uiState.value)
        }
    }

    private fun updatePreferences(transform: (PodsPreferences) -> PodsPreferences) {
        val next = synchronized(stateLock) {
            val current = _uiState.value
            val updated = transform(current.preferences)
            _uiState.value = current.copy(preferences = updated)
            updated
        }
        preferencesStore.save(next)
    }

    private fun appendLog(direction: LogDirection, summary: String, hex: String = "") {
        val entry = ProtocolLogEntry(
            id = logIdSeq.incrementAndGet(),
            timestampMs = System.currentTimeMillis(),
            direction = direction,
            summary = summary,
            hex = hex,
        )
        val snapshot = synchronized(logLock) {
            if (logBuffer.size >= MAX_LOG_ENTRIES) {
                logBuffer.removeLast()
            }
            logBuffer.addFirst(entry)
            if (protocolLabVisible) logBuffer.toList() else null
        }
        if (snapshot != null) {
            _protocolLog.value = snapshot
        }
    }

    private fun isResolvablePrivateAddress(macAddress: String): Boolean {
        val trimmed = macAddress.trim()
        if (trimmed.length != 17) return false
        if (trimmed[2] != ':' || trimmed[5] != ':' || trimmed[8] != ':' ||
            trimmed[11] != ':' || trimmed[14] != ':'
        ) {
            return false
        }
        val hi = trimmed[0].digitToIntOrNull(16) ?: return false
        val lo = trimmed[1].digitToIntOrNull(16) ?: return false
        val b0 = (hi shl 4) or lo
        return (b0 and RPA_TYPE_MASK) == RPA_TYPE_BITS
    }

    private enum class LidTimeoutAction {
        NONE,
        SCHEDULE,
        CANCEL,
    }

    private data class BleReductionResult(
        val changed: Boolean,
        val alerts: List<LowBatteryAlert>,
        val autoConnectEffect: AutomationEffect.AutoConnectAudio?,
        val popupTriggered: Boolean,
        val closePopupTriggered: Boolean,
        val timeoutAction: LidTimeoutAction,
    )

    private data class SessionReductionResult(
        val changed: Boolean,
        val telemetry: PodsTelemetry,
        val effects: List<SessionEffect>,
        val preferencesToPersist: PodsPreferences?,
        val keysToPersist: Pair<ByteArray?, ByteArray?>?,
        val batteryAlerts: List<LowBatteryAlert>,
        val lidClosedByAap: Boolean,
        val aapConnectionChanged: Boolean,
    )

    private companion object {
        const val MAX_LOG_ENTRIES = 200
        const val LID_OPEN_TIMEOUT_IN_CASE_MS = 7_000L
        const val LID_OPEN_TIMEOUT_OUT_OF_CASE_MS = 10_000L
        const val OPCODE_PROXIMITY_KEYS = 0x31
        const val RPA_TYPE_MASK = 0xC0
        const val RPA_TYPE_BITS = 0x40
    }
}
