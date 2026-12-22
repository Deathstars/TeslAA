// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** One short, separately approved request. Observe only the system hotspot panel we opened. */
internal class HotspotSettingsTask(private val service: HotspotAccessibilityService) {
    enum class Result { ACCEPTED, ALREADY, CANCELLED, MANUAL }
    private val handler = Handler(Looper.getMainLooper())
    private class Request(val on: Boolean, val allowed: () -> Boolean, val done: (Result) -> Unit) {
        val command = HotspotSwitchTransaction(on)
        val intents = listOf("android.settings.TETHER_SETTINGS", "com.android.settings.WIFI_TETHER_SETTINGS").iterator()
        var target = ""
        var window = -1
        var deadline = 0L
    }
    // Android may deliver an intent to the already visible Settings activity with no
    // new window event. Keep only the package and ID of the switch we just operated.
    private var lastPanel: Pair<String, Int>? = null
    private var pending: Request? = null
    val busy get() = pending != null

    fun request(on: Boolean, allowed: () -> Boolean, done: (Result) -> Unit) {
        if (service.busy) return done(Result.CANCELLED)
        pending = Request(on, allowed, done)
        launch(checkNotNull(pending))
    }

    private fun listen(pkg: String?) {
        service.serviceInfo = service.serviceInfo.apply {
            packageNames = listOfNotNull(HeadunitSettingsTask.PACKAGE, pkg).toTypedArray()
        }
    }

    private fun launch(r: Request) {
        if (!r.allowed()) return cancel()
        val pm = service.packageManager
        while (r.intents.hasNext()) {
            val intent = Intent(r.intents.next()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                val info = pm.resolveActivity(intent, PackageManager.MATCH_SYSTEM_ONLY or
                    PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: continue
                if (info.packageName !in PACKAGES || !info.exported ||
                    info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0) continue
                r.target = info.packageName
                r.window = -1
                r.deadline = SystemClock.elapsedRealtime() + 8_000L
                listen(r.target)
                service.startActivity(intent.setClassName(info.packageName, info.name))
                handler.postDelayed(tick, 250)
                return
            } catch (_: RuntimeException) { /* Try the other trusted panel. */ }
        }
        finish(Result.MANUAL)
    }

    fun event(event: AccessibilityEvent) {
        val r = pending ?: return
        if (event.packageName?.toString() != r.target) return
        if (event.className?.toString()?.contains("Dialog", ignoreCase = true) == true)
            return finish(Result.MANUAL)
        if (event.windowId >= 0 && (r.window < 0 || event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED))
            r.window = event.windowId
    }

    private val tick = object : Runnable {
        override fun run() {
            val r = pending ?: return
            if (!r.allowed()) return cancel()
            if (SystemClock.elapsedRealtime() >= r.deadline) {
                if (r.window < 0) return finish(Result.MANUAL)
                return launch(r)
            }
            try {
                val previous = lastPanel
                if (r.window < 0 && previous != null && previous.first == r.target) {
                    val active = service.rootInActiveWindow
                    if (active != null && active.windowId == previous.second &&
                        active.packageName?.toString() == r.target) r.window = active.windowId
                }
                val root = if (r.window >= 0) service.rootInActiveWindow else null
                if (root != null) {
                    if (root.packageName?.toString() != r.target || root.windowId != r.window)
                        return finish(Result.MANUAL)
                    inspect(r, root)
                }
            } catch (_: RuntimeException) {
                if (pending === r) finish(Result.MANUAL)
            }
            if (pending === r) handler.postDelayed(this, 250)
        }
    }

    @Suppress("DEPRECATION")
    private fun inspect(r: Request, root: AccessibilityNodeInfo) {
        val control = HotspotPanel.find(root, r.target, r.window) ?: return
        if (!r.allowed()) return cancel()
        if (!control.refresh()) return
        when (r.command.observe(control.toggle.isChecked)) {
            HotspotSwitchTransaction.Decision.WAIT -> return
            HotspotSwitchTransaction.Decision.COMPLETE -> finish(Result.ALREADY)
            HotspotSwitchTransaction.Decision.CLICK_ONCE -> {
                if (!r.allowed()) return cancel()
                val sent = control.click(r.on)
                finish(if (sent) Result.ACCEPTED else Result.MANUAL)
            }
        }
    }

    fun cancel() = finish(Result.CANCELLED)
    fun interrupt() = finish(Result.MANUAL)
    private fun finish(result: Result) {
        val r = pending ?: return
        lastPanel = if (result == Result.ACCEPTED) r.target to r.window else null
        pending = null
        handler.removeCallbacksAndMessages(null)
        runCatching { listen(null) }
        r.done(result)
        DriveEvents.engineChanged(service)
    }

    companion object {
        private val PACKAGES = setOf("com.android.settings", "com.oplus.wirelesssettings",
            "com.coloros.wirelesssettings", "com.oplus.settings")
    }
}
