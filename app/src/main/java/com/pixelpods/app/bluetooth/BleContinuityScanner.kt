package com.pixelpods.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.SystemClock
import com.pixelpods.app.protocol.BleContinuityParser
import com.pixelpods.app.protocol.BleContinuitySnapshot

/**
 * Battery-lean BLE scanner filtered exclusively to Apple Manufacturer ID 0x004C.
 * Uses ScanSettings.SCAN_MODE_BALANCED in foreground or SCAN_MODE_LOW_POWER in background.
 */
class BleContinuityScanner(
    private val context: Context,
    private val onSnapshot: (BleContinuitySnapshot, String) -> Unit,
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private var activeScanner: BluetoothLeScanner? = null
    private var scanning = false
    private var lastEmitElapsedMs = 0L

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val payload = result.scanRecord
                ?.getManufacturerSpecificData(BleContinuityParser.APPLE_MANUFACTURER_ID)
                ?: return
            val snapshot = BleContinuityParser.parse(payload, result.rssi) ?: return

            // Throttle UI/state emissions to avoid flooding on dense advertising bursts
            val now = SystemClock.elapsedRealtime()
            if (now - lastEmitElapsedMs < 400L) return
            lastEmitElapsedMs = now

            val hex = payload.take(12).joinToString(" ") { "%02X".format(it) }
            onSnapshot(snapshot, hex)
        }
    }

    @SuppressLint("MissingPermission")
    fun start(lowPower: Boolean = false) {
        if (scanning || !BluetoothPermissions.hasScan(context)) return
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val scanner = adapter.bluetoothLeScanner ?: return

        val filter = ScanFilter.Builder()
            .setManufacturerData(BleContinuityParser.APPLE_MANUFACTURER_ID, byteArrayOf(0x07, 0x19), byteArrayOf(0xFF.toByte(), 0xFF.toByte()))
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(if (lowPower) ScanSettings.SCAN_MODE_LOW_POWER else ScanSettings.SCAN_MODE_BALANCED)
            .build()

        runCatching {
            scanner.startScan(listOf(filter), settings, callback)
            activeScanner = scanner
            scanning = true
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        if (!scanning) return
        scanning = false
        if (BluetoothPermissions.hasScan(context)) {
            runCatching { activeScanner?.stopScan(callback) }
        }
        activeScanner = null
    }
}
