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
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.pixelpods.app.MainActivity
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.R
import com.pixelpods.app.model.BatteryReading
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.HeadphoneCapabilities
import com.pixelpods.app.model.ListeningMode
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.ui.CaseOpenSheetActivity
import com.pixelpods.app.widget.PixelPodsWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class PixelPodsService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null
    private var alertJob: Job? = null
    private var caseOpenJob: Job? = null
    private var bleScanner: BleContinuityScanner? = null

    @Volatile
    private var foregroundStarted = false

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val repo = (application as PixelPodsApp).repository
            when (intent.action) {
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
                }

                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    when (btState) {
                        BluetoothAdapter.STATE_OFF,
                        BluetoothAdapter.STATE_TURNING_OFF,
                        -> bleScanner?.onBluetoothStateChanged(enabled = false)

                        BluetoothAdapter.STATE_ON -> {
                            val aapConnected = repo.uiState.value.telemetry.isAapConnected
                            if (!aapConnected) {
                                bleScanner?.onBluetoothStateChanged(enabled = true, lowPower = true)
                            }
                            repo.refreshBondedDevices()
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        registerBluetoothReceiver()

        val repo = (application as PixelPodsApp).repository
        bleScanner = BleContinuityScanner(this) { snapshot, rssi, hex ->
            repo.onBleSnapshot(snapshot, rssi, hex)
        }

        stateJob = scope.launch {
            repo.uiState
                .map { state -> NotificationProjection.from(state) }
                .distinctUntilChanged()
                .collectLatest { proj ->
                    if (proj.isAapConnected) {
                        bleScanner?.stop()
                    } else if (BluetoothPermissions.hasScan(this@PixelPodsService)) {
                        bleScanner?.start(lowPower = true)
                    }

                    PixelPodsTileService.requestUpdate(this@PixelPodsService)
                    PixelPodsWidget.requestUpdate(this@PixelPodsService)

                    if (foregroundStarted && BluetoothPermissions.hasConnect(this@PixelPodsService)) {
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION_ID, buildNotification(proj))
                    }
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
                handleCaseOpenEvent(repo.uiState.value)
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

        if (!projection.isAapConnected) {
            bleScanner?.start(lowPower = true)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        foregroundStarted = false
        stateJob?.cancel()
        alertJob?.cancel()
        caseOpenJob?.cancel()
        bleScanner?.stop()
        runCatching { unregisterReceiver(btReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerBluetoothReceiver() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        registerReceiver(btReceiver, filter, RECEIVER_EXPORTED)
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val statusChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(statusChannel)
        }
        if (manager.getNotificationChannel(ALERT_CHANNEL_ID) == null) {
            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                getString(R.string.alert_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.alert_channel_desc)
            }
            manager.createNotificationChannel(alertChannel)
        }
        if (manager.getNotificationChannel(CASE_OPEN_CHANNEL_ID) == null) {
            val caseOpenChannel = NotificationChannel(
                CASE_OPEN_CHANNEL_ID,
                getString(R.string.case_open_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = getString(R.string.case_open_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(caseOpenChannel)
        }
    }

    private fun handleCaseOpenEvent(state: PodsUiState) {
        val sheetIntent = Intent(this, CaseOpenSheetActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        if (Settings.canDrawOverlays(this)) {
            runCatching { startActivity(sheetIntent) }
            return
        }

        if (!BluetoothPermissions.hasNotifications(this)) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val pending = PendingIntent.getActivity(
            this,
            30,
            sheetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val t = state.telemetry
        val left = t.leftBattery.clampedLevel?.let { "L $it%" } ?: "L --"
        val right = t.rightBattery.clampedLevel?.let { "R $it%" } ?: "R --"
        val casePct = t.caseBattery.clampedLevel?.let { "Case $it%" } ?: "Case --"
        val notification = NotificationCompat.Builder(this, CASE_OPEN_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pixelpods)
            .setContentTitle("${state.displayDeviceName} ready")
            .setContentText("$left  ·  $right  ·  $casePct")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setTimeoutAfter(12_000L)
            .build()
        manager.notify(CASE_OPEN_NOTIFICATION_ID, notification)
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

    companion object {
        private const val CHANNEL_ID = "pixelpods_status"
        private const val ALERT_CHANNEL_ID = "pixelpods_alerts"
        private const val CASE_OPEN_CHANNEL_ID = "pixelpods_case_open"
        private const val NOTIFICATION_ID = 1001
        private const val ALERT_NOTIFICATION_BASE_ID = 2000
        private const val CASE_OPEN_NOTIFICATION_ID = 3001
        private const val ACTION_SET_LISTENING_MODE = "com.pixelpods.app.action.SET_LISTENING_MODE"
        private const val EXTRA_MODE_BYTE = "mode_byte"

        fun startIfPermitted(context: Context) {
            if (!BluetoothPermissions.hasConnect(context)) return
            val intent = Intent(context, PixelPodsService::class.java)
            runCatching {
                context.startForegroundService(intent)
            }
        }
    }
}
