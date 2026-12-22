package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject

/** A grant in Android and consent in the app are both required for a phone-initiated action. */
object HeadunitServerController {
    private const val MANUAL = "Use the Android Auto menu to start and stop the head unit server."
    private val actions = HeadunitActionGate()
    internal var detail = MANUAL

    fun available(context: Context): Boolean {
        val prefs = HubPreferences(context)
        return prefs.manageHeadunitServer && prefs.headunitAssistanceApproved &&
            DriveAssistance.state(context) == DriveAssistanceState.READY
    }

    fun setup(activity: Activity, done: () -> Unit = {}) {
        AlertDialog.Builder(activity).setTitle("Use Android Auto server assistance?")
            .setMessage("Start waits for the paired browser. When it connects, this Accessibility service can open Android Auto settings on your unlocked phone and start the head unit server. Tapping Stop can close it. It leaves a server you started yourself running.\n\nScreen contents are never saved or sent. Hotspot changes require separate approval in TeslAA Settings. You can use the menu manually instead. Enable Android Auto developer mode yourself first. You can disable this service in Accessibility settings at any time.")
            .setNegativeButton("Keep manual control", null)
            .setPositiveButton("Enable assistance") { _, _ ->
                HubPreferences(activity).apply {
                    headunitAssistanceApproved = true
                    manageHeadunitServer = true
                }
                if (HotspotController.service == null) {
                    try {
                        activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (_: RuntimeException) {
                        Toast.makeText(activity, "Open Settings → Accessibility → Android Auto server assistance.", Toast.LENGTH_LONG).show()
                    }
                }
                done()
                DriveEvents.changed(activity)
            }.show()
    }

    fun disable(context: Context) {
        actions.clear()
        HubPreferences(context).apply {
            manageHeadunitServer = false
            headunitAssistanceApproved = false
        }
        detail = MANUAL
        DriveEvents.changed(context)
    }

    // Called by local phone actions only. Opening a browser session never grants consent.
    fun authorizeStart() = actions.authorizeForDrive()
    val deferredStart get() = actions.deferredStart
    fun cancelStart() = actions.cancelStart()
    fun authorizeStop() = actions.authorize(false, SystemClock.elapsedRealtime())

    fun start(context: Context, automatic: Boolean, done: (String?) -> Unit) {
        if (automatic || !HubPreferences(context).manageHeadunitServer) {
            done(null)
            return
        }
        request(context, true, done)
    }

    fun stopOwned(context: Context, done: (String?) -> Unit) {
        if (!HubPreferences(context).headunitServerOwned) {
            done(null)
            return
        }
        request(context, false, done)
    }

    private fun request(context: Context, on: Boolean, done: (String?) -> Unit) {
        val service = HotspotController.service
        val problem = when {
            !actions.consume(on, SystemClock.elapsedRealtime()) ->
                if (on) "Tap Start on the phone or use the Android Auto menu."
                else "The server may still be running. Tap Stop on your phone or stop it in Android Auto."
            service == null || !available(context) -> MANUAL
            service.busy -> "Android Auto settings are busy. Try again."
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked ->
                "Unlock your phone and try again, or use the Android Auto menu."
            else -> null
        }
        if (problem != null || service == null) {
            detail = problem ?: MANUAL
            done(detail)
            return
        }
        service.requestHeadunit(on, done)
    }

    fun snapshot(context: Context) = JSONObject().put("managed", HubPreferences(context).manageHeadunitServer)
        .put("assistanceReady", available(context)).put("owned", HubPreferences(context).headunitServerOwned).put("detail", label(context))

    fun label(context: Context): String {
        val prefs = HubPreferences(context)
        return when {
            !prefs.manageHeadunitServer -> MANUAL
            !available(context) -> "Enable Android Auto server assistance in Accessibility, or use the Android Auto menu."
            detail != MANUAL -> detail
            prefs.headunitServerOwned -> "Check the server in Android Auto. It may still be running."
            else -> "Server assistance is ready."
        }
    }
}
