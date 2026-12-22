// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

/** Main-thread only. A browser request never enters this controller. */
object HotspotController {
    internal var service: HotspotAccessibilityService? = null
    val busy: Boolean get() = service?.busy == true
    var message: String? = null
        private set
    private const val ID = 87657
    private const val CHANNEL = "ram_hotspot"
    private val main = Handler(Looper.getMainLooper())
    // Drive retains only applicationContext and closes callbacks on revocation or trip end.
    @android.annotation.SuppressLint("StaticFieldLeak")
    private var drive: Drive? = null

    fun available(context: Context): Boolean {
        val helper = service ?: return false
        if (!HubPreferences(context).carHotspotEnabled ||
            DriveAssistance.state(context) != DriveAssistanceState.READY) return false
        return try {
            val info = helper.serviceInfo ?: return false
            info.capabilities and android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0 &&
                info.eventTypes and android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED != 0
        } catch (_: RuntimeException) { false }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        HubPreferences(context).carHotspotEnabled = enabled
        if (!enabled) disable(context)
        HubService.carSettingsChanged()
    }

    internal fun disable(context: Context) {
        drive?.close()
        status(context, null)
    }

    internal fun carReading(context: Context, address: String, state: ConnectionSession.Observation, expired: Boolean) {
        if (expired) return endTrip()
        if (state != ConnectionSession.Observation.CONNECTED) {
            drive?.let { it.trip.connected = false; it.run() }
            return
        }
        val active = drive
        if (active == null) {
            val prefs = HubPreferences(context)
            if (!prefs.carHotspotEnabled || prefs.autoStartCar != address ||
                !CarAssociation.associated(context, address)) return
            val next = Drive(context.applicationContext, HotspotTrip(address))
            drive = next
            next.begin()
        } else if (active.trip.address == address) {
            active.connected()
        }
    }

    // A new classic link can precede an audio reading. Never let a delayed off
    // click interrupt the next drive while its Bluetooth profiles are settling.
    internal fun carAppeared(address: String) {
        val active = drive ?: return
        if (active.trip.ending && active.trip.address == address) {
            active.awaitReconnect()
        }
    }

    internal fun endTrip() {
        val active = drive ?: return
        if (active.trip.ending) return
        active.trip.end()
        active.stopBy = SystemClock.elapsedRealtime() + 300_000L
        active.run()
    }

    internal fun settingsFinished() {
        drive?.let { main.post(it) }
    }

    private fun status(app: Context, text: String?, notify: Boolean = false) {
        if (message == text) return
        message = text
        HubRuntime.hotspotDetail = text ?: "Ready"
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.cancel(ID)
        if (!notify || text == null || !manager.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(app, ID, Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Automatic hotspot", NotificationManager.IMPORTANCE_DEFAULT))
        val note = Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("TeslAA · Automatic hotspot").setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build()
        try { manager.notify(ID, note) } catch (_: SecurityException) { /* Permission can change. */ }
    }

    private class Drive(val app: Context, val trip: HotspotTrip) : Runnable {
        private var watcher: AutoCloseable? = null
        private var unlock: AutoCloseable? = null
        private var deadline = SystemClock.elapsedRealtime() + 12_000L
        var stopBy = Long.MAX_VALUE
        private var doing: Boolean? = null
        private var failure: String? = null
        private var reconnectBy: Long? = null
        private var confirmedAt = SystemClock.elapsedRealtime()

        fun connected() {
            confirmedAt = SystemClock.elapsedRealtime()
            reconnectBy = null
            trip.reconnect()
            run()
        }

        fun awaitReconnect() {
            if (reconnectBy == null) reconnectBy = SystemClock.elapsedRealtime() + 45_000L
            run()
        }

        fun begin() {
            status(app, null)
            try {
                watcher = HotspotAssistance.watchWifi(app) { snapshot ->
                    if (drive === this) {
                        if ((trip.waitingForNetwork || trip.waitingForSnapshot) &&
                            SystemClock.elapsedRealtime() >= deadline) manual("Android did not confirm the hotspot.")
                        else trip.tethered(snapshot)
                        main.post(this)
                    }
                }
                unlock = PhoneUnlockMonitor.observe(app) { run() }
            } catch (_: RuntimeException) {
                manual("Cannot check hotspot status.")
            }
            run()
        }

        private fun manual(reason: String) {
            failure = "$reason Check Permissions → Hotspot settings."
            trip.relinquish()
        }

        private fun canAct(on: Boolean): Boolean {
            if (drive !== this || reconnectBy != null || trip.requested != on || PhoneUnlockMonitor.locked(app) ||
                !app.getSystemService(PowerManager::class.java).isInteractive) return false
            val prefs = HubPreferences(app)
            return prefs.carHotspotEnabled && prefs.autoStartCar == trip.address &&
                CarBluetoothMonitor.permitted(app) && CarAssociation.associated(app, trip.address) &&
                if (on) SystemClock.elapsedRealtime() - confirmedAt < 4_000L &&
                    HubRuntime.carConnected && !NetworkControl.browserTest && NetworkControl.launcherOwner != null
                else SystemClock.elapsedRealtime() < stopBy
        }

        override fun run() {
            if (drive !== this) return
            main.removeCallbacks(this)
            val now = SystemClock.elapsedRealtime()
            if (!trip.ending) stopBy = Long.MAX_VALUE
            if (trip.ending && now >= stopBy && !trip.finished) manual("Hotspot shutdown expired.")
            if ((trip.waitingForSnapshot || trip.waitingForNetwork) && now >= deadline)
                manual("Android did not confirm the hotspot.")
            if (reconnectBy?.let { now >= it } == true) manual("Check the car connection.")
            if (doing != null && (doing != trip.requested || reconnectBy != null)) {
                doing = null
                service?.cancelHotspot()
            }
            if (trip.finished) {
                status(app, failure, notify = failure != null)
                if (trip.ending) close()
                else releaseObservers()
                return
            }
            if (trip.waitingForSnapshot || trip.waitingForNetwork) {
                status(app, "Checking phone hotspot…")
                main.postDelayed(this, (deadline - now).coerceAtLeast(1))
                return
            }
            reconnectBy?.let {
                status(app, "Checking car Bluetooth…")
                main.postDelayed(this, (minOf(it, stopBy) - now).coerceAtLeast(1))
                return
            }
            val on = trip.requested
            if (on == null) {
                status(app, null)
                return
            }
            if (!on) main.postDelayed(this, (stopBy - now).coerceAtLeast(1))
            if (doing != null) return
            val helper = service
            val action = if (on) "on" else "off"
            when {
                helper == null || !available(app) -> status(app, "Enable Android Auto server assistance in Accessibility or turn the hotspot $action manually.", true)
                PhoneUnlockMonitor.locked(app) || !app.getSystemService(PowerManager::class.java).isInteractive ->
                    status(app, "Unlock your phone to turn the hotspot $action.", true)
                helper.busy -> status(app, "Waiting for Android Auto settings…")
                !canAct(on) -> status(app, "Check car Bluetooth and turn the hotspot $action manually.", true)
                else -> {
                    doing = on
                    status(app, "Turning hotspot $action…")
                    helper.requestHotspot(on, { canAct(on) }) { result ->
                        if (drive !== this || doing != on) return@requestHotspot
                        doing = null
                        when (result) {
                            HotspotSettingsTask.Result.ACCEPTED -> {
                                trip.accepted(on)
                                deadline = SystemClock.elapsedRealtime() + 12_000L
                            }
                            HotspotSettingsTask.Result.ALREADY -> trip.relinquish()
                            HotspotSettingsTask.Result.MANUAL -> manual("Could not change the hotspot.")
                            HotspotSettingsTask.Result.CANCELLED -> Unit
                        }
                        main.post(this)
                    }
                }
            }
        }

        private fun releaseObservers() {
            runCatching { watcher?.close() }
            watcher = null
            unlock?.close()
            unlock = null
        }

        fun close() {
            if (drive !== this) return
            drive = null
            main.removeCallbacks(this)
            if (doing != null) service?.cancelHotspot()
            releaseObservers()
        }
    }
}
