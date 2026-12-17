package com.pixelpods.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.ParcelUuid
import com.pixelpods.app.protocol.AapPackets

sealed interface L2capOpenResult {
    data class Success(val socket: BluetoothSocket, val strategy: String) : L2capOpenResult
    data class Failure(val reason: String) : L2capOpenResult
}

/**
 * Opens a Classic BR/EDR L2CAP socket on PSM 0x1001 rootlessly on Android 16 QPR3+ / Android 17.
 * Public BluetoothDevice.createL2capChannel(psm) is BLE-only; Classic L2CAP requires hidden
 * BluetoothDevice / BluetoothSocket APIs exempted via HiddenApiBypass.
 */
object L2capSocketOpener {
    private const val TYPE_L2CAP = 3

    @SuppressLint("MissingPermission", "DiscouragedPrivateApi")
    fun openClassicL2cap(
        context: Context,
        device: BluetoothDevice,
        psm: Int = AapPackets.AAP_PSM,
    ): L2capOpenResult {
        if (!BluetoothPermissions.hasConnect(context)) {
            return L2capOpenResult.Failure("Missing BLUETOOTH_CONNECT permission")
        }

        val errors = mutableListOf<String>()

        // Strategy 1: BluetoothDevice.createInsecureL2capSocket(int)
        runCatching {
            val method = BluetoothDevice::class.java.getDeclaredMethod(
                "createInsecureL2capSocket",
                Int::class.javaPrimitiveType,
            )
            method.isAccessible = true
            val socket = method.invoke(device, psm) as BluetoothSocket
            socket.connect()
            return L2capOpenResult.Success(socket, "createInsecureL2capSocket(0x1001)")
        }.onFailure { err ->
            errors += "insecureMethod: ${err.cause?.message ?: err.message}"
        }

        // Strategy 2: BluetoothDevice.createL2capSocket(int)
        runCatching {
            val method = BluetoothDevice::class.java.getDeclaredMethod(
                "createL2capSocket",
                Int::class.javaPrimitiveType,
            )
            method.isAccessible = true
            val socket = method.invoke(device, psm) as BluetoothSocket
            socket.connect()
            return L2capOpenResult.Success(socket, "createL2capSocket(0x1001)")
        }.onFailure { err ->
            errors += "secureMethod: ${err.cause?.message ?: err.message}"
        }

        // Strategy 3: Hidden BluetoothSocket 7-arg constructor
        runCatching {
            val ctor = BluetoothSocket::class.java.getDeclaredConstructor(
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                BluetoothDevice::class.java,
                Int::class.javaPrimitiveType,
                ParcelUuid::class.java,
            )
            ctor.isAccessible = true
            val socket = ctor.newInstance(TYPE_L2CAP, -1, false, true, device, psm, null)
            socket.connect()
            return L2capOpenResult.Success(socket, "BluetoothSocket(7-arg TYPE_L2CAP)")
        }.onFailure { err ->
            errors += "ctor7: ${err.cause?.message ?: err.message}"
        }

        // Strategy 4: Hidden BluetoothSocket 9-arg constructor (Android 15/16/17 mitm/min16DigitPin variants)
        runCatching {
            val ctor = BluetoothSocket::class.java.getDeclaredConstructor(
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                BluetoothDevice::class.java,
                Int::class.javaPrimitiveType,
                ParcelUuid::class.java,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            )
            ctor.isAccessible = true
            val socket = ctor.newInstance(TYPE_L2CAP, -1, false, true, device, psm, null, false, false)
            socket.connect()
            return L2capOpenResult.Success(socket, "BluetoothSocket(9-arg TYPE_L2CAP)")
        }.onFailure { err ->
            errors += "ctor9: ${err.cause?.message ?: err.message}"
        }

        return L2capOpenResult.Failure(errors.joinToString(" | "))
    }
}
