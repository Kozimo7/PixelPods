package com.pixelpods.app.bluetooth

import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import androidx.annotation.RequiresApi
import com.pixelpods.app.PixelPodsApp

/**
 * Bound by Android's CompanionDeviceManager when the user's associated AirPods enter or leave
 * Bluetooth range, granting clean background lifecycle coordination on Android 15–17.
 */
class PixelPodsCompanionService : CompanionDeviceService() {

    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        val address = runCatching {
            cdm?.myAssociations
                ?.firstOrNull { it.id == event.associationId }
                ?.deviceMacAddress
                ?.toString()
        }.getOrNull()
        val appeared = event.event == DevicePresenceEvent.EVENT_BLE_APPEARED ||
            event.event == DevicePresenceEvent.EVENT_BT_CONNECTED
        val disappeared = event.event == DevicePresenceEvent.EVENT_BLE_DISAPPEARED ||
            event.event == DevicePresenceEvent.EVENT_BT_DISCONNECTED

        val repo = (application as PixelPodsApp).repository
        if (appeared) {
            repo.onCompanionDevicePresenceChanged(address = address, appeared = true)
            PixelPodsService.startIfPermitted(applicationContext)
        } else if (disappeared) {
            repo.onCompanionDevicePresenceChanged(address = address, appeared = false)
        }
    }

    @Deprecated("Deprecated in API 36")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        val repo = (application as PixelPodsApp).repository
        repo.onCompanionDevicePresenceChanged(
            address = associationInfo.deviceMacAddress?.toString(),
            appeared = true,
        )
        PixelPodsService.startIfPermitted(applicationContext)
    }

    @Deprecated("Deprecated in API 36")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        val repo = (application as PixelPodsApp).repository
        repo.onCompanionDevicePresenceChanged(
            address = associationInfo.deviceMacAddress?.toString(),
            appeared = false,
        )
    }
}
