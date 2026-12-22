// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/** The system association belongs to this app and is separate from the car's Bluetooth bond. */
@Suppress("DEPRECATION") // Android 12 uses MAC addresses. Android 13–15 still observe by address.
internal object CarAssociation {
    private const val UNSUPPORTED = "Bluetooth auto-start requires Android 12 or newer with companion device support."
    private const val RETRY = "Could not link the Tesla. Turn on Bluetooth and Location, then try again."
    private const val MISSING = "Approve the selected Tesla in Settings to enable auto-start."

    private fun manager(context: Context): CompanionDeviceManager? {
        if (Build.VERSION.SDK_INT < 31 ||
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) return null
        return context.getSystemService(CompanionDeviceManager::class.java)
    }

    fun supported(context: Context) = manager(context) != null

    private data class Link(val address: String, val id: Int?)

    // Query only this package's associations. Android 12 requires case-sensitive MACs.
    private fun CompanionDeviceManager.find(address: String): Link? {
        if (!BluetoothAdapter.checkBluetoothAddress(address.uppercase())) return null
        if (Build.VERSION.SDK_INT >= 33) {
            val info = myAssociations.firstOrNull {
                it.deviceProfile == null && it.deviceMacAddress?.toString().equals(address, ignoreCase = true)
            } ?: return null
            return Link(address.uppercase(), info.id)
        }
        return associations.firstOrNull { it.equals(address, ignoreCase = true) }?.let { Link(it, null) }
    }

    fun associated(context: Context, address: String): Boolean = try {
        manager(context)?.find(address) != null
    } catch (_: RuntimeException) { false }

    fun matches(context: Context, associationId: Int, address: String): Boolean = try {
        manager(context)?.find(address)?.id == associationId
    } catch (_: RuntimeException) { false }

    /** The activity also handles RESULT_OK and rechecks the association after approval or rotation. */
    fun request(activity: Activity, address: String, requestCode: Int,
                onError: (String) -> Unit, onReady: () -> Unit) {
        val cdm = manager(activity) ?: return onError(UNSUPPORTED)
        if (!CarBluetoothMonitor.permitted(activity)) return onError("Allow Nearby devices to enable auto-start.")
        val mac = address.uppercase()
        if (!BluetoothAdapter.checkBluetoothAddress(mac)) return onError("Select the Tesla in Car Bluetooth.")
        if (associated(activity, mac)) return onReady()

        // A single exact classic Bluetooth filter also searches devices already paired to the phone.
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(mac).build())
            .setSingleDevice(true)
            .build()
        fun active() = !activity.isFinishing && !activity.isDestroyed
        fun fail() {
            if (active()) onError(RETRY)
        }
        fun approve(sender: IntentSender) {
            if (!active()) return
            try {
                activity.startIntentSenderForResult(sender, requestCode, null, 0, 0, 0)
            } catch (_: IntentSender.SendIntentException) { fail() }
              catch (_: RuntimeException) { fail() }
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                cdm.associate(request, activity.mainExecutor, object : CompanionDeviceManager.Callback() {
                    override fun onAssociationPending(intentSender: IntentSender) = approve(intentSender)
                    override fun onAssociationCreated(associationInfo: AssociationInfo) {
                        if (!active()) return
                        if (associationInfo.deviceMacAddress?.toString().equals(mac, ignoreCase = true)) onReady()
                        else onError(MISSING)
                    }
                    override fun onFailure(error: CharSequence?) = fail()
                })
            } else {
                cdm.associate(request, object : CompanionDeviceManager.Callback() {
                    @Suppress("OVERRIDE_DEPRECATION")
                    override fun onDeviceFound(intentSender: IntentSender) = approve(intentSender)
                    override fun onFailure(error: CharSequence?) = fail()
                }, Handler(Looper.getMainLooper()))
            }
        } catch (_: RuntimeException) { fail() }
    }

    fun observe(context: Context, address: String): String? {
        val cdm = manager(context) ?: return UNSUPPORTED
        if (!CarBluetoothMonitor.permitted(context)) return "Allow Nearby devices to enable auto-start."
        return try {
            val car = cdm.find(address) ?: return MISSING
            if (Build.VERSION.SDK_INT >= 36) {
                cdm.startObservingDevicePresence(ObservingDevicePresenceRequest.Builder()
                    .setAssociationId(checkNotNull(car.id)).build())
            } else if (Build.VERSION.SDK_INT >= 31) {
                cdm.startObservingDevicePresence(car.address)
            }
            null
        } catch (_: RuntimeException) {
            "Android could not watch this Tesla. Try enabling auto-start again."
        }
    }

    /** Clear the local opt-in before calling this, so in-flight events cannot restart the server. */
    fun stop(context: Context, address: String) {
        val cdm = manager(context) ?: return
        val car = try { cdm.find(address) } catch (_: RuntimeException) { null } ?: return
        try {
            if (Build.VERSION.SDK_INT >= 36) {
                cdm.stopObservingDevicePresence(ObservingDevicePresenceRequest.Builder()
                    .setAssociationId(checkNotNull(car.id)).build())
            } else if (Build.VERSION.SDK_INT >= 31) {
                cdm.stopObservingDevicePresence(car.address)
            }
        } catch (_: RuntimeException) {
            // Still release the app's association if observation was already stopped.
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) cdm.disassociate(checkNotNull(car.id))
            else cdm.disassociate(car.address)
        } catch (_: RuntimeException) {
            // Android may already have revoked the association. Never remove the Bluetooth bond.
        }
    }
}
