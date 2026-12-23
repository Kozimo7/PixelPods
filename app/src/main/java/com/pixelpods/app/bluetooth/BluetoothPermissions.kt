package com.pixelpods.app.bluetooth

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

object BluetoothPermissions {
    val requiredConnectPermissions: Array<String> = arrayOf(
        Manifest.permission.BLUETOOTH_CONNECT,
    )

    val requiredBluetoothPermissions: Array<String> = arrayOf(
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN,
    )

    fun requiredPermissions(): Array<String> = requiredBluetoothPermissions

    fun hasConnect(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    fun hasScan(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
            PackageManager.PERMISSION_GRANTED

    fun hasAllBluetooth(context: Context): Boolean =
        hasConnect(context) && hasScan(context)

    fun redactAddress(address: String?, isDebug: Boolean): String {
        if (address.isNullOrBlank()) return "unknown"
        if (isDebug || address.length < 5) return address
        return "XX:XX:XX:XX:${address.takeLast(5)}"
    }
}
