package com.pixelpods.app.bluetooth

import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.protocol.BleContinuityParser

/**
 * Receives hardware-offloaded BLE scan matches from [BleContinuityScanner.startPendingIntentScan]
 * when [PixelPodsService] is stopped, allowing automatic AirPods connection on case-lid open with
 * zero persistent foreground service, zero popups, and zero notifications.
 */
class BleScanReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_BLE_SCAN_RESULT) return
        val appContext = context.applicationContext
        if (!BluetoothPermissions.hasScan(appContext)) return

        val errorCode = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, -1)
        if (errorCode != -1) return

        val results = runCatching {
            intent.getParcelableArrayListExtra(
                BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT,
                ScanResult::class.java,
            )
        }.getOrNull() ?: return
        if (results.isEmpty()) return

        val repo = (appContext as? PixelPodsApp)?.repository ?: return
        val state = repo.uiState.value
        if (!state.preferences.autoConnectOnLidOpen || state.telemetry.isAapConnected) {
            return
        }

        var autoConnectTriggered = false
        for (result in results) {
            val data = result.scanRecord
                ?.getManufacturerSpecificData(BleContinuityParser.APPLE_MANUFACTURER_ID)
                ?: continue
            val outcome = runCatching {
                repo.onBleScanResult(
                    deviceAddress = result.device?.address,
                    manufacturerData = data,
                    rssi = result.rssi,
                )
            }.getOrNull() ?: continue

            if (outcome.autoConnectTriggered) {
                autoConnectTriggered = true
            }
        }

        if (autoConnectTriggered && !repo.uiState.value.telemetry.isAapConnected) {
            runCatching { PixelPodsService.startIfPermitted(appContext) }
        }
    }

    companion object {
        const val ACTION_BLE_SCAN_RESULT = "com.pixelpods.app.action.BLE_SCAN_RESULT"
    }
}
