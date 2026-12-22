// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Isolated RamTest AVD with the test package linked to a simulated Tesla.
 * Synthetic profile observations, real bound service, Settings and Android tether callbacks.
 * The harness must enable the service in the disposable test image for this test only.
 */
class HotspotDriveTest {
    @Test fun verifiedDriveStartsAndReleasesTether() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testHotspotDrive") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        // Do not install a second Accessibility client while testing the real service.
        check(ctx.packageName == "com.teslahub.app.test" &&
            android.os.Build.HARDWARE in setOf("ranchu", "goldfish") &&
            InstrumentationRegistry.getArguments().getString("testAvd") == "RamTest")
        val car = "02:00:00:00:00:33"
        val prefs = HubPreferences(ctx)
        check(CarAssociation.associated(ctx, car) && CarBluetoothMonitor.permitted(ctx))
        check(!HubRuntime.serviceRunning && NetworkControl.launcherOwner == null && (prefs.carAddress == null || prefs.carAddress == car))
        val owner = NetworkControl::class.java.getDeclaredField("launcherOwner").apply { isAccessible = true }
        val test = NetworkControl::class.java.getDeclaredField("browserTest").apply { isAccessible = true }
        val original = NetworkControl.browserTest
        val wifi = LinkedBlockingQueue<Set<String>>()
        val watcher = HotspotAssistance.watchWifi(ctx) { if (it != null) wifi.offer(it) }
        fun waitFor(label: String, condition: () -> Boolean) {
            val until = SystemClock.elapsedRealtime() + 18_000L
            while (SystemClock.elapsedRealtime() < until) {
                var ok = false
                inst.runOnMainSync { ok = condition() }
                if (ok) return
                SystemClock.sleep(350)
            }
            error("Timed out at $label. ${HotspotController.message}")
        }
        try {
            check(checkNotNull(wifi.poll(8, TimeUnit.SECONDS)).isEmpty())
            waitFor("service binding") { HotspotController.service != null }
            inst.runOnMainSync {
                val info = checkNotNull(HotspotController.service).serviceInfo
                assertTrue(info.capabilities and android.accessibilityservice.AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0)
                assertTrue(info.eventTypes and android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED != 0)
            }
            inst.runOnMainSync {
                prefs.selectCar(car, "Test Tesla")
                prefs.setAutoStart(car)
                HotspotController.setEnabled(ctx, true)
                test.setBoolean(null, false)
                owner.set(null, NetworkControl.Owner.AUTOMATIC)
                HubRuntime.carConnected = true
            }
            waitFor("start") {
                HotspotController.carReading(ctx, car, ConnectionSession.Observation.CONNECTED, false)
                wifi.poll()?.isNotEmpty() == true
            }
            waitFor("ownership") { HotspotController.message == null && !HotspotController.busy }
            inst.runOnMainSync {
                HubRuntime.carConnected = false
                HotspotController.carReading(ctx, car, ConnectionSession.Observation.DISCONNECTED, false)
            }
            assertNull("Premature shutdown", wifi.poll(1500, TimeUnit.MILLISECONDS))
            inst.runOnMainSync {
                HotspotController.carReading(ctx, car, ConnectionSession.Observation.DISCONNECTED, true)
            }
            waitFor("shutdown") { wifi.poll()?.isEmpty() == true }
            waitFor("cleanup") { HotspotController.message == null && !HotspotController.busy }
        } finally {
            watcher.close()
            inst.runOnMainSync {
                HubRuntime.carConnected = false
                owner.set(null, null)
                test.setBoolean(null, original)
                HotspotController.setEnabled(ctx, false)
                prefs.setAutoStart(null)
                prefs.clearCar()
            }
            // Finish queued preference writes before Instrumentation terminates this process.
            check(ctx.getSharedPreferences("teslahub_settings", 0).edit().commit())
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_HOME).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
