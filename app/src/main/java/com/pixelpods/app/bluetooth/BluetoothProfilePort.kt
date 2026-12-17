package com.pixelpods.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context

interface BluetoothProfilePort {
    fun connectAudioProfiles(address: String)
}

/**
 * Connects Classic A2DP & HFP audio profiles when the user opens their AirPods case lid,
 * using hidden BluetoothA2dp/BluetoothHeadset.connect(BluetoothDevice) exempted by HiddenApiBypass.
 */
class AndroidBluetoothProfileAdapter(private val context: Context) : BluetoothProfilePort {
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    @SuppressLint("MissingPermission")
    override fun connectAudioProfiles(address: String) {
        if (!BluetoothPermissions.hasConnect(context)) return
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return

        connectProfile(adapter, device, BluetoothProfile.A2DP)
        connectProfile(adapter, device, BluetoothProfile.HEADSET)
    }

    private fun connectProfile(
        adapter: android.bluetooth.BluetoothAdapter,
        device: BluetoothDevice,
        profileType: Int,
    ) {
        adapter.getProfileProxy(
            context,
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    try {
                        val method = proxy.javaClass.getMethod("connect", BluetoothDevice::class.java)
                        method.invoke(proxy, device)
                    } catch (_: Throwable) {
                        // Hidden API may reject on restricted builds; L2CAP connect still proceeds.
                    } finally {
                        runCatching { adapter.closeProfileProxy(profile, proxy) }
                    }
                }

                override fun onServiceDisconnected(profile: Int) = Unit
            },
            profileType,
        )
    }
}
