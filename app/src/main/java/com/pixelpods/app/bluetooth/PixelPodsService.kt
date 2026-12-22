package com.pixelpods.app.bluetooth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.pixelpods.app.MainActivity
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.R
import com.pixelpods.app.data.PodsRepository
import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.HeadphoneCapabilities
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.ui.CaseOpenOverlayController
import com.pixelpods.app.ui.CaseOpenSheetActivity
import com.pixelpods.app.widget.PixelPodsWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class PixelPodsService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null
    private var scanPolicyJob: Job? = null
    private var alertJob: Job? = null
    private var caseOpenJob: Job? = null
    private var caseCloseJob: Job? = null
    private var burstStepDownJob: Job? = null
    private var idleStopJob: Job? = null
    private var bleScanner: BleContinuityScanner? = null

    @Volatile
    private var foregroundStarted = false

    @Volatile
    private var isScreenInteractive = true

    private val btAndScreenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val repo = (application as PixelPodsApp).repository
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    updateBleScanPolicy(triggerBurst = true)
                }

                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    burstStepDownJob?.cancel()
                    burstStepDownJob = null
                    bleScanner?.stop()
                    BleContinuityScanner.stopPendingIntentScan(this@PixelPodsService)
                }

                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val transport = intent.getIntExtra(
                        BluetoothDevice.EXTRA_TRANSPORT,
                        BluetoothDevice.TRANSPORT_AUTO,
                    )
                    if (transport == BluetoothDevice.TRANSPORT_LE) return
                    val device = intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java,
                    )
                    repo.onAclConnected(device)
                    updateBleScanPolicy(triggerBurst = true)
                    evaluateServiceLifecycle()
                }

                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val transport = intent.getIntExtra(
                        BluetoothDevice.EXTRA_TRANSPORT,
                        BluetoothDevice.TRANSPORT_AUTO,
                    )
                    if (transport == BluetoothDevice.TRANSPORT_LE) return
                    val device = intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java,
                    )
                    repo.onAclDisconnected(device)
                    evaluateServiceLifecycle()
                }

                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    when (btState) {
                        BluetoothAdapter.STATE_OFF,
                        BluetoothAdapter.STATE_TURNING_OFF,
                        -> {
                            burstStepDownJob?.cancel()
                            burstStepDownJob = null
                            bleScanner?.onBluetoothStateChanged(enabled = false)
                            BleContinuityScanner.stopPendingIntentScan(this@PixelPodsService)
                            runCatching { CaseOpenOverlayController.dismiss() }
                            cancelCaseOpenNotification(this@PixelPodsService)
                            stopSelfCleanly(handoffToPendingIntent = false)
                        }

                        BluetoothAdapter.STATE_ON -> {
                            repo.refreshBondedDevices()
                            updateBleScanPolicy(triggerBurst = true)
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        isScreenInteractive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        ensureChannels(this)
        registerReceivers()

        val repo = (application as PixelPodsApp).repository
        bleScanner = BleContinuityScanner(this) { address, data, rssi ->
            scope.launch {
                repo.onBleScanResult(address, data, rssi)
            }
        }

        stateJob = scope.launch {
            repo.uiState
                .map { state -> NotificationProjection.from(state) }
                .distinctUntilChanged()
                .collectLatest { proj ->
                    PixelPodsTileService.requestUpdate(this@PixelPodsService)
                    PixelPodsWidget.requestUpdate(this@PixelPodsService)

                    if (foregroundStarted && BluetoothPermissions.hasConnect(this@PixelPodsService)) {
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION_ID, buildNotification(proj))
                    }
                    evaluateServiceLifecycle()
                }
        }

        scanPolicyJob = scope.launch {
            var previousForeground = repo.isAppForeground.value
            combine(
                repo.uiState.map { ScanPolicyProjection.from(it) }.distinctUntilChanged(),
                repo.isAppForeground,
            ) { scanProj, isForeground ->
                scanProj to isForeground
            }
                .distinctUntilChanged()
                .collect { (_, isForeground) ->
                    val enteredForeground = !previousForeground && isForeground
                    previousForeground = isForeground
                    updateBleScanPolicy(triggerBurst = enteredForeground)
                    evaluateServiceLifecycle()
                }
        }

        alertJob = scope.launch {
            repo.lowBatteryAlerts.collect { alert ->
                if (BluetoothPermissions.hasNotifications(this@PixelPodsService)) {
                    postLowBatteryNotification(alert)
                }
            }
        }

        caseOpenJob = scope.launch {
            repo.caseOpenEvents.collect {
                handleCaseOpenEvent(repo)
            }
        }

        caseCloseJob = scope.launch {
            repo.caseCloseEvents.collect {
                runCatching { CaseOpenOverlayController.dismiss() }
                cancelCaseOpenNotification(this@PixelPodsService)
                evaluateServiceLifecycle()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!BluetoothPermissions.hasConnect(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val repo = (application as PixelPodsApp).repository
        if (intent?.action == ACTION_SET_LISTENING_MODE) {
            val modeByte = intent.getByteExtra(EXTRA_MODE_BYTE, 0)
            ListeningMode.fromAapByte(modeByte)?.let { mode ->
                repo.dispatch(PodsAction.SetListeningMode(mode))
            }
        }

        val projection = NotificationProjection.from(repo.uiState.value)

        if (foregroundStarted && intent?.action == ACTION_SET_LISTENING_MODE) {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification(projection))
            evaluateServiceLifecycle()
            return START_NOT_STICKY
        }

        try {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(projection),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            foregroundStarted = true
        } catch (_: IllegalStateException) {
            stopSelf()
            return START_NOT_STICKY
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }

        updateBleScanPolicy(triggerBurst = true)
        evaluateServiceLifecycle()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        foregroundStarted = false
        stateJob?.cancel()
        scanPolicyJob?.cancel()
        alertJob?.cancel()
        caseOpenJob?.cancel()
        caseCloseJob?.cancel()
        burstStepDownJob?.cancel()
        idleStopJob?.cancel()
        bleScanner?.stop()
        runCatching { unregisterReceiver(btAndScreenReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerReceivers() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(btAndScreenReceiver, filter, RECEIVER_EXPORTED)
    }

    private fun shouldScanBle(state: PodsUiState, isAppForeground: Boolean): Boolean {
        if (!BluetoothPermissions.hasScan(this)) return false
        if (!isScreenInteractive && !isAppForeground) return false
        val prefs = state.preferences
        // Keep BLE scanning even while AAP is connected whenever foregrounded or case-lid features
        // are enabled, so live lid open/closed transitions and encrypted case battery stay accurate.
        return isAppForeground ||
            prefs.caseOpenPopupEnabled ||
            prefs.autoConnectOnLidOpen ||
            !state.telemetry.isAapConnected
    }

    private fun updateBleScanPolicy(triggerBurst: Boolean) {
        val repo = (application as PixelPodsApp).repository
        val state = repo.uiState.value
        val isForeground = repo.isAppForeground.value

        if (!shouldScanBle(state, isForeground)) {
            burstStepDownJob?.cancel()
            burstStepDownJob = null
            bleScanner?.stop()
            BleContinuityScanner.stopPendingIntentScan(this)
            return
        }

        if (triggerBurst) {
            bleScanner?.start(lowPower = false)
            burstStepDownJob?.cancel()
            burstStepDownJob = scope.launch {
                delay(BALANCED_BURST_MS)
                val latestState = repo.uiState.value
                val latestFg = repo.isAppForeground.value
                if (shouldScanBle(latestState, latestFg)) {
                    bleScanner?.start(lowPower = true)
                }
            }
        } else if (burstStepDownJob?.isActive != true) {
            bleScanner?.start(lowPower = true)
        }
    }

    private fun evaluateServiceLifecycle() {
        val repo = (application as PixelPodsApp).repository
        val state = repo.uiState.value
        val isForeground = repo.isAppForeground.value
        val status = state.telemetry.status
        val isConnectingOrConnected = status == ConnectionStatus.CONNECTED_AAP ||
            status == ConnectionStatus.CONNECTING_L2CAP

        if (isConnectingOrConnected || isForeground) {
            idleStopJob?.cancel()
            idleStopJob = null
            return
        }

        if (idleStopJob?.isActive == true) return
        idleStopJob = scope.launch {
            delay(IDLE_STOP_GRACE_MS)
            while (true) {
                val latestState = repo.uiState.value
                val latestFg = repo.isAppForeground.value
                val latestStatus = latestState.telemetry.status
                val activeConnection = latestStatus == ConnectionStatus.CONNECTED_AAP ||
                    latestStatus == ConnectionStatus.CONNECTING_L2CAP
                if (activeConnection || latestFg) {
                    return@launch
                }
                if (!CaseOpenOverlayController.isShowing) {
                    stopSelfCleanly(handoffToPendingIntent = true)
                    return@launch
                }
                delay(OVERLAY_RECHECK_MS)
            }
        }
    }

    private fun stopSelfCleanly(handoffToPendingIntent: Boolean) {
        idleStopJob?.cancel()
        idleStopJob = null
        burstStepDownJob?.cancel()
        burstStepDownJob = null
        bleScanner?.stop()

        val repo = (application as PixelPodsApp).repository
        val prefs = repo.uiState.value.preferences
        val wantsIdleBleWatch = handoffToPendingIntent &&
            (prefs.caseOpenPopupEnabled || prefs.autoConnectOnLidOpen) &&
            BluetoothPermissions.hasScan(this)

        if (wantsIdleBleWatch) {
            BleContinuityScanner.startPendingIntentScan(this)
        } else {
            BleContinuityScanner.stopPendingIntentScan(this)
        }

        if (foregroundStarted) {
            foregroundStarted = false
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        }
        stopSelf()
    }

    private fun handleCaseOpenEvent(repo: PodsRepository) {
        if (!isScreenInteractive && !repo.isAppForeground.value) return
        val shown = runCatching {
            CaseOpenOverlayController.show(this, repo)
        }.getOrDefault(false)
        if (shown) {
            cancelCaseOpenNotification(this)
            return
        }
        showCaseOpenFallbackNotification(this, repo.uiState.value)
    }

    private fun postLowBatteryNotification(alert: com.pixelpods.app.protocol.LowBatteryAlert) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            10 + alert.component.ordinal,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pixelpods)
            .setContentTitle("${alert.component.label} battery low")
            .setContentText("${alert.level}% remaining")
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(ALERT_NOTIFICATION_BASE_ID + alert.component.ordinal, notification)
    }

    private fun buildNotification(proj: NotificationProjection): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (proj.isAapConnected) {
            "${proj.deviceName} · ${proj.listeningMode.label}"
        } else {
            "${proj.deviceName} · ${proj.status.label}"
        }

        val left = proj.left.clampedLevel?.let { "L $it%" } ?: "L --"
        val right = proj.right.clampedLevel?.let { "R $it%" } ?: "R --"
        val casePct = proj.case.clampedLevel?.let { "Case $it%" } ?: "Case --"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pixelpods)
            .setContentTitle(title)
            .setContentText("$left  ·  $right  ·  $casePct")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)

        if (proj.isAapConnected) {
            val actionModes = quickActionModes(proj.listeningMode, proj.capabilities)
            actionModes.forEach { mode ->
                val actionLabel = when (mode) {
                    ListeningMode.ANC -> "ANC"
                    ListeningMode.TRANSPARENCY -> "Transparent"
                    ListeningMode.ADAPTIVE -> "Adaptive"
                    ListeningMode.OFF -> "Off"
                }
                val actionIntent = Intent(this, PixelPodsService::class.java).apply {
                    action = ACTION_SET_LISTENING_MODE
                    putExtra(EXTRA_MODE_BYTE, mode.aapByte)
                }
                val pending = PendingIntent.getService(
                    this,
                    mode.aapByte.toInt(),
                    actionIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder.addAction(0, actionLabel, pending)
            }
        }

        return builder.build()
    }

    private fun quickActionModes(
        current: ListeningMode,
        caps: HeadphoneCapabilities,
    ): List<ListeningMode> {
        val candidates = buildList {
            if (caps.supportsAnc) add(ListeningMode.ANC)
            if (caps.supportsTransparency) add(ListeningMode.TRANSPARENCY)
            if (caps.supportsAdaptiveAudio) add(ListeningMode.ADAPTIVE)
            add(ListeningMode.OFF)
        }
        val filtered = candidates.filter { it != current }
        return if (filtered.size <= 3) filtered else filtered.take(3)
    }

    private data class NotificationProjection(
        val deviceName: String,
        val status: ConnectionStatus,
        val isAapConnected: Boolean,
        val listeningMode: ListeningMode,
        val capabilities: HeadphoneCapabilities,
        val left: BatteryReading,
        val right: BatteryReading,
        val case: BatteryReading,
    ) {
        companion object {
            fun from(state: PodsUiState): NotificationProjection = NotificationProjection(
                deviceName = state.displayDeviceName,
                status = state.telemetry.status,
                isAapConnected = state.telemetry.isAapConnected,
                listeningMode = state.telemetry.listeningMode,
                capabilities = state.telemetry.model.capabilities,
                left = state.telemetry.leftBattery,
                right = state.telemetry.rightBattery,
                case = state.telemetry.caseBattery,
            )
        }
    }

    private data class ScanPolicyProjection(
        val isAapConnected: Boolean,
        val caseOpenPopupEnabled: Boolean,
        val autoConnectOnLidOpen: Boolean,
    ) {
        companion object {
            fun from(state: PodsUiState): ScanPolicyProjection = ScanPolicyProjection(
                isAapConnected = state.telemetry.isAapConnected,
                caseOpenPopupEnabled = state.preferences.caseOpenPopupEnabled,
                autoConnectOnLidOpen = state.preferences.autoConnectOnLidOpen,
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "pixelpods_status"
        private const val ALERT_CHANNEL_ID = "pixelpods_alerts"
        private const val CASE_OPEN_CHANNEL_ID = "pixelpods_case_open"
        private const val NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_BASE_ID = 2000
        private const val CASE_OPEN_NOTIFICATION_ID = 3001
        private const val ACTION_SET_LISTENING_MODE = "com.pixelpods.app.action.SET_LISTENING_MODE"
        private const val EXTRA_MODE_BYTE = "mode_byte"
        private const val BALANCED_BURST_MS = 8_000L
        private const val IDLE_STOP_GRACE_MS = 12_000L
        private const val OVERLAY_RECHECK_MS = 3_000L

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startIfPermitted(context: Context) {
            if (!BluetoothPermissions.hasConnect(context)) return
            val intent = Intent(context, PixelPodsService::class.java)
            runCatching {
                context.startForegroundService(intent)
            }
        }

        fun ensureChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val statusChannel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notification_channel_desc)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(statusChannel)
            }
            if (manager.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
                val alertChannel = NotificationChannel(
                    ALERT_CHANNEL_ID,
                    context.getString(R.string.alert_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.alert_channel_desc)
                }
                manager.createNotificationChannel(alertChannel)
            }
            if (manager.getNotificationChannel(CASE_OPEN_CHANNEL_ID) == null) {
                val caseOpenChannel = NotificationChannel(
                    CASE_OPEN_CHANNEL_ID,
                    context.getString(R.string.case_open_channel_name),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = context.getString(R.string.case_open_channel_desc)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(caseOpenChannel)
            }
        }

        fun showCaseOpenFallbackNotification(context: Context, state: PodsUiState) {
            val appContext = context.applicationContext
            if (!BluetoothPermissions.hasNotifications(appContext)) return
            ensureChannels(appContext)
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
            val sheetIntent = Intent(appContext, CaseOpenSheetActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pending = PendingIntent.getActivity(
                appContext,
                30,
                sheetIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val t = state.telemetry
            val left = t.leftBattery.clampedLevel?.let { "L $it%" } ?: "L --"
            val right = t.rightBattery.clampedLevel?.let { "R $it%" } ?: "R --"
            val casePct = t.caseBattery.clampedLevel?.let { "Case $it%" } ?: "Case --"
            val notification = NotificationCompat.Builder(appContext, CASE_OPEN_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_pixelpods)
                .setContentTitle("${state.displayDeviceName} ready")
                .setContentText("$left  ·  $right  ·  $casePct")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setTimeoutAfter(12_000L)
                .build()
            manager.notify(CASE_OPEN_NOTIFICATION_ID, notification)
        }

        fun cancelCaseOpenNotification(context: Context) {
            val manager = context.applicationContext.getSystemService(NotificationManager::class.java) ?: return
            runCatching { manager.cancel(CASE_OPEN_NOTIFICATION_ID) }
        }
    }
}
