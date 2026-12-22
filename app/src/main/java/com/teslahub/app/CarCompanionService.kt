// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Notification
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

/** Only Android can bind this service. Ignore BLE proximity and unrelated associations. */
@RequiresApi(31)
open class CarCompanionService : CompanionDeviceService() {
    // A driver may select this phone for calls/music much later than the underlying
    // Bluetooth link. Listen only while Android has the companion service bound.
    // The broadcast is a recheck hint. A real matching audio profile is still required.
    private val audioChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED)
                CarAutoStart.recheckPresentCar(context)
        }
    }
    private var watching = false

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED).apply {
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(this, audioChanged, filter, ContextCompat.RECEIVER_EXPORTED)
            watching = true
        } catch (_: SecurityException) { /* Presence callbacks still check both audio profiles. */ }
    }

    override fun onDestroy() {
        if (watching) unregisterReceiver(audioChanged)
        super.onDestroy()
    }

    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        val address = HubPreferences(this).autoStartCar ?: return
        if (!CarAssociation.matches(this, event.associationId, address)) return
        when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED -> CarAutoStart.connected(this, address)
            DevicePresenceEvent.EVENT_BT_DISCONNECTED -> CarAutoStart.disconnected(this, address)
        }
    }

    // API 33-35's AssociationInfo callbacks delegate to these address callbacks.
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(address: String) {
        if (Build.VERSION.SDK_INT < 36) CarAutoStart.connected(this, address.uppercase())
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(address: String) {
        if (Build.VERSION.SDK_INT < 36) CarAutoStart.disconnected(this, address.uppercase())
    }
}

/** Only restore an existing opt-in after user storage is unlocked. */
open class CarRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = HubPreferences(context)
        val address = prefs.autoStartCar ?: return
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) prefs.clearManualStops()
        val error = CarAssociation.observe(context, address)
        if (error != null) CarAutoStart.problem(context, error)
        else CarAutoStart.probe(context, address)
    }
}

/** Main-thread drive control. Profile queries run off the main thread and never launch UI. */
internal object CarAutoStart {
    private const val NOTICE = 87656
    private const val CHANNEL = "ram_car_setup"
    private val main = Handler(Looper.getMainLooper())
    // CarBluetoothMonitor retains only applicationContext and is closed after each check.
    @android.annotation.SuppressLint("StaticFieldLeak")
    @Volatile private var monitor: CarBluetoothMonitor? = null
    private var present: String? = null

    private fun cancelCheck() {
        monitor?.close()
        monitor = null
    }

    fun disable(context: Context) {
        val prefs = HubPreferences(context)
        val address = prefs.autoStartCar ?: return
        prefs.setAutoStart(null)
        HotspotController.disable(context)
        HubService.carSettingsChanged()
        present = null
        cancelCheck()
        context.getSystemService(NotificationManager::class.java).cancel(NOTICE)
        CarAssociation.stop(context, address)
    }

    fun manualStop(context: Context) {
        val prefs = HubPreferences(context)
        val address = prefs.autoStartCar ?: return
        if (address == present) prefs.suppress(DriveActionGate.Action.TESLA)
        cancelCheck()
    }

    fun disconnected(context: Context, address: String) {
        val prefs = HubPreferences(context)
        if (address != prefs.autoStartCar) return
        present = null
        cancelCheck()
        prefs.clearManualStops()
        context.getSystemService(NotificationManager::class.java).cancel(NOTICE)
        // HubService alone owns the optional 30-second shutdown timer.
    }

    fun connected(context: Context, address: String) {
        if (address != HubPreferences(context).autoStartCar) return
        present = address
        HotspotController.carAppeared(address)
        probe(context, address)
    }

    fun recheckPresentCar(context: Context) {
        present?.let { probe(context, it) }
    }

    private fun eligible(context: Context, address: String): Boolean {
        val prefs = HubPreferences(context)
        return prefs.autoStartCar == address && !prefs.suppressed(DriveActionGate.Action.TESLA) &&
            NetworkControl.launcherOwner == null && !HubRuntime.serviceRunning &&
            !AndroidAutoController.teslaActive() && !AndroidAutoController.phoneActive()
    }

    // A classic Bluetooth link can appear before either audio profile connects.
    // Also check once when the user opts in while already connected to the Tesla.
    fun probe(context: Context, address: String) {
        val app = context.applicationContext
        if (monitor != null || !eligible(app, address)) return
        if (!CarBluetoothMonitor.permitted(app)) {
            problem(app, "Allow Nearby devices to detect your Tesla.")
            return
        }
        if (!CarAssociation.associated(app, address)) return
        val source = CarBluetoothMonitor(app, address)
        monitor = source
        source.bind()
        val until = SystemClock.elapsedRealtime() + 45_000L
        thread(name = "Ram-car-check", isDaemon = true) {
            var connected = false
            while (source === monitor && SystemClock.elapsedRealtime() < until) {
                if (source.read() == ConnectionSession.Observation.CONNECTED) {
                    connected = true
                    break
                }
                SystemClock.sleep(900)
            }
            main.post {
                if (monitor !== source) return@post
                cancelCheck()
                if (!connected || !eligible(app, address) || !CarBluetoothMonitor.permitted(app) ||
                    !CarAssociation.associated(app, address)) return@post
                present = address
                HubRuntime.carConnected = true
                val error = NetworkControl.startTeslaMode(app, automatic = true)
                if (error != null) {
                    HubRuntime.carConnected = false
                    problem(app, error)
                } else {
                    HubRuntime.automationLastError = null
                    app.getSystemService(NotificationManager::class.java).cancel(NOTICE)
                }
            }
        }
    }

    fun problem(context: Context, message: String) {
        HubRuntime.automationLastError = message
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Car auto-start", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, NOTICE, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("TeslAA needs attention")
            .setContentText(message).setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(open).setAutoCancel(true).build()
        try { manager.notify(NOTICE, note) } catch (_: SecurityException) { /* Notifications disabled. */ }
    }
}
