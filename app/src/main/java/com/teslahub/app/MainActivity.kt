// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Toast

/** Phone setup and separate consent for each kind of Settings assistance. */
open class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { HubPreferences(this) }
    private val options by lazy { getSharedPreferences("ram_ui", MODE_PRIVATE) }
    private lateinit var home: NightHome
    private var settingsDialog: NightSettings? = null
    private var message: String? = null
    private var batteryDialog: AlertDialog? = null
    private var resumed = false

    private enum class Action { START, TEST, PERMISSION, AUTO }
    private var pendingCar: String? = null
    private var pendingVpn: Action? = null
    private val refresh = object : Runnable {
        override fun run() { render(); main.postDelayed(this, 1000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ProjectionVideo.configure(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        pendingCar = savedInstanceState?.getString("pending_car")
        pendingVpn = savedInstanceState?.getString("action")?.let { Action.valueOf(it) }
        setContentView(R.layout.night_home)
        home = NightHome(this)
        home.settings.setOnClickListener { showSettings() }
        home.primary.setOnClickListener {
            when {
                running() -> stop()
                prefs.headunitServerOwned -> finishServer()
                else -> begin(Action.START)
            }
            render()
        }
        home.permissions.setOnClickListener { showPermissions() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_car", pendingCar)
        outState.putString("action", pendingVpn?.name)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() {
        super.onResume()
        resumed = true
        main.removeCallbacks(refresh)
        refresh.run()
        batteryDialog?.let {
            it.setTitle(R.string.battery_title)
            it.setMessage(BatteryOptimization.read(this).details(this))
            it.getButton(AlertDialog.BUTTON_NEGATIVE)?.setText(R.string.ram_done)
        }
    }

    override fun onPause() {
        resumed = false
        main.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onDestroy() {
        settingsDialog?.dismiss()
        batteryDialog?.dismiss()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Also covers an existing Bluetooth link after an update and a system approval
        // that finishes before the launcher regains focus.
        if (hasFocus) maybeRecommendBattery()
    }
    private fun running() = NetworkControl.launcherOwner != null || AndroidAutoController.teslaActive()
    private fun installed() = try {
        val info = packageManager.getPackageInfo(AA, 0)
        ReceiverSessionEvidence.usableInstallation(info.applicationInfo?.enabled == true, info.versionName)
    } catch (_: PackageManager.NameNotFoundException) { false }
    private fun ready() = AndroidAutoController.stateJson().optJSONObject("session")?.optBoolean("setupAccepted") == true
    private fun render() {
        val on = running()
        val test = on && NetworkControl.browserTest
        val url = HubRuntime.localRouteUrl?.takeIf { on }
        val hotspotMessage = HotspotController.message?.takeIf { !test && url == null }
        val projection = AndroidAutoController.teslaActive() && !TeslaReceiverClient.isStopping
        val code = if ((projection || NetworkControl.waitingForClient) && url != null) ProjectionVideo.access.pairingCode() else null
        val connected = projection && ProjectionVideo.hasViewer()
        val cleanup = !on && prefs.headunitServerOwned
        val stopping = TeslaReceiverClient.isStopping
        val restarting = NetworkControl.restartingDisplay
        home.action(on || cleanup, pendingVpn == null && (!stopping || restarting), pendingVpn == null)
        val detail = when {
            restarting -> "Restarting Android Auto at ${prefs.projectionResolution}p · ${prefs.projectionDpi} DPI…"
            stopping -> "Stopping…"
            cleanup -> "Tap Stop to finish closing the head unit server."
            hotspotMessage != null -> hotspotMessage
            !on && prefs.autoStartCar != null && prefs.suppressed(DriveActionGate.Action.TESLA) ->
                "Stopped. Auto-start resumes when the car reconnects."
            !on -> message ?: NetworkControl.routeProblem ?: HubRuntime.automationLastError
                ?: when {
                    prefs.carHotspotEnabled -> "Waiting for ${prefs.carName} · Automatic hotspot enabled"
                    prefs.autoStartCar != null -> "Auto-start on · ${prefs.carName}. Turn on your hotspot for the Tesla."
                    else -> "Connect your Tesla to your phone’s hotspot."
                }
            url == null -> HubRuntime.localRouteStatus.ifBlank { HubRuntime.serverError }
            test -> BrowserContact.describe()
            code != null -> "Enter this PIN once in the Tesla browser."
            NetworkControl.waitingForClient && ProjectionVideo.access.hasOwner() ->
                "Browser paired · Keep the phone unlocked while Android Auto starts."
            NetworkControl.waitingForClient && HeadunitServerController.deferredStart ->
                "Waiting for the Tesla browser. Open the bookmark to start Android Auto."
            NetworkControl.waitingForClient ->
                "Waiting for the Tesla browser. Make sure the head unit server is on, then open the bookmark."
            !projection -> AndroidAutoController.teslaLabel() + ". Tap Stop and try again."
            connected && TeslaReceiverClient.streaming -> "Browser connected"
            connected -> AndroidAutoController.teslaLabel()
            !ProjectionVideo.receiverReady && NetworkControl.launcherOwner != null -> AndroidAutoController.teslaLabel()
            ProjectionVideo.access.hasOwner() -> "Reopen the bookmark in your Tesla."
            else -> "Open the bookmark in your Tesla."
        }
        // The bookmark remains useful during connection retries and after pairing.
        val live = connected && url != null && !restarting && !stopping && !test
        val title = when {
            restarting -> "Updating display"
            stopping || cleanup -> "Ending session"
            !on && (message != null || NetworkControl.routeProblem != null ||
                HubRuntime.automationLastError != null) -> "Server off"
            !on && prefs.autoStartCar != null -> "Auto-start enabled"
            !on -> "Ready to start"
            url == null -> "Tesla address"
            test -> "Connection test"
            code != null -> "Pair your browser"
            live && TeslaReceiverClient.streaming -> "Android Auto active"
            live -> "Browser connected"
            else -> "Server running"
        }
        val carStatus = HubRuntime.bluetoothStatus.takeIf { HubRuntime.serviceRunning && on && !test }
        home.show(title, detail, prefs.savedVehicleName, carStatus, code, live, HubRuntime.serviceRunning)
    }

    internal fun setAutoStop(enabled: Boolean) {
        prefs.stopOnDisconnect = enabled
        // Discard the old monitor and its countdown without restarting the server.
        HubService.carSettingsChanged()
        render()
    }

    private fun showSettings() {
        if (settingsDialog != null) return
        val dialog = NightSettings(this, prefs, busy = {
            pendingVpn != null || TeslaReceiverClient.isStopping || NetworkControl.restartingDisplay
        }) {
            NetworkControl.restartForDisplayChange()
            render()
        }
        settingsDialog = dialog
        dialog.setOnDismissListener { settingsDialog = null }
        val selected = prefs.autoStartCar
        val supported = CarAssociation.supported(this)
        val linked = selected != null && CarBluetoothMonitor.permitted(this) && CarAssociation.associated(this, selected)
        val help = when {
            !supported -> getString(R.string.ram_start_unsupported)
            selected == null -> getString(R.string.night_pair_car)
            !linked -> getString(R.string.ram_start_repair)
            else -> getString(R.string.night_auto_car, prefs.carName)
        }
        dialog.automation(R.drawable.night_bluetooth, R.string.ram_automatic_start, help,
            selected != null, selected != null || supported) { checked, _ ->
            dialog.dismiss()
            if (checked) {
                if (prefs.carAddress == null || !CarBluetoothMonitor.permitted(this))
                    chooseCar(startAfter = false, forAuto = true)
                else begin(Action.AUTO)
            } else {
                pendingCar = null
                CarAutoStart.disable(this)
                HubRuntime.automationLastError = null
                message = null
                Toast.makeText(this, "Bluetooth auto-start off.", Toast.LENGTH_SHORT).show()
            }
            render()
        }
        if (selected != null) {
            dialog.automation(R.drawable.night_hotspot, R.string.ram_auto_hotspot,
                getString(R.string.night_hotspot_help), prefs.carHotspotEnabled, linked || prefs.carHotspotEnabled) { checked, _ ->
                dialog.dismiss()
                if (checked) confirmAutomaticHotspot(selected)
                else {
                    HotspotController.setEnabled(this, false)
                    Toast.makeText(this, R.string.ram_hotspot_disabled, Toast.LENGTH_LONG).show()
                    render()
                }
            }
            if (prefs.carHotspotEnabled && linked && !HotspotController.available(this)) {
                dialog.repairHotspot { openHotspotAccessibility() }
            }
        }
        fun stopHelp() = getString(when {
            !prefs.stopOnDisconnect -> R.string.night_keep_help
            prefs.carAddress == null || !CarBluetoothMonitor.permitted(this) -> R.string.night_choose_car
            else -> R.string.night_stop_delay
        })
        dialog.automation(R.drawable.night_power, R.string.ram_keep_running,
            stopHelp(), !prefs.stopOnDisconnect, leavesSettings = false) { checked, detail ->
            setAutoStop(!checked)
            detail.text = stopHelp()
        }
        dialog.show()
    }

    private fun confirmAutomaticHotspot(car: String) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ram_hotspot_consent_title, prefs.carName))
            .setMessage(R.string.ram_hotspot_consent)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.ram_hotspot_allow) { _, _ ->
                if (prefs.autoStartCar != car || !CarBluetoothMonitor.permitted(this) ||
                    !CarAssociation.associated(this, car)) {
                    Toast.makeText(this, R.string.ram_start_repair, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                message = null
                HotspotController.setEnabled(this@MainActivity, true)
                if (!HotspotController.available(this@MainActivity)) openHotspotAccessibility()
                else Toast.makeText(this, R.string.ram_hotspot_ready, Toast.LENGTH_SHORT).show()
                render()
            }.show()
    }

    private fun openHotspotAccessibility() {
        Toast.makeText(this, R.string.ram_hotspot_accessibility_help, Toast.LENGTH_LONG).show()
        open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), getString(R.string.ram_hotspot_accessibility_help))
    }

    private fun requestCompanion() {
        val address = prefs.carAddress ?: return
        if (CarBluetoothMonitor.paired(this).none { it.address == address }) {
            chooseCar(startAfter = false, forAuto = true)
            return
        }
        pendingCar = address
        CarAssociation.request(this, address, COMPANION,
            onError = { finishCompanion(address, it) },
            onReady = { finishCompanion(address, null) })
    }

    // Android can report success through both the activity result and the association callback.
    private fun finishCompanion(address: String, issue: String?) {
        if (address != pendingCar) return
        pendingCar = null
        if (address != prefs.carAddress) return
        val error = issue ?: CarAssociation.observe(this, address)
        if (error == null) {
            prefs.setAutoStart(address)
            HubRuntime.automationLastError = null
            message = null
            CarAutoStart.probe(this, address)
            window.decorView.post { maybeRecommendBattery() }
        } else {
            message = error
        }
        Toast.makeText(this, error ?: "Bluetooth auto-start on for ${prefs.carName}.", Toast.LENGTH_LONG).show()
        render()
    }

    // Advice belongs only to the idle phone screen. It never gates a session or a permission.
    private fun maybeRecommendBattery() {
        if (!resumed || isFinishing || isDestroyed || !hasWindowFocus() || batteryDialog != null ||
            pendingVpn != null || pendingCar != null || running() || HubRuntime.serviceRunning ||
            TeslaReceiverClient.isStopping || prefs.headunitServerOwned) return
        val shown = options.getBoolean(BATTERY_ADVICE, false)
        if (shown || prefs.autoStartCar == null) return
        val current = BatteryOptimization.read(this)
        if (current.recommendOnce(prefs.autoStartCar != null, shown)) showBattery(current, advice = true)
    }

    private fun showBattery(current: BatteryOptimization, advice: Boolean = false) {
        if (batteryDialog != null || isFinishing || isDestroyed) return
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (advice) R.string.battery_advice else R.string.battery_title)
            .setMessage(current.details(this))
            .setNegativeButton(if (advice) R.string.battery_keep else R.string.ram_done, null)
            .setPositiveButton(R.string.battery_open, null)
            .create()
        dialog.setOnDismissListener { if (batteryDialog === dialog) batteryDialog = null }
        dialog.show()
        batteryDialog = dialog
        if (advice) options.edit().putBoolean(BATTERY_ADVICE, true).apply()
        // Keep this dialog underneath Settings so returning shows a fresh Android reading.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            BatteryOptimization.openSettings(this)
        }
    }

    private fun showPermissions() {
        val actions = mutableListOf<Pair<CharSequence, () -> Unit>>()
        val active = running()
        if (!active) actions.add("Tesla address · local VPN" to { begin(Action.PERMISSION) })
        actions.add("Hotspot settings" to { open(HotspotAssistance.settingsIntent(this), "Search Settings for Mobile hotspot.") })
        actions.add("Android Auto settings" to { openAuto() })
        if (!active && !prefs.headunitServerOwned) {
            val enabled = HeadunitServerController.available(this)
            actions.add((if (enabled) "Turn off server assistance" else "Server assistance · Accessibility") to {
                if (enabled) HeadunitServerController.disable(this) else HeadunitServerController.setup(this)
            })
        }
        val car = prefs.savedVehicleName ?: "Nearby devices"
        actions.add("Car Bluetooth · $car" to { chooseCar(startAfter = false) })
        val battery = android.text.SpannableStringBuilder(getString(R.string.battery_title))
            .append("\n").append(BatteryOptimization.read(this).status(this))
        actions.add(battery to { showBattery(BatteryOptimization.read(this)) })
        actions.add("Notifications" to {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                (!options.getBoolean("notificationsAsked", false) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
                askNotifications(24)
            } else open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                "Open notification settings for TeslAA.")
        })
        if (!active) {
            actions.add("Receiver notice" to { AndroidAutoController.openReceiverSetup(this) })
            actions.add("Test Tesla address" to { begin(Action.TEST) })
        } else if (AndroidAutoController.teslaActive()) {
            actions.add("Disconnect browser" to {
                ProjectionVideo.forgetBrowser()
                HubRuntime.resetRequests()
                BrowserContact.reset()
            })
        }
        actions.add("Forget paired browsers" to { forgetBrowsers() })
        actions.add("Setup and privacy" to { help() })
        AlertDialog.Builder(this).setTitle("Permissions")
            .setAdapter(ArrayAdapter(this, R.layout.ram_permission_item, actions.map { it.first })) { _, i ->
                actions[i].second()
                render()
            }
            .setNegativeButton("Done", null).show()
    }

    private fun forgetBrowsers() {
        AlertDialog.Builder(this).setTitle("Forget all paired browsers?")
            .setMessage("This disconnects the current viewer. Every browser will need a new PIN the next time it connects to this phone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Forget all") { _, _ ->
                val cleared = ProjectionVideo.forgetBrowser(all = true)
                HubRuntime.resetRequests()
                BrowserContact.reset()
                Toast.makeText(this, if (cleared) "Paired browsers forgotten." else
                    "Could not remove all saved browsers. Check phone storage.", Toast.LENGTH_LONG).show()
                render()
            }.show()
    }

    private fun askNotifications(code: Int) {
        options.edit().putBoolean("notificationsAsked", true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), code)
    }

    private fun begin(action: Action) {
        if ((running() && action != Action.AUTO) || pendingVpn != null) return
        message = null
        if (action == Action.START || action == Action.AUTO) {
            if (!installed()) {
                message = "Install or update Android Auto in Google Play."
                return
            }
            if (!ready()) {
                message = if (action == Action.AUTO) "After accepting the notice, enable auto-start in Settings."
                    else "After accepting the receiver notice, tap Start."
                AndroidAutoController.openReceiverSetup(this)
                return
            }
            if (action == Action.START && prefs.stopOnDisconnect &&
                (prefs.carAddress == null || !CarBluetoothMonitor.permitted(this))) {
                chooseCar(startAfter = true)
                return
            }
        }
        if (action != Action.PERMISSION && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !options.getBoolean("notificationsAsked", false)) {
            askNotifications(when (action) { Action.START -> 21; Action.AUTO -> 27; else -> 22 })
            return
        }
        if (!options.getBoolean("teslaOnlyAccepted", false)) {
            val existing = if (HttpsStore.isConfigured(this)) "\n\nYour saved HTTPS certificate stays on this phone. This version uses HTTP only." else ""
            AlertDialog.Builder(this).setTitle("Use the Tesla address?")
                .setMessage("TeslAA uses Android’s VPN slot for one local address. It does not send traffic to a VPN provider. Stop releases it.\n\nThis browser is remembered after the first PIN. The PIN, browser credentials, video and touch use unencrypted HTTP. Use a private, password-protected hotspot with only your car connected. Set up while parked." + existing)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue") { _, _ ->
                    options.edit().putBoolean("teslaOnlyAccepted", true).apply()
                    prepareAddress(action)
                }.show()
        } else prepareAddress(action)
    }

    private fun prepareAddress(action: Action) {
        if (pendingVpn != null) return
        if (action == Action.AUTO && HubRuntime.localRouteRunning) return requestCompanion()
        if (running() && action != Action.AUTO) return
        try {
            if (NetworkDiagnostics.read(this).vpnActive) {
                message = "Another VPN is active. TeslAA needs the VPN slot for the Tesla address."
                return
            }
            val request = VpnService.prepare(this)
            if (request != null) {
                pendingVpn = action
                startActivityForResult(request, VPN)
            } else afterPermission(action)
        } catch (_: RuntimeException) {
            pendingVpn = null
            message = "Tesla address unavailable. Check VPN access in Permissions."
        }
        render()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == COMPANION) {
            pendingCar?.let { finishCompanion(it, if (resultCode == RESULT_OK) null else
                "Car approval canceled. Auto-start stays off.") }
            return
        }
        if (requestCode != VPN) return
        val action = pendingVpn ?: return
        pendingVpn = null
        if (resultCode == RESULT_OK) afterPermission(action)
        else message = "VPN permission declined. The Tesla address needs approval."
        render()
    }

    private fun afterPermission(action: Action) {
        if (action == Action.AUTO) return requestCompanion()
        if (running()) return
        when {
            action == Action.PERMISSION -> message = if (prefs.carHotspotEnabled) {
                "Tesla address approved. Connect to your car via Bluetooth or tap Start."
            } else "Tesla address approved. Turn on your hotspot and tap Start."
            action == Action.TEST -> startSession(false)
            else -> startSession(true)
        }
    }

    private fun startSession(withAuto: Boolean) {
        if (running()) return
        HubRuntime.automationLastError = null
        message = if (withAuto) NetworkControl.startTeslaMode(this, false) else NetworkControl.startLauncher(this, false)
        if (withAuto && message == null && HeadunitServerController.available(this))
            HeadunitServerController.authorizeStart()
        render()
    }
    private fun stop() {
        message = null
        NetworkControl.stopFromPhone(this)
    }
    private fun openAuto() = open(Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(AA),
        "Search Settings for Android Auto and open its three-dot menu.")
    private fun finishServer() {
        if (HeadunitServerController.available(this)) {
            stop()
            return
        }
        AlertDialog.Builder(this).setTitle("Check the server in Android Auto")
            .setMessage("Server assistance is unavailable. In Android Auto's three-dot menu, choose Stop head unit server. If it says Start, the server is already off. Confirm here after checking.")
            .setPositiveButton("Server is off") { _, _ ->
                if (!running()) {
                    prefs.headunitServerOwned = false
                    HeadunitServerController.disable(this)
                    render()
                }
            }
            .setNeutralButton("Open settings") { _, _ ->
                open(Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(AA), "Search Settings for Android Auto.")
            }.setNegativeButton("Cancel",null).show()
    }
    private fun chooseCar(startAfter: Boolean, forAuto: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 31 && !CarBluetoothMonitor.permitted(this)) {
            if (options.getBoolean("nearbyAsked", false) &&
                !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
                if (startAfter) useManualStop(true)
                else open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")),
                    "Allow Nearby devices in TeslAA’s app permissions.")
                return
            }
            options.edit().putBoolean("nearbyAsked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                when { forAuto -> 26; startAfter -> 25; else -> 23 })
            return
        }
        val cars = CarBluetoothMonitor.paired(this)
        val dialog = AlertDialog.Builder(this).setTitle("Choose the Tesla used for calls and music")
        if (cars.isEmpty()) {
            dialog.setMessage("Turn on Bluetooth and pair the Tesla first. You can also run TeslAA and tap Stop manually.")
                .setPositiveButton("Bluetooth settings") { _, _ ->
                    open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "Open Bluetooth settings and pair your Tesla.")
                }
        } else {
            val labels = cars.map { "${it.name} · ${it.address.takeLast(5)}" }.toTypedArray()
            dialog.setItems(labels) { _, index ->
                val car = cars[index]
                val changed = car.address != prefs.carAddress
                val disabled = changed && prefs.autoStartCar != null
                prefs.selectCar(car.address, car.name)
                message = null
                if (changed) {
                    HubRuntime.automationLastError = null
                    HubService.carSettingsChanged()
                }
                if (forAuto) begin(Action.AUTO)
                else {
                    val result = when {
                        disabled -> "Car changed. Enable auto-start again in Settings for this car."
                        prefs.stopOnDisconnect -> getString(R.string.ram_stop_timed)
                        else -> getString(R.string.ram_stop_manual)
                    }
                    Toast.makeText(this, result, Toast.LENGTH_LONG).show()
                    if (startAfter) begin(Action.START)
                }
                render()
            }
        }
        if (!forAuto) dialog.setNeutralButton(if (startAfter) "Start without auto-stop" else "Use manual Stop") { _, _ ->
            useManualStop(startAfter)
        }
        dialog.setNegativeButton("Cancel", null).show()
    }

    private fun useManualStop(startAfter: Boolean) {
        setAutoStop(false)
        Toast.makeText(this, R.string.ram_stop_manual, Toast.LENGTH_LONG).show()
        if (startAfter) begin(Action.START)
        render()
    }

    override fun onRequestPermissionsResult(code:Int, permissions:Array<out String>, results:IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        when (code) {
            21, 22 -> begin(if (code == 21) Action.START else Action.TEST)
            27 -> begin(Action.AUTO)
            23, 25, 26 -> when {
                results.firstOrNull() == PackageManager.PERMISSION_GRANTED ->
                    chooseCar(startAfter = code == 25, forAuto = code == 26)
                code == 25 -> useManualStop(true)
                else -> Toast.makeText(this, "Allow Nearby devices to choose the Tesla.", Toast.LENGTH_LONG).show()
            }
        }
    }
    private fun open(intent:Intent, fallback:String) {
        try { startActivity(intent) } catch (_: RuntimeException) {
            Toast.makeText(this,fallback,Toast.LENGTH_LONG).show()
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }
    private fun help() {
        AlertDialog.Builder(this).setTitle("TeslAA 0.1.20")
            .setMessage("Set up while parked. Use a password-protected hotspot. Connect the Tesla to the same phone for Wi-Fi and Bluetooth.\n\nIn Android Auto, expand Version and tap Version and permission info ten times to enable developer mode. Start the head unit server in the three-dot menu or enable server assistance in Permissions.\n\nTap Start to open the web server or enable Start server on car Bluetooth in Settings. Approve the car once. If auto-start is delayed, check Permissions → Battery optimization. Changing it is optional. To manage the hotspot too, open Settings again and enable Automatic hotspot. In Accessibility, enable Android Auto server assistance if needed. Unlock the phone for hotspot changes. For manual control, use Permissions → Hotspot settings. Auto-start needs the Android Auto head unit server already running. Tap Stop to pause automatic starts until the next connection. For automatic stopping, allow Nearby devices and choose the Tesla used for calls and music. Android Auto starts once the paired browser connects. For server assistance keep the phone unlocked until then. Open " + LocalRoutePolicy.binding.url + " in the car. Enter the PIN once for each phone. This browser then opens Android Auto automatically. Use Permissions → Forget paired browsers to revoke access. The local VPN address uses unencrypted HTTP. Never enter account credentials.\n\nTap the gear to change Display size (DPI) or Resolution. Higher DPI makes controls larger. Choose 480p or 720p and tap Set. Display changes restart active projection. Defaults are 140 DPI and 720p.\n\nClosing the browser keeps TeslAA running. The server normally stops after 30 seconds without the selected car Bluetooth connection. To keep it running, tap the gear and turn on Do not disconnect automatically. Automatic hotspot has its own timer. A hotspot started by TeslAA turns off after 30 seconds disconnected or when you tap Stop.\n\nTap Stop when finished. Stop a manually started head unit server in Android Auto. Check that the hotspot is off.\n\nBuilt with Teslink and Open Headunit · AGPLv3+")
            .setPositiveButton("Done", null).show()
    }
    companion object {
        private const val BATTERY_ADVICE = "batteryAdviceShown"
        private const val COMPANION = 36
        private const val VPN = 35
        private const val AA = "com.google.android.projection.gearhead"
    }
}
