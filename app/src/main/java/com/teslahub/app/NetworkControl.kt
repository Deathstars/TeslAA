package com.teslahub.app

import android.content.Context
import android.content.Intent

object NetworkControl {
    // Main-thread desired ownership also covers the interval before Android delivers
    // onStartCommand. A late automatic delivery must never undo a manual stop.
    enum class Owner {
        MANUAL, AUTOMATIC;

        companion object {
            fun onStart(current: Owner?, automatic: Boolean) =
                if (automatic) current ?: AUTOMATIC else MANUAL
            fun mayStop(current: Owner?, automaticOnly: Boolean) =
                !automaticOnly || current == AUTOMATIC
        }
    }
    internal enum class TeslaModeAction(val label: String) {
        START("Start projection"),
        STOP("Stop projection"),
        STOPPING("Stopping…");

        companion object {
            fun resolve(projectionActive: Boolean, projectionStopping: Boolean,
                        launcherRequested: Boolean, launcherRunning: Boolean) = when {
                projectionStopping -> STOPPING
                projectionActive || launcherRequested || launcherRunning -> STOP
                else -> START
            }
        }
    }

    private val pending = TeslaStartGate()
    val waitingForClient get() = pending.waitingForClient
    val restartingDisplay get() = pending.restarting
    var browserTest = true
        private set
    var launcherOwner: Owner? = null
        private set
    var routeProblem: String? = null
        private set

    fun startLauncher(context: Context, automatic: Boolean, testOnly: Boolean = true): String? {
        val prefs = HubPreferences(context)
        if (automatic && (prefs.autoStartCar == null || launcherOwner != null ||
                !HubRuntime.carConnected || prefs.suppressed(DriveActionGate.Action.TESLA))) return null
        routeProblem = null
        browserTest = testOnly
        launcherOwner = Owner.onStart(launcherOwner, automatic)
        try {
            context.startForegroundService(Intent(context, HubService::class.java))
        } catch (e: RuntimeException) {
            if (!HubRuntime.serviceRunning && !HubRuntime.localRouteRunning) launcherOwner = null
            return "Browser server start blocked (${e.javaClass.simpleName}). Open TeslAA and retry."
        }
        DriveEvents.changed(context)
        return null
    }

    fun startTeslaMode(context: Context, automatic: Boolean): String? {
        if (automatic && (launcherOwner != null || HubRuntime.serviceRunning)) return null
        val routeIssue = startLauncher(context, automatic, testOnly = false)
        if (routeIssue != null || launcherOwner == null || (automatic && launcherOwner != Owner.AUTOMATIC)) return routeIssue
        pending.arm()
        return null
    }

    // Main thread. Keep the approved local VPN and the Android Auto developer server.
    // A pending initial start (including Settings assistance) will read the new display preferences.
    fun restartForDisplayChange() {
        if (launcherOwner == null || TeslaReceiverClient.isStopping || restartingDisplay) return
        if (waitingForClient || browserTest || !TeslaReceiverClient.active || !HubService.restartListener()) return
        pending.requestRestart(android.os.SystemClock.elapsedRealtime())
        TeslaReceiverClient.stop()
    }

    internal fun receiverClosed(context: Context, status: ReceiverBridge.State) {
        if (!restartingDisplay) return
        if (status == ReceiverBridge.State.STOPPED) HubService.recheckAddress()
        else addressFailed(context, "Could not restart Android Auto. Tap Start to retry.")
    }

    // Health enables pairing, never an initial receiver start. A user-requested display
    // restart is the only case where a health check can resume an existing projection.
    fun addressReady(context: Context) {
        val owner = launcherOwner ?: return
        if (browserTest) return
        if (waitingForClient) {
            ProjectionVideo.access.setReady(true)
            return
        }
        when (pending.consumeRestart(android.os.SystemClock.elapsedRealtime(), TeslaReceiverClient.active)) {
            TeslaStartGate.Restart.NONE -> return
            TeslaStartGate.Restart.EXPIRED -> addressFailed(context, "Setup took too long. Tap Start again.")
            TeslaStartGate.Restart.READY -> {
                val error = AndroidAutoController.startTeslaReceiver(context, owner == Owner.AUTOMATIC,
                    reuseHeadunitServer = true)
                if (error != null) addressFailed(context, error)
            }
        }
    }

    // Main thread only. Recheck after handoff from the socket thread so a late
    // request, an unpaired viewer or a previous drive cannot start projection.
    internal fun clientReady(context: Context, generation: Long) {
        val owner = launcherOwner ?: return
        if (!waitingForClient || browserTest || HubRuntime.localRouteUrl == null ||
            !ProjectionVideo.access.ownsGeneration(generation)) return
        val assisted = HeadunitServerController.deferredStart
        if (assisted && (PhoneUnlockMonitor.locked(context) || HotspotController.busy)) return
        if (!pending.takeClient()) return
        val error = try {
            AndroidAutoController.startTeslaReceiver(context, owner == Owner.AUTOMATIC,
                reuseHeadunitServer = !assisted)
        } finally {
            HeadunitServerController.cancelStart()
        }
        if (error != null) addressFailed(context, error)
    }

    internal fun cancelPendingStart() {
        pending.cancel()
        HeadunitServerController.cancelStart()
    }

    fun addressFailed(context: Context, reason: String) {
        val notify = launcherOwner == Owner.AUTOMATIC
        stopTeslaMode(context)
        if (notify) CarAutoStart.problem(context, reason)
        routeProblem = reason
    }

    internal fun teslaModeAction() = TeslaModeAction.resolve(
        AndroidAutoController.teslaActive(), TeslaReceiverClient.isStopping,
        launcherOwner != null, HubRuntime.serviceRunning || HubRuntime.localRouteRunning
    )

    fun stopFromPhone(context: Context) {
        if (!browserTest && launcherOwner != null) CarAutoStart.manualStop(context)
        HeadunitServerController.authorizeStop()
        stopTeslaMode(context)
        AndroidAutoController.retryServerCleanup(context)
        context.getSystemService(android.app.NotificationManager::class.java).cancel(87655)
    }

    fun stopTeslaMode(context: Context, automaticOnly: Boolean = false) {
        AndroidAutoController.stopTeslaReceiver(context, automaticOnly)
        stopLauncher(context, automaticOnly)
    }

    private fun releaseLauncher() {
        cancelPendingStart()
        launcherOwner = null
        ProjectionVideo.setActive(false)
        routeProblem = null
    }

    // A receiver bound through the application can outlive a destroyed VPN service.
    // A normal Stop has already cleared ownership before it tears down the service.
    internal fun launcherDestroyed(context: Context) {
        if (launcherOwner == null) return
        releaseLauncher()
        AndroidAutoController.stopTeslaReceiver(context)
        DriveEvents.changed(context)
    }

    fun stopLauncher(context: Context, automaticOnly: Boolean = false) {
        if (!Owner.mayStop(launcherOwner, automaticOnly)) return
        releaseLauncher()
        HubService.stopSession()
        context.stopService(Intent(context, HubService::class.java))
        DriveEvents.changed(context)
    }

}
