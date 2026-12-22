package com.teslahub.app

import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

/** A single command, followed by a fresh read of the same Android Auto menu. */
internal class HeadunitSettingsTask(private val service: HotspotAccessibilityService) {
    private class Request(val on: Boolean, val done: (String?) -> Unit) {
        val transaction = HeadunitMenuTransaction(on)
        val deadline = SystemClock.elapsedRealtime() + 20_000L
        var observedGearhead = false
        var menuOpened = false
        var confirmationOpened = false
        var cancelled = false
    }

    private val handler = Handler(Looper.getMainLooper())
    private var pending: Request? = null
    val busy get() = pending != null
    private val tick = object : Runnable {
        override fun run() {
            val request = pending ?: return
            checkRequest(request)
            if (pending === request) handler.postDelayed(this, 300)
        }
    }

    fun request(on: Boolean, done: (String?) -> Unit) {
        if (busy) {
            done("Android Auto settings are busy. Try again.")
            return
        }
        pending = Request(on, done)
        HeadunitServerController.detail = if (on) "Starting head unit server…" else "Stopping head unit server…"
        DriveEvents.changed(service)
        try {
            service.startActivity(Intent(Intent.ACTION_APPLICATION_PREFERENCES)
                .setPackage(PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: RuntimeException) {
            finish("Open Android Auto settings and change its server manually.")
            return
        }
        handler.postDelayed(tick, 300)
    }

    fun cancelStart() {
        val request = pending ?: return
        if (!request.on) return
        request.cancelled = true
        // A command already accepted can only be verified. Never click it again.
        if (!request.transaction.clicked) finish("Head unit server start cancelled.")
    }

    fun disconnect() = finish("Assistance disconnected. Check the server manually in Android Auto.", false)

    /** Called for package-filtered Android Auto events only. No window reads while idle. */
    fun advance() {
        val request = pending ?: return
        request.observedGearhead = true
        checkRequest(request)
    }

    private fun checkRequest(r: Request) {
        val prefs = HubPreferences(service)
        when {
            !prefs.manageHeadunitServer || !prefs.headunitAssistanceApproved ->
                return finish("Server assistance is disabled. Use the Android Auto menu.", false)
            !r.on && !prefs.headunitServerOwned ->
                return finish("A manually started server stays under your control.", false)
            service.getSystemService(KeyguardManager::class.java).isKeyguardLocked ->
                return finish("Unlock your phone and try again, or use the Android Auto menu.", false)
            SystemClock.elapsedRealtime() >= r.deadline ->
                return finish("Unable to confirm the server. Check the Android Auto menu manually.")
            !r.observedGearhead -> return
        }
        try {
            inspectMenu(r, prefs)
        } catch (_: IllegalStateException) {
            if (pending === r) finish("The settings screen changed. Use the Android Auto menu manually.")
        } catch (_: SecurityException) {
            if (pending === r) finish("Android Auto settings are unavailable. Check the server manually.")
        }
    }

    private fun inspectMenu(r: Request, prefs: HubPreferences) {
        val root = service.rootInActiveWindow ?: return
        if (root.packageName?.toString() != PACKAGE) {
            r.observedGearhead = false
            return
        }
        val nodes = visibleNodes(root)
        val starts = nodes.filter { HeadunitMenuLabels.isStart(it.text?.toString()) }
        val stops = nodes.filter { HeadunitMenuLabels.isStop(it.text?.toString()) }
        if (starts.isNotEmpty() || stops.isNotEmpty()) {
            if (!r.menuOpened) return
            if (starts.size + stops.size != 1) {
                finish("Ambiguous server menu. Check Android Auto manually.")
                return
            }
            when (r.transaction.observe(starts.isNotEmpty(), stops.isNotEmpty(), r.confirmationOpened)) {
                HeadunitMenuTransaction.Decision.INVALID -> finish("Use the Android Auto menu manually.")
                HeadunitMenuTransaction.Decision.WAIT -> Unit
                HeadunitMenuTransaction.Decision.COMPLETE -> {
                    // A server already on at the beginning of a new session stays manual.
                    prefs.headunitServerOwned = r.transaction.startedByThisRequest
                    prefs.headunitServerAutomatic = false
                    finish(if (r.cancelled) "Head unit server start cancelled." else null)
                }
                HeadunitMenuTransaction.Decision.CLICK_ONCE -> {
                    val command = if (r.on) starts.single() else stops.single()
                    if (!click(command)) {
                        finish("Server command failed. Use the Android Auto menu manually.")
                        return
                    }
                    if (r.transaction.startedByThisRequest) {
                        // Keep the reminder if the phone locks before confirmation.
                        prefs.headunitServerOwned = true
                        prefs.headunitServerAutomatic = false
                    }
                }
            }
            return
        }

        if (!HeadunitMenuLabels.isLandingPage(nodes.asSequence().mapNotNull { it.text?.toString() })) return
        val reopening = r.menuOpened && r.transaction.clicked && !r.confirmationOpened
        if (r.menuOpened && !reopening) return
        val button = nodes.singleOrNull { HeadunitMenuLabels.isMore(it.contentDescription?.toString()) } ?: return
        if (!click(button)) {
            finish("Open the Android Auto menu manually.")
            return
        }
        r.confirmationOpened = reopening
        r.menuOpened = true
    }

    private fun finish(error: String?, returnToApp: Boolean = true) {
        val request = pending ?: return
        pending = null
        handler.removeCallbacksAndMessages(null)
        HeadunitServerController.detail = error ?: when {
            !request.on -> "Head unit server stopped."
            request.transaction.startedByThisRequest -> "Server started. Tap Stop here when done."
            else -> "The server was already running. Stop it manually in Android Auto."
        }
        if (returnToApp) try {
            service.startActivity(Intent(service, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: RuntimeException) {
            // The result is also shown when the user reopens the app.
        }
        request.done(error)
        DriveEvents.changed(service)
        DriveEvents.engineChanged(service)
    }

    private fun visibleNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = ArrayList<AccessibilityNodeInfo>()
        val todo = java.util.ArrayDeque<AccessibilityNodeInfo>()
        todo.add(root)
        var remaining = 400
        while (todo.isNotEmpty() && remaining-- > 0) {
            val node = todo.removeFirst()
            if (node.packageName?.toString() != PACKAGE) continue
            if (node.isVisibleToUser) result.add(node)
            for (i in 0 until node.childCount) {
                if (todo.size >= remaining) break
                node.getChild(i)?.let(todo::addLast)
            }
        }
        return result
    }

    private fun click(node: AccessibilityNodeInfo): Boolean {
        var current = node
        repeat(5) {
            if (current.packageName?.toString() != PACKAGE || !current.isVisibleToUser || !current.isEnabled) return false
            if (current.isClickable) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            current = current.parent ?: return false
        }
        return false
    }

    companion object {
        const val PACKAGE = HeadunitMenuLabels.PACKAGE
    }
}
