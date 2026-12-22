// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Run on the dedicated RamTest virtual phone. No Bluetooth, receiver or VPN required. */
class BatteryOptimizationScreenTest {
    @Test fun optionalAdviceDismissalAndSettingsRoundTrip() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("batteryScreen") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val ui = inst.uiAutomation
        fun shell(cmd: String) = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd))
            .bufferedReader().use { it.readText().trim() }
        check(ctx.packageName == "com.teslahub.app.test" && shell("getprop ro.kernel.qemu") == "1" &&
            shell("getprop ro.boot.qemu.avd_name") == "RamTest")
        val settings = ctx.getSharedPreferences("teslahub_settings", Context.MODE_PRIVATE)
        val options = ctx.getSharedPreferences("ram_ui", Context.MODE_PRIVATE)
        val prefs = HubPreferences(ctx)
        val key = "batteryAdviceShown"
        val car = "02:00:00:00:00:33"
        check(!HubRuntime.serviceRunning && prefs.carAddress == null && !options.contains(key))
        check(BatteryOptimization.read(ctx) == BatteryOptimization.OPTIMIZED)
        var phone: Activity? = null
        fun waitFor(label: String, predicate: () -> Boolean) {
            val until = SystemClock.elapsedRealtime() + 12_000L
            while (!predicate()) {
                if (SystemClock.elapsedRealtime() > until) error("Timed out waiting for $label")
                SystemClock.sleep(120)
            }
        }
        fun node(label: String): AccessibilityNodeInfo? {
            val root = ui.rootInActiveWindow ?: return null
            if (root.packageName?.toString() != ctx.packageName) return null
            return root.findAccessibilityNodeInfosByText(label).firstOrNull { it.isVisibleToUser }
        }
        fun tap(label: String) {
            waitFor(label) { node(label) != null }
            var target = requireNotNull(node(label))
            while (!target.isClickable) target = requireNotNull(target.parent)
            check(target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun launch() {
            phone = inst.startActivitySync(Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            inst.waitForIdleSync()
        }
        fun close() {
            phone?.let { inst.runOnMainSync { it.finish() } }
            inst.waitForIdleSync()
            phone = null
        }
        try {
            launch()
            waitFor("no suggestion before auto-start") { node("Permissions") != null }
            assertFalse(options.contains(key))
            close()
            // Simulate an existing association preserved over an APK update.
            settings.edit().putString("car_address", car).apply()
            prefs.setAutoStart(car)
            launch()
            tap("Keep current setting")
            waitFor("return to Start") { node("Start") != null && node("Permissions") != null }
            assertTrue(options.getBoolean(key, false))
            assertEquals(car, prefs.autoStartCar)
            assertEquals(BatteryOptimization.OPTIMIZED, BatteryOptimization.read(ctx))
            close()
            launch()
            tap("Permissions")
            waitFor("optimized status on row") { node("Battery optimization")?.text.toString().contains("Optimized") }
            tap("Battery optimization")
            tap("Open battery settings")
            waitFor("Android Settings") { ui.rootInActiveWindow?.packageName?.toString() == "com.android.settings" }
            ui.waitForIdle(400, 5000)
            // Adjust only this test package on the empty AVD, then confirm the foreground refresh.
            shell("cmd deviceidle whitelist +com.teslahub.app.test")
            waitFor("power exemption") { BatteryOptimization.read(ctx) == BatteryOptimization.UNRESTRICTED }
            ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            waitFor("updated exemption on return") { node("Unrestricted") != null && node("Done") != null }
            tap("Done")
            shell("cmd deviceidle whitelist -com.teslahub.app.test")
            waitFor("normal optimization") { BatteryOptimization.read(ctx) == BatteryOptimization.OPTIMIZED }
            shell("cmd appops set com.teslahub.app.test RUN_ANY_IN_BACKGROUND ignore")
            waitFor("background restriction") { BatteryOptimization.read(ctx) == BatteryOptimization.RESTRICTED }
            tap("Permissions")
            waitFor("restricted status on row") { node("Battery optimization")?.text.toString().contains("Restricted") }
            tap("Battery optimization")
            tap("Done")
            waitFor("dismissed") { node("Start") != null }
            assertEquals(car, prefs.autoStartCar)
            assertNull(NetworkControl.launcherOwner)
        } finally {
            shell("cmd appops set com.teslahub.app.test RUN_ANY_IN_BACKGROUND default")
            shell("cmd deviceidle whitelist -com.teslahub.app.test")
            close()
            prefs.setAutoStart(null)
            settings.edit().remove("car_address").commit()
            options.edit().remove(key).commit()
        }
    }
}
