// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.teslahub.app.ConnectionSession.Observation
import java.util.concurrent.ConcurrentHashMap

/** Observe the paired car's media and call profiles without scanning or changing audio. */
internal class CarBluetoothMonitor(context: Context, private val address: String) :
    BluetoothProfile.ServiceListener, AutoCloseable {
    private val app = context.applicationContext
    private val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
    private val profiles = ConcurrentHashMap<Int, BluetoothProfile>()
    private val requested = mutableSetOf<Int>()
    private var closed = false
    val session = CarSession()

    // Profile registration, service callbacks and close run on the main thread.
    @SuppressLint("MissingPermission")
    fun bind() {
        val bluetooth = adapter ?: return
        if (closed || !permitted(app)) return
        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            if (profile in requested) continue
            try {
                if (bluetooth.getProfileProxy(app, this, profile)) requested.add(profile)
            } catch (_: RuntimeException) {
                // Permission or Bluetooth state changed. Retry on a subsequent unknown reading.
            }
        }
    }

    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
        if (closed) release(profile, proxy) else profiles[profile] = proxy
    }

    override fun onServiceDisconnected(profile: Int) {
        profiles.remove(profile)
        requested.remove(profile)
    }

    // Read on the existing service worker. Missing proxies leave the connection state unknown.
    @SuppressLint("MissingPermission")
    fun read(): Observation {
        val bluetooth = adapter ?: return Observation.UNKNOWN
        if (!permitted(app)) return Observation.UNKNOWN
        return try {
            when (bluetooth.state) {
                BluetoothAdapter.STATE_OFF -> Observation.DISCONNECTED
                BluetoothAdapter.STATE_ON -> CarSession.match(address,
                    devices(BluetoothProfile.A2DP), devices(BluetoothProfile.HEADSET))
                else -> Observation.UNKNOWN
            }
        } catch (_: RuntimeException) { Observation.UNKNOWN }
    }

    @SuppressLint("MissingPermission")
    private fun devices(profile: Int): List<String>? = try {
        profiles[profile]?.connectedDevices?.map { it.address }
    } catch (_: RuntimeException) { null }

    private fun release(profile: Int, proxy: BluetoothProfile) {
        try { adapter?.closeProfileProxy(profile, proxy) } catch (_: RuntimeException) { }
    }

    override fun close() {
        closed = true
        profiles.forEach { (profile, proxy) -> release(profile, proxy) }
        profiles.clear()
        requested.clear()
    }

    companion object {
        fun permitted(context: Context) = Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        data class Car(val address: String, val name: String)

        @SuppressLint("MissingPermission")
        fun paired(context: Context): List<Car> {
            if (!permitted(context)) return emptyList()
            return try {
                context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
                    .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
                    .map { Car(it.address, it.name?.take(80)?.ifBlank { null } ?: "Paired device") }
                    .sortedBy { it.name.lowercase() }
            } catch (_: RuntimeException) { emptyList() }
        }
    }
}
