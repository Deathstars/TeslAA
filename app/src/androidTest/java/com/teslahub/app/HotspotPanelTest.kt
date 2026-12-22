// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Runs only in the project test AVD. Android instrumentation supplies the Accessibility tree. */
class HotspotPanelTest {
    @Suppress("DEPRECATION")
    @Test fun verifiedSwitchAndNetworkRoundTrip() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testHotspotPanel") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val ui = inst.uiAutomation
        fun shell(cmd: String) = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(cmd))
            .bufferedReader().use { it.readText().trim() }
        check(ctx.packageName == "com.teslahub.app.test" && shell("getprop ro.kernel.qemu") == "1" &&
            shell("getprop ro.boot.qemu.avd_name") == "RamTest")
        val wifi = LinkedBlockingQueue<Set<String>>()
        val watcher = HotspotAssistance.watchWifi(ctx) { if (it != null) wifi.offer(it) }
        val pkg = "com.android.settings"
        fun open(action: String) {
            val intent = Intent(action).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val info = ctx.packageManager.resolveActivity(intent,
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY or android.content.pm.PackageManager.MATCH_SYSTEM_ONLY)
            assertEquals(pkg, info?.activityInfo?.packageName)
            ctx.startActivity(intent)
            SystemClock.sleep(1200)
            ui.waitForIdle(250, 5000)
        }
        fun find(on: Boolean): HotspotPanel.Control {
            val until = SystemClock.elapsedRealtime() + 8_000L
            do {
                val root = ui.rootInActiveWindow
                if (root != null && root.packageName?.toString() == pkg) {
                    assertNull(HotspotPanel.find(root, "other.package", root.windowId))
                    val control = HotspotPanel.find(root, pkg, root.windowId)
                    if (control != null && control.refresh() && control.toggle.isChecked == on) return control
                }
                SystemClock.sleep(300)
            } while (SystemClock.elapsedRealtime() < until)
            error("No verified hotspot switch at requested state $on")
        }
        fun network(on: Boolean): Set<String> {
            val until = SystemClock.elapsedRealtime() + 14_000L
            do {
                val sample = wifi.poll(400, TimeUnit.MILLISECONDS)
                if (sample != null && sample.isNotEmpty() == on) return sample
            } while (SystemClock.elapsedRealtime() < until)
            error("No Wi-Fi tether callback for $on")
        }
        var clicked = false
        try {
            assertTrue(checkNotNull(wifi.poll(8, TimeUnit.SECONDS)).isEmpty())
            open("com.android.settings.WIFI_TETHER_SETTINGS")
            val first = find(false)
            assertFalse("Expected the dedicated switch bar", first.toggle.isClickable)
            assertFalse(first.click(false))
            wifi.clear()
            assertTrue(first.click(true))
            clicked = true
            assertEquals(1, network(true).size)
            find(true)
            open("android.settings.TETHER_SETTINGS")
            val second = find(true)
            assertTrue("Expected the tethering list switch", second.toggle.isClickable)
            assertFalse(second.click(true))
            wifi.clear()
            assertTrue(second.click(false))
            clicked = false
            assertTrue(network(false).isEmpty())
            find(false)
        } finally {
            if (clicked) runCatching { find(true).click(false) }
            watcher.close()
            ui.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        }
    }
}
