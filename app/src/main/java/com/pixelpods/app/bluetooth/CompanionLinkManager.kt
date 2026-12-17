package com.pixelpods.app.bluetooth

import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender

/**
 * Wraps Android 17 CompanionDeviceManager so the system recognizes PixelPods as the
 * companion for the user's AirPods and wakes PixelPodsCompanionService on device presence.
 */
object CompanionLinkManager {

    fun isAssociated(context: Context, address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return false
        return runCatching {
            cdm.myAssociations.any { info: AssociationInfo ->
                info.deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true
            }
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    fun startObservingPresence(context: Context, address: String): Boolean {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return false
        return runCatching {
            cdm.startObservingDevicePresence(address)
            true
        }.getOrDefault(false)
    }

    fun requestAssociation(
        context: Context,
        deviceAddress: String,
        onIntentSender: (IntentSender) -> Unit,
        onAlreadyAssociated: () -> Unit,
        onFailure: (String) -> Unit,
    ) {
        if (isAssociated(context, deviceAddress)) {
            startObservingPresence(context, deviceAddress)
            onAlreadyAssociated()
            return
        }
        val cdm = context.getSystemService(CompanionDeviceManager::class.java)
        if (cdm == null) {
            onFailure("CompanionDeviceManager unavailable")
            return
        }

        runCatching {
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
                },
            )
        }.onFailure { err ->
            onFailure(err.message ?: "Association failed")
        }
    }
}
