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
import androidx.core.app.NotificationCompat
import com.pixelpods.app.MainActivity
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.R
import com.pixelpods.app.model.PodsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PixelPodsService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null
    private var bleScanner: BleContinuityScanner? = null

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val repo = (application as PixelPodsApp).repository
            val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> repo.onAclConnected(device)
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> repo.onAclDisconnected(device)
                BluetoothAdapter.ACTION_STATE_CHANGED -> repo.refreshBondedDevices()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        registerBluetoothReceiver()

        val repo = (application as PixelPodsApp).repository
        bleScanner = BleContinuityScanner(this) { snapshot, hex ->
            repo.onBleSnapshot(snapshot, hex)
        }
        bleScanner?.start(lowPower = false)

        stateJob = scope.launch {
            repo.state.collectLatest { state ->
                if (BluetoothPermissions.hasConnect(this@PixelPodsService)) {
                    val manager = getSystemService(NotificationManager::class.java)
                    manager?.notify(NOTIFICATION_ID, buildNotification(state))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android 17 strictly requires BLUETOOTH_CONNECT to be granted before starting a
        // connectedDevice foreground service.
        if (!BluetoothPermissions.hasConnect(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val repo = (application as PixelPodsApp).repository
        val notification = buildNotification(repo.state.value)
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        bleScanner?.start(lowPower = false)
        return START_STICKY
    }

    override fun onDestroy() {
        stateJob?.cancel()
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
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(state: PodsState): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = if (state.isAapConnected) {
            "${state.displayDeviceName} · ${state.listeningMode.label}"
        } else {
            "${state.displayDeviceName} · ${state.status.label}"
        }

        val left = state.leftBattery.clampedLevel?.let { "L $it%" } ?: "L --"
        val right = state.rightBattery.clampedLevel?.let { "R $it%" } ?: "R --"
        val casePct = state.caseBattery.clampedLevel?.let { "Case $it%" } ?: "Case --"
        val text = "$left  ·  $right  ·  $casePct"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "pixelpods_status"
        private const val NOTIFICATION_ID = 1001

        fun startIfPermitted(context: Context) {
            if (!BluetoothPermissions.hasConnect(context)) return
            val intent = Intent(context, PixelPodsService::class.java)
            context.startForegroundService(intent)
        }
    }
}
