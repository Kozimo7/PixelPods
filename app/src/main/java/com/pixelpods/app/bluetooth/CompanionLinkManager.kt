package com.pixelpods.app.bluetooth

import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.Build

/**
 * Wraps Android 17 CompanionDeviceManager so the system recognizes PixelPods as the
 * companion for the user's AirPods and preserves background connectedDevice privileges.
 */
object CompanionLinkManager {

    fun isAssociated(context: Context, address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return false
        return cdm.myAssociations.any { info: AssociationInfo ->
            info.deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true
        }
    }

    fun requestAssociation(
        context: Context,
        deviceAddress: String,
        onIntentSender: (IntentSender) -> Unit,
        onAlreadyAssociated: () -> Unit,
        onFailure: (String) -> Unit,
    ) {
        if (isAssociated(context, deviceAddress)) {
            onAlreadyAssociated()
            return
        }
        val cdm = context.getSystemService(CompanionDeviceManager::class.java)
        if (cdm == null) {
            onFailure("CompanionDeviceManager unavailable")
            return
        }

        val filter = BluetoothDeviceFilter.Builder()
            .setAddress(deviceAddress)
            .build()

        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(true)
            .build()

        cdm.associate(
            request,
            context.mainExecutor,
            object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) {
                    onIntentSender(intentSender)
                }

                override fun onFailure(error: CharSequence?) {
                    onFailure(error?.toString() ?: "Association failed")
                }

                @Deprecated("Deprecated in Java")
                override fun onDeviceFound(chooserLauncher: IntentSender) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        onIntentSender(chooserLauncher)
                    }
                }
            },
        )
    }
}
