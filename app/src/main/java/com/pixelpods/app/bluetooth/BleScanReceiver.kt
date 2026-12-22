package com.pixelpods.app.bluetooth

import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.pixelpods.app.PixelPodsApp
import com.pixelpods.app.protocol.BleContinuityParser
import com.pixelpods.app.ui.CaseOpenOverlayController

/**
 * Receives hardware-offloaded BLE scan matches from [BleContinuityScanner.startPendingIntentScan]
 * when [PixelPodsService] is stopped, allowing instant case-open popups and auto-connect with
 * zero persistent foreground service when AirPods are disconnected.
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
        val isInteractive = appContext.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (!isInteractive &&
            !repo.isAppForeground.value &&
            !repo.uiState.value.preferences.autoConnectOnLidOpen
        ) {
            return
        }

        var popupTriggered = false
        var autoConnectTriggered = false
        var closePopupTriggered = false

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

            if (outcome.autoConnectTriggered) autoConnectTriggered = true
            if (outcome.closePopupTriggered) {
                closePopupTriggered = true
                popupTriggered = false
            }
            if (outcome.popupTriggered) {
                popupTriggered = true
                closePopupTriggered = false
            }
        }

        val serviceRunning = PixelPodsService.isRunning

        if (autoConnectTriggered) {
            runCatching { PixelPodsService.startIfPermitted(appContext) }
        }

        if (closePopupTriggered && !serviceRunning) {
            runCatching { CaseOpenOverlayController.dismiss() }
            runCatching { PixelPodsService.cancelCaseOpenNotification(appContext) }
        }

        if (popupTriggered && !serviceRunning) {
            if (!isInteractive && !repo.isAppForeground.value) return

            val overlayShown = runCatching {
                CaseOpenOverlayController.show(appContext, repo)
            }.getOrDefault(false)
            if (!overlayShown) {
                runCatching {
                    PixelPodsService.showCaseOpenFallbackNotification(appContext, repo.uiState.value)
                }
            }
        }
    }

    companion object {
        const val ACTION_BLE_SCAN_RESULT = "com.pixelpods.app.action.BLE_SCAN_RESULT"
    }
}
