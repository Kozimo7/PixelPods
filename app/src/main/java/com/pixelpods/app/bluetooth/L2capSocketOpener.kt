package com.pixelpods.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.ParcelUuid
import com.pixelpods.app.protocol.AapPackets
import java.util.Locale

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

    // HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/") is installed in PixelPodsApp.onCreate().
    @SuppressLint("MissingPermission", "DiscouragedPrivateApi", "SoonBlockedPrivateApi")
    fun openClassicL2cap(
        context: Context,
        device: BluetoothDevice,
        psm: Int = AapPackets.AAP_PSM,
        isCancelled: () -> Boolean = { false },
    ): L2capOpenResult {
        if (!BluetoothPermissions.hasConnect(context)) {
            return L2capOpenResult.Failure("Missing BLUETOOTH_CONNECT permission")
        }

        val psmHex = String.format(Locale.US, "0x%04X", psm)
        val errors = mutableListOf<String>()

        val strategies: List<Pair<String, () -> BluetoothSocket>> = listOf(
            "createInsecureL2capSocket($psmHex)" to {
                val method = BluetoothDevice::class.java.getDeclaredMethod(
                    "createInsecureL2capSocket",
                    Int::class.javaPrimitiveType,
                )
                method.isAccessible = true
                method.invoke(device, psm) as BluetoothSocket
            },
            "createL2capSocket($psmHex)" to {
                val method = BluetoothDevice::class.java.getDeclaredMethod(
                    "createL2capSocket",
                    Int::class.javaPrimitiveType,
                )
                method.isAccessible = true
                method.invoke(device, psm) as BluetoothSocket
            },
            "BluetoothSocket(7-arg TYPE_L2CAP)" to {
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
                ctor.newInstance(TYPE_L2CAP, -1, false, true, device, psm, null)
            },
            "BluetoothSocket(9-arg TYPE_L2CAP)" to {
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
                ctor.newInstance(TYPE_L2CAP, -1, false, true, device, psm, null, false, false)
            },
        )

        for ((name, createSocket) in strategies) {
            if (isCancelled()) {
                return L2capOpenResult.Failure("Connection cancelled")
            }
            var socket: BluetoothSocket? = null
            try {
                socket = createSocket()
                socket.connect()
                if (isCancelled()) {
                    runCatching { socket.close() }
                    return L2capOpenResult.Failure("Connection cancelled")
                }
                return L2capOpenResult.Success(socket, name)
            } catch (t: Throwable) {
                runCatching { socket?.close() }
                errors += "$name: ${t.cause?.message ?: t.message}"
            }
        }

        return L2capOpenResult.Failure(errors.joinToString(" | "))
    }
}
