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
import com.pixelpods.app.protocol.AapPackets
import com.pixelpods.app.protocol.BleContinuityParser
import com.pixelpods.app.protocol.BleContinuitySnapshot
import java.util.concurrent.ConcurrentHashMap

/**
 * Battery-lean BLE scanner filtered exclusively to Apple Manufacturer ID 0x004C.
 * Throttles per sender address so nearby Apple devices never suppress the user's AirPods.
 */
class BleContinuityScanner(
    private val context: Context,
    private val onSnapshot: (BleContinuitySnapshot, Int, String) -> Unit,
) {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private var activeScanner: BluetoothLeScanner? = null
    private var scanning = false
    private var currentLowPower: Boolean? = null
    private val lastEmitByAddress = ConcurrentHashMap<String, Long>()

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val payload = result.scanRecord
                ?.getManufacturerSpecificData(BleContinuityParser.APPLE_MANUFACTURER_ID)
                ?: return
            val snapshot = BleContinuityParser.parse(payload, result.rssi) ?: return

            val key = result.device?.address ?: snapshot.modelIdHex
            val now = SystemClock.elapsedRealtime()
            val last = lastEmitByAddress[key] ?: 0L
            if (now - last < PER_DEVICE_THROTTLE_MS) return
            if (lastEmitByAddress.size >= MAX_TRACKED_ADDRESSES) {
                lastEmitByAddress.clear()
            }
            lastEmitByAddress[key] = now

            val hex = AapPackets.toHexString(payload, minOf(12, payload.size))
            onSnapshot(snapshot, result.rssi, hex)
        }

        override fun onScanFailed(errorCode: Int) {
            scanning = false
            currentLowPower = null
            activeScanner = null
        }
    }

    @SuppressLint("MissingPermission")
    fun start(lowPower: Boolean = true) {
        if (!BluetoothPermissions.hasScan(context)) return
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) {
            scanning = false
            activeScanner = null
            return
        }
        if (scanning && currentLowPower == lowPower) return
        if (scanning) stop()

        val scanner = adapter.bluetoothLeScanner ?: return
        val filter = ScanFilter.Builder()
            .setManufacturerData(
                BleContinuityParser.APPLE_MANUFACTURER_ID,
                byteArrayOf(0x07, 0x19),
                byteArrayOf(0xFF.toByte(), 0xFF.toByte()),
            )
            .build()

        val settings = ScanSettings.Builder()
            .setScanMode(if (lowPower) ScanSettings.SCAN_MODE_LOW_POWER else ScanSettings.SCAN_MODE_BALANCED)
            .build()

        runCatching {
            scanner.startScan(listOf(filter), settings, callback)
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
        } else {
            start(lowPower)
        }
    }

    private companion object {
        const val PER_DEVICE_THROTTLE_MS = 400L
        const val MAX_TRACKED_ADDRESSES = 64
    }
}
