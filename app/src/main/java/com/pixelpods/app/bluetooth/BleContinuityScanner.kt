package com.pixelpods.app.bluetooth

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.pixelpods.app.protocol.BleContinuityParser
import java.util.concurrent.ConcurrentHashMap

/**
 * Battery-lean BLE scanner filtered exclusively to Apple Manufacturer ID 0x004C with the
 * `0x07 0x19` Proximity Pairing header so unrelated Apple devices never wake the CPU.
 *
 * Supports both active [ScanCallback] scanning (used while the foreground service is active)
 * and hardware-offloaded [PendingIntent] scanning targeting [BleScanReceiver] while idle.
 */
class BleContinuityScanner(
    private val context: Context,
    private val onRawResult: (deviceAddress: String?, manufacturerData: ByteArray, rssi: Int) -> Unit,
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private var activeScanner: BluetoothLeScanner? = null

    @Volatile
    private var scanning = false

    @Volatile
    private var currentLowPower: Boolean? = null

    private val lastEmitByAddress = ConcurrentHashMap<String, LastEmit>()

    private data class LastEmit(
        val timestampMs: Long,
        val statusWord: Int?,
    )

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            for (result in results) {
                handleResult(result)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            currentLowPower = null
            activeScanner = null
        }
    }

    private fun handleResult(result: ScanResult) {
        val payload = result.scanRecord
            ?.getManufacturerSpecificData(BleContinuityParser.APPLE_MANUFACTURER_ID)
            ?: return

        val address = result.device?.address
        val key = address ?: UNKNOWN_DEVICE_KEY
        val now = SystemClock.elapsedRealtime()
        val statusWord = BleContinuityParser.extractStatusWord(payload)
        val throttleMs = if (currentLowPower == false) {
            BALANCED_THROTTLE_MS
        } else {
            LOW_POWER_THROTTLE_MS
        }
        val last = lastEmitByAddress[key]
        val statusChanged = statusWord != null && last != null && statusWord != last.statusWord
        if (!statusChanged && last != null && now - last.timestampMs < throttleMs) return
        if (lastEmitByAddress.size >= MAX_TRACKED_ADDRESSES) {
            lastEmitByAddress.clear()
        }
        lastEmitByAddress[key] = LastEmit(now, statusWord)

        onRawResult(address, payload, result.rssi)
    }

    @SuppressLint("MissingPermission")
    fun start(lowPower: Boolean = true) {
        if (!BluetoothPermissions.hasScan(context)) return
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) {
            scanning = false
            currentLowPower = null
            activeScanner = null
            return
        }
        if (scanning && currentLowPower == lowPower) return
        if (scanning) stop()

        // Ensure idle PendingIntent scan does not overlap with active ScanCallback scanning.
        stopPendingIntentScan(context)

        val scanner = adapter.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder()
            .setScanMode(if (lowPower) ScanSettings.SCAN_MODE_LOW_POWER else ScanSettings.SCAN_MODE_BALANCED)
            .build()

        runCatching {
            scanner.startScan(listOf(buildAppleProximityFilter()), settings, callback)
            activeScanner = scanner
            scanning = true
            currentLowPower = lowPower
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!scanning && activeScanner == null) return
        scanning = false
        currentLowPower = null
        if (BluetoothPermissions.hasScan(context)) {
            runCatching { activeScanner?.stopScan(callback) }
        }
        activeScanner = null
    }

    fun onBluetoothStateChanged(enabled: Boolean, lowPower: Boolean = true) {
        if (!enabled) {
            scanning = false
            currentLowPower = null
            activeScanner = null
            stopPendingIntentScan(context)
        } else {
            start(lowPower)
        }
    }

    companion object {
        private const val BALANCED_THROTTLE_MS = 400L
        private const val LOW_POWER_THROTTLE_MS = 1_000L
        private const val MAX_TRACKED_ADDRESSES = 64
        private const val UNKNOWN_DEVICE_KEY = "unknown"
        private const val PENDING_INTENT_REQUEST_CODE = 4041

        private fun buildAppleProximityFilter(): ScanFilter = ScanFilter.Builder()
            .setManufacturerData(
                BleContinuityParser.APPLE_MANUFACTURER_ID,
                byteArrayOf(0x07, 0x19),
                byteArrayOf(0xFF.toByte(), 0xFF.toByte()),
            )
            .build()

        private fun buildPendingIntent(context: Context, flags: Int): PendingIntent? {
            val appContext = context.applicationContext
            val intent = Intent(appContext, BleScanReceiver::class.java).apply {
                action = BleScanReceiver.ACTION_BLE_SCAN_RESULT
            }
            return PendingIntent.getBroadcast(
                appContext,
                PENDING_INTENT_REQUEST_CODE,
                intent,
                flags,
            )
        }

        @SuppressLint("MissingPermission")
        fun startPendingIntentScan(context: Context): Boolean {
            val appContext = context.applicationContext
            if (!BluetoothPermissions.hasScan(appContext)) return false
            val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
            if (!adapter.isEnabled) return false
            val scanner = adapter.bluetoothLeScanner ?: return false

            // Android BluetoothLeScanner.startScan(..., PendingIntent) requires FLAG_MUTABLE on an
            // explicit Intent so the OS can populate EXTRA_LIST_SCAN_RESULT safely.
            val pendingIntent = buildPendingIntent(
                appContext,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            ) ?: return false

            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
                .build()

            return runCatching {
                scanner.startScan(listOf(buildAppleProximityFilter()), settings, pendingIntent) == 0
            }.getOrDefault(false)
        }

        @SuppressLint("MissingPermission")
        fun stopPendingIntentScan(context: Context) {
            val appContext = context.applicationContext
            val pendingIntent = buildPendingIntent(
                appContext,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_MUTABLE,
            ) ?: return

            if (BluetoothPermissions.hasScan(appContext)) {
                val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
                runCatching { adapter?.bluetoothLeScanner?.stopScan(pendingIntent) }
            }
            runCatching { pendingIntent.cancel() }
        }
    }
}
