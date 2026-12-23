package com.pixelpods.app.bluetooth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.R
import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.EarPlacement
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsUiState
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
        ensureSilentForegroundChannel(this)
        registerReceivers()

        val repo = (application as PixelPodsApp).repository
        bleScanner = BleContinuityScanner(this) { address, data, rssi ->
            scope.launch {
                repo.onBleScanResult(address, data, rssi)
            }
        }

        stateJob = scope.launch {
            repo.uiState
                .map { state -> SurfaceSyncProjection.from(state) }
                .distinctUntilChanged()
                .collectLatest {
                    PixelPodsTileService.requestUpdate(this@PixelPodsService)
                    PixelPodsWidget.requestUpdate(this@PixelPodsService)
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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!BluetoothPermissions.hasConnect(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!foregroundStarted) {
            try {
                startForeground(
                    FOREGROUND_ID,
                    buildMinimalForegroundNotification(),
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
        // Keep BLE scanning while foregrounded or when lid-open auto-connect / disconnected discovery needs it.
        return isAppForeground ||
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

        if (isForeground && isScreenInteractive) {
            burstStepDownJob?.cancel()
            burstStepDownJob = null
            bleScanner?.start(lowPower = false)
            return
        }

        if (triggerBurst) {
            bleScanner?.start(lowPower = false)
            burstStepDownJob?.cancel()
            burstStepDownJob = scope.launch {
                delay(BALANCED_BURST_MS)
                val latestState = repo.uiState.value
                val latestFg = repo.isAppForeground.value
                if (shouldScanBle(latestState, latestFg) && !latestFg) {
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
            val latestState = repo.uiState.value
            val latestFg = repo.isAppForeground.value
            val latestStatus = latestState.telemetry.status
            val activeConnection = latestStatus == ConnectionStatus.CONNECTED_AAP ||
                latestStatus == ConnectionStatus.CONNECTING_L2CAP
            if (!activeConnection && !latestFg) {
                stopSelfCleanly(handoffToPendingIntent = true)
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
            prefs.autoConnectOnLidOpen &&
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

    private fun buildMinimalForegroundNotification(): Notification =
        NotificationCompat.Builder(this, LINK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pixelpods)
            .setContentTitle(getString(R.string.app_name))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    private data class SurfaceSyncProjection(
        val deviceName: String,
        val status: ConnectionStatus,
        val isAapConnected: Boolean,
        val listeningMode: ListeningMode,
        val left: BatteryReading,
        val right: BatteryReading,
        val case: BatteryReading,
        val lidState: CaseLidState,
        val leftPlacement: EarPlacement,
        val rightPlacement: EarPlacement,
    ) {
        companion object {
            fun from(state: PodsUiState): SurfaceSyncProjection = SurfaceSyncProjection(
                deviceName = state.displayDeviceName,
                status = state.telemetry.status,
                isAapConnected = state.telemetry.isAapConnected,
                listeningMode = state.telemetry.listeningMode,
                left = state.telemetry.leftBattery,
                right = state.telemetry.rightBattery,
                case = state.telemetry.caseBattery,
                lidState = state.telemetry.lidState,
                leftPlacement = state.telemetry.leftPlacement,
                rightPlacement = state.telemetry.rightPlacement,
            )
        }
    }

    private data class ScanPolicyProjection(
        val isAapConnected: Boolean,
        val autoConnectOnLidOpen: Boolean,
    ) {
        companion object {
            fun from(state: PodsUiState): ScanPolicyProjection = ScanPolicyProjection(
                isAapConnected = state.telemetry.isAapConnected,
                autoConnectOnLidOpen = state.preferences.autoConnectOnLidOpen,
            )
        }
    }

    companion object {
        private const val LINK_CHANNEL_ID = "pixelpods_link"
        private val LEGACY_CHANNEL_IDS = listOf(
            "pixelpods_alerts",
            "pixelpods_case_open",
            "pixelpods_status",
        )
        private const val FOREGROUND_ID = 1001
        private const val BALANCED_BURST_MS = 8_000L
        private const val IDLE_STOP_GRACE_MS = 12_000L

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

        private fun ensureSilentForegroundChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            LEGACY_CHANNEL_IDS.forEach { legacyId ->
                runCatching { manager.deleteNotificationChannel(legacyId) }
            }
            if (manager.getNotificationChannel(LINK_CHANNEL_ID) == null) {
                val linkChannel = NotificationChannel(
                    LINK_CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_MIN,
                ).apply {
                    description = context.getString(R.string.notification_channel_description)
                    setShowBadge(false)
                    setSound(null, null)
                    enableLights(false)
                    enableVibration(false)
                }
                manager.createNotificationChannel(linkChannel)
            }
        }
    }
}
