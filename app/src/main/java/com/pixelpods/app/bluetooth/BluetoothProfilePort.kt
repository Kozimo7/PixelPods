package com.pixelpods.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

interface BluetoothProfilePort {
    fun connectAudioProfiles(address: String)
    fun isDeviceAudioConnected(address: String, onResult: (Boolean) -> Unit) = onResult(false)
    fun isA2dpConnected(address: String?): Boolean = false
}

/**
 * Connects and queries Classic A2DP & HFP audio profiles for the user's AirPods,
 * using hidden BluetoothA2dp/BluetoothHeadset.connect(BluetoothDevice) exempted by HiddenApiBypass.
 */
class AndroidBluetoothProfileAdapter(context: Context) : BluetoothProfilePort {
    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)

    @Volatile
    private var a2dpProxy: BluetoothProfile? = null
    private val a2dpProxyBinding = AtomicBoolean(false)

    init {
        ensureA2dpProxy()
    }

    @SuppressLint("MissingPermission")
    override fun connectAudioProfiles(address: String) {
        if (!BluetoothPermissions.hasConnect(appContext)) return
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return

        connectProfile(adapter, device, BluetoothProfile.A2DP)
        connectProfile(adapter, device, BluetoothProfile.HEADSET)
    }

    @SuppressLint("MissingPermission")
    override fun isA2dpConnected(address: String?): Boolean {
        if (!BluetoothPermissions.hasConnect(appContext)) return false
        val adapter = bluetoothManager?.adapter ?: return false
        if (!adapter.isEnabled) return false

        val a2dpState = runCatching {
            adapter.getProfileConnectionState(BluetoothProfile.A2DP)
        }.getOrDefault(BluetoothProfile.STATE_DISCONNECTED)
        if (a2dpState != BluetoothAdapter.STATE_CONNECTED) return false

        if (address.isNullOrBlank()) return true

        val proxy = a2dpProxy
        if (proxy != null) {
            val matched = runCatching {
                proxy.connectedDevices.any { device ->
                    device.address.equals(address, ignoreCase = true)
                }
            }.getOrNull()
            if (matched != null) return matched
        } else {
            ensureA2dpProxy()
        }

        // Fallback while A2DP proxy finishes binding: verify the target remote device has an active link.
        return runCatching {
            val remote = adapter.getRemoteDevice(address)
            val isConnectedMethod = remote.javaClass.getMethod("isConnected")
            (isConnectedMethod.invoke(remote) as? Boolean) == true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    override fun isDeviceAudioConnected(address: String, onResult: (Boolean) -> Unit) {
        if (!BluetoothPermissions.hasConnect(appContext)) {
            onResult(false)
            return
        }
        val adapter = bluetoothManager?.adapter
        if (adapter == null || !adapter.isEnabled) {
            onResult(false)
            return
        }

        val cachedProxy = a2dpProxy
        if (cachedProxy != null) {
            val matched = runCatching {
                cachedProxy.connectedDevices.any { device ->
                    device.address.equals(address, ignoreCase = true)
                }
            }.getOrDefault(false)
            if (matched) {
                onResult(true)
                return
            }
        }

        val activeProfiles = buildList {
            val a2dpConnected = runCatching {
                adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothAdapter.STATE_CONNECTED
            }.getOrDefault(false)
            val headsetConnected = runCatching {
                adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothAdapter.STATE_CONNECTED
            }.getOrDefault(false)
            if (a2dpConnected) add(BluetoothProfile.A2DP)
            if (headsetConnected) add(BluetoothProfile.HEADSET)
        }

        if (activeProfiles.isEmpty()) {
            onResult(false)
            return
        }

        val delivered = AtomicBoolean(false)
        val remaining = AtomicInteger(activeProfiles.size)

        for (profileType in activeProfiles) {
            val requested = runCatching {
                adapter.getProfileProxy(
                    appContext,
                    object : BluetoothProfile.ServiceListener {
                        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                            val matched = try {
                                proxy.connectedDevices.any { device ->
                                    device.address.equals(address, ignoreCase = true)
                                }
                            } catch (_: Throwable) {
                                false
                            } finally {
                                runCatching { adapter.closeProfileProxy(profile, proxy) }
                            }
                            if (matched) {
                                if (delivered.compareAndSet(false, true)) {
                                    onResult(true)
                                }
                            } else if (remaining.decrementAndGet() == 0) {
                                if (delivered.compareAndSet(false, true)) {
                                    onResult(false)
                                }
                            }
                        }

                        override fun onServiceDisconnected(profile: Int) = Unit
                    },
                    profileType,
                )
            }.getOrDefault(false)

            if (!requested && remaining.decrementAndGet() == 0) {
                if (delivered.compareAndSet(false, true)) {
                    onResult(false)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun ensureA2dpProxy() {
        if (a2dpProxy != null) return
        if (!BluetoothPermissions.hasConnect(appContext)) return
        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        if (!a2dpProxyBinding.compareAndSet(false, true)) return

        val requested = runCatching {
            adapter.getProfileProxy(
                appContext,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        if (profile == BluetoothProfile.A2DP) {
                            a2dpProxy = proxy
                            a2dpProxyBinding.set(false)
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        if (profile == BluetoothProfile.A2DP) {
                            a2dpProxy = null
                            a2dpProxyBinding.set(false)
                        }
                    }
                },
                BluetoothProfile.A2DP,
            )
        }.getOrDefault(false)
        if (!requested) {
            a2dpProxyBinding.set(false)
        }
    }

    private fun connectProfile(
        adapter: BluetoothAdapter,
        device: BluetoothDevice,
        profileType: Int,
    ) {
        runCatching {
            adapter.getProfileProxy(
                appContext,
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
}
