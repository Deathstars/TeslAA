// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.TetheringManager
import android.net.TetheringInterface
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.OsConstants
import androidx.annotation.RequiresApi
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Use a single session-local Tesla endpoint. The Wi-Fi tether only identifies allowed clients. */
class HubService : VpnService() {
    private val active = AtomicBoolean()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var worker: Thread? = null
    private var watcher: AutoCloseable? = null
    @Volatile private var wifiTethers: Set<String>? = null
    @Volatile private var current: LocalNetwork.Binding? = null
    @Volatile private var tunnel: ParcelFileDescriptor? = null
    private val gate = Any()
    private lateinit var server: LocalHttpServer
    private var renewServer = false
    @Volatile private var carMonitor: CarBluetoothMonitor? = null
    private var nextCheck = 0L
    private var stopWithCar = true
    private var hotspotCar: String? = null

    private fun newServer(browserTest: Boolean) = LocalHttpServer({ path -> assets.open(path).use { it.readBytes() } },
            allowClient = { peer, endpoint ->
                LocalRoutePolicy.allowsRequest(peer, endpoint, current, tunnel != null)
            },
            onExternalConnection = { BrowserContact.connected() },
            onRequestError = { HubRuntime.lastRequestError = it },
            onBrowserEvent = BrowserContact::record,
            onProjectionReport = { BrowserProjectionEvidence.record(this, it) },
            hotspotClient = { peer -> LocalRoutePolicy.isHotspotPeer(peer, current) },
            browserTest = browserTest,
            onClientReady = { generation ->
                main.post {
                    if (active.get() && live === this && current != null && !browserTest)
                        NetworkControl.clientReady(this, generation)
                }
            })

    override fun onCreate() {
        super.onCreate()
        ProjectionVideo.configure(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Browser connection", NotificationManager.IMPORTANCE_LOW))
    }

    @RequiresApi(36)
    private fun watchTethers(): AutoCloseable {
        val manager = getSystemService(TetheringManager::class.java)
        val listener = object : TetheringManager.TetheringEventCallback {
            override fun onTetheredInterfacesChanged(interfaces: Set<TetheringInterface>) {
                if (!active.get()) return
                val names = interfaces.filter { it.type == TetheringManager.TETHERING_WIFI }
                    .map { it.getInterface() }.toSet()
                synchronized(gate) {
                    wifiTethers = names
                    if (current != null && current?.interfaceName !in names) replaceTether(null)
                }
                worker?.interrupt()
            }
        }
        manager.registerTetheringEventCallback(mainExecutor,listener)
        return AutoCloseable { manager.unregisterTetheringEventCallback(listener) }
    }

    private fun notifySession() {
        val stop = PendingIntent.getService(this,0,Intent(this,HubService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        startForeground(87651, Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.teslaa_name))
            .setContentText(if (NetworkControl.launcherOwner == NetworkControl.Owner.AUTOMATIC)
                "Started by Bluetooth · Tesla address" else "Tesla address · local VPN")
            .setSmallIcon(R.drawable.ic_notification).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null,"Stop",stop).build()).build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            NetworkControl.stopFromPhone(this)
            stopSelf()
            return START_NOT_STICKY
        }
        if (NetworkControl.launcherOwner == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        notifySession()
        if (active.compareAndSet(false,true)) {
            live = this
            wifiTethers = null
            watchCar()
            HubRuntime.resetRequests()
            BrowserContact.reset()
            HubRuntime.localRouteStatus = ""
            HubRuntime.serviceRunning = true
            HubRuntime.serverError = "Checking hotspot…"
            if (Build.VERSION.SDK_INT >= 36) watcher = runCatching { watchTethers() }.getOrNull()
            val browserTest = NetworkControl.browserTest
            worker = thread(start = false, name = "Ram-hotspot", isDaemon = true) { runServerLoop(browserTest) }
            worker?.start()
        }
        return START_NOT_STICKY
    }

    // Only called under gate, after the phone has explicitly approved the local VPN.
    // Keep it while the hotspot reconnects, but remove the listener whenever the tether is lost.
    private fun ensureAddress(): Boolean {
        if (tunnel != null) return true
        return try {
            check(!NetworkDiagnostics.read(this).vpnActive) { "Another VPN is active. The Tesla address needs the VPN slot." }
            check(prepare(this) == null) { "Approve the Tesla address under Permissions." }
            check(NetworkInterface.getByInetAddress(LocalRoutePolicy.binding.address) == null) {
                "Tesla address is already in use."
            }
            tunnel = Builder().setSession("TeslAA · Tesla address")
                .addAddress(LocalRoutePolicy.ADDRESS, 32)
                .addRoute(LocalRoutePolicy.ADDRESS, 32)
                .addAllowedApplication(packageName)
                .allowFamily(OsConstants.AF_INET6)
                .setMtu(1500)
                .establish() ?: error("Android declined the Tesla address.")
            HubRuntime.localRouteRunning = true
            HubRuntime.localRouteStatus = "Checking Tesla address…"
            true
        } catch (e: Exception) {
            fail((e as? IllegalStateException)?.message ?: "Cannot start the Tesla address. Check VPN access in Permissions.")
            false
        }
    }

    private fun fail(reason: String) {
        val sessionWorker = worker
        main.post {
            if (active.get() && live === this && worker === sessionWorker) NetworkControl.addressFailed(this, reason)
        }
    }

    override fun onRevoke() {
        fail("Android revoked the local VPN. Check Permissions before restarting.")
    }

    private fun replaceTether(binding: LocalNetwork.Binding?) {
        current = null
        HubRuntime.localRouteUrl = null
        HubRuntime.localRouteStatus = ""
        if (::server.isInitialized) server.reconcile(emptyList())
        ProjectionVideo.forgetBrowser()
        HubRuntime.resetRequests()
        BrowserContact.reset()
        HubRuntime.addresses = emptyList()
        HubRuntime.serverChecks = emptyList()
        current = binding
        nextCheck = 0
    }

    // Unbind before the old viewer is revoked. A fresh HTTP server has a new drive ID
    // so a paired browser can reconnect through the normal authorization flow.
    private fun requestCheck(restart: Boolean): Boolean = synchronized(gate) {
        if (!active.get() || live !== this) return false
        if (restart) {
            replaceTether(null)
            renewServer = true
            HubRuntime.serverError = "Restarting browser server…"
        }
        nextCheck = 0
        worker?.interrupt()
        true
    }

    private fun runServerLoop(browserTest: Boolean) {
        synchronized(gate) {
            if (!active.get() || Thread.currentThread() !== worker) return
            server = newServer(browserTest)
        }
        while (active.get() && Thread.currentThread() === worker) {
            try {
                monitorCar()
                refreshServer(browserTest)
            } catch (_: Exception) {
                synchronized(gate) {
                    if (!active.get() || Thread.currentThread() !== worker) return
                    replaceTether(null)
                    HubRuntime.serverError = "Check the hotspot connection."
                }
            }
            try { Thread.sleep(1500) } catch (_: InterruptedException) { }
        }
    }

    private fun refreshServer(browserTest: Boolean) {
        val names = wifiTethers ?: HotspotAssistance.activeWifiTethers(this)
        val binding = LocalNetwork.singleHotspot(LocalNetwork.discover(confirmedTethers = names), names)
        val direct: LocalNetwork.Binding
        val local = LocalRoutePolicy.binding
        synchronized(gate) {
            if (!active.get() || Thread.currentThread() !== worker || (wifiTethers != null && wifiTethers != names)) return
            if (renewServer) {
                server.close()
                server = newServer(browserTest)
                renewServer = false
            }
            if (binding != current) replaceTether(binding)
            direct = current ?: run {
                HubRuntime.serverError = if (names.isEmpty()) "Turn on your hotspot in Permissions."
                    else "No unique hotspot address was found."
                return
            }
            if (!ensureAddress()) return
            server.reconcile(listOf(local))
            if (local !in server.boundAddresses()) {
                fail("Cannot open the Tesla address on port 8765. Stop other local servers and retry.")
                return
            }
            if (SystemClock.elapsedRealtime() < nextCheck) return
            nextCheck = SystemClock.elapsedRealtime() + 8000
        }
        val result = ServerHealthCheck.check(local)
        synchronized(gate) {
            if (!active.get() || current !== direct || tunnel == null || Thread.currentThread() !== worker) return
            HubRuntime.serverChecks = listOf(result)
            HubRuntime.serverCheckedAt = System.currentTimeMillis()
            HubRuntime.serverError = if (result.passed) "Ready" else "Checking Tesla address…"
            HubRuntime.addresses = if (result.passed) listOf(local) else emptyList()
            HubRuntime.localRouteUrl = if (result.passed) local.url else null
            HubRuntime.localRouteStatus = if (result.passed) "" else "Tesla address check failed. Retrying…"
            if (result.passed) main.post {
                if (active.get() && current === direct && HubRuntime.localRouteUrl == local.url) {
                    NetworkControl.addressReady(this)
                }
            }
        }
    }

    private fun watchCar() {
        carMonitor?.close()
        carMonitor = null
        HubRuntime.carConnected = false
        HubRuntime.shutdownRemainingSeconds = null
        HubRuntime.bluetoothStatus = "Auto-stop off · Select Car Bluetooth in Permissions."
        hotspotCar = null
        if (NetworkControl.browserTest) return
        val prefs = HubPreferences(this)
        stopWithCar = prefs.stopOnDisconnect
        if (prefs.carHotspotEnabled) hotspotCar = prefs.autoStartCar
        if (!stopWithCar && hotspotCar == null) {
            HubRuntime.bluetoothStatus = "Auto-stop off · Tap Stop when finished."
            return
        }
        val address = prefs.carAddress ?: return
        HubRuntime.bluetoothStatus = "Checking car Bluetooth…"
        carMonitor = CarBluetoothMonitor(this, address).also { it.bind() }
    }

    private fun monitorCar() {
        val monitor = carMonitor ?: return
        val sessionWorker = Thread.currentThread()
        val now = SystemClock.elapsedRealtime()
        val reading = monitor.read()
        main.post {
            // Ignore delayed results after Stop, a new drive, or a change to car settings.
            if (!active.get() || worker !== sessionWorker || carMonitor !== monitor) return@post
            val state = if (SystemClock.elapsedRealtime() - now < 3_000L && CarBluetoothMonitor.permitted(this))
                reading else ConnectionSession.Observation.UNKNOWN
            val stop = monitor.session.shouldStop(state, now)
            HubRuntime.carConnected = state == ConnectionSession.Observation.CONNECTED
            val remaining = monitor.session.remaining(now)
            HubRuntime.shutdownRemainingSeconds = remaining.takeIf { stopWithCar }
            HubRuntime.bluetoothStatus = when (state) {
                ConnectionSession.Observation.CONNECTED -> "Car Bluetooth connected"
                ConnectionSession.Observation.DISCONNECTED -> when {
                    stopWithCar -> "Car Bluetooth disconnected · Stopping in ${remaining ?: 0} s"
                    remaining != null -> "Bluetooth disconnected · Checking hotspot in $remaining s"
                    else -> "Car Bluetooth disconnected · Auto-stop off"
                }
                ConnectionSession.Observation.UNKNOWN -> {
                    monitor.bind()
                    "Checking car Bluetooth · Use Stop to end manually."
                }
            }
            hotspotCar?.let { HotspotController.carReading(this, it, state, stop) }
            if (stop && stopWithCar) NetworkControl.stopTeslaMode(this)
        }
    }

    private fun endSession() {
        if (!active.getAndSet(false)) return
        if (hotspotCar != null) HotspotController.endTrip()
        hotspotCar = null
        if (live === this) {
            live = null
            NetworkControl.launcherDestroyed(this)
        }
        carMonitor?.close()
        carMonitor = null
        HubRuntime.carConnected = false
        HubRuntime.shutdownRemainingSeconds = null
        HubRuntime.bluetoothStatus = ""
        runCatching { watcher?.close() }
        watcher = null
        worker?.interrupt()
        synchronized(gate) {
            replaceTether(null)
            HubRuntime.serviceRunning = false
            if (::server.isInitialized) server.close()
            runCatching { tunnel?.close() }
            tunnel = null
            HubRuntime.localRouteRunning = false
            HubRuntime.serverError = "Stopped"
        }
    }

    override fun onDestroy() {
        endSession()
        if (::server.isInitialized) server.close()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "ram_browser"
        private const val STOP = "com.ramproject.autobridge.STOP"
        @Volatile private var live: HubService? = null

        // A new tether gets a new binding object even when Android reused the address.
        fun session(): LocalNetwork.Binding? = live?.current
        internal fun carSettingsChanged() { live?.watchCar() }
        internal fun restartListener() = live?.requestCheck(restart = true) == true
        internal fun recheckAddress() { live?.requestCheck(restart = false) }
        fun stopSession() { live?.endSession() }
    }
}
