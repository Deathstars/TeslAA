// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Exercise the real phone screen without a physical head unit, hotspot, or VPN. */
class BookmarkDisplayTest {
    @Test fun addressSurvivesPairingAndHealthRetriesUntilStop() {
        val inst = InstrumentationRegistry.getInstrumentation()
        check(inst.targetContext.packageName == "com.teslahub.app.test")
        val activity = inst.startActivitySync(Intent(inst.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val bookmark = "http://169.254.77.1:8765/"
        val access = ProjectionVideo.access
        // Simulate the receiver lifecycle only in the isolated instrumentation APK.
        val projection = AndroidAutoController::class.java.getDeclaredField("preparingTesla").apply { isAccessible = true }
        val testMode = NetworkControl::class.java.getDeclaredField("browserTest").apply { isAccessible = true }

        val owner = NetworkControl::class.java.getDeclaredField("launcherOwner").apply { isAccessible = true }
        val pending = NetworkControl::class.java.getDeclaredField("pending").apply { isAccessible = true }
            .get(null) as TeslaStartGate
        val viewer = ProjectionVideo::class.java.getDeclaredField("viewer").apply { isAccessible = true }
        val tab = ProjectionVideo.Viewer(41, ProjectionWebSocket.Mode.LEGACY, 0, false) {}

        fun labels(view: View): List<String> = when {
            !view.isShown -> emptyList()
            view is TextView -> listOf(view.text.toString())
            view is ViewGroup -> (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
            else -> emptyList()
        }
        fun expect(visible: Boolean, status: String) {
            val timeout = SystemClock.elapsedRealtime() + 5000
            do {
                var matched = false
                inst.runOnMainSync {
                    val text = labels(activity.window.decorView)
                    matched = (bookmark in text) == visible && text.any { it.startsWith(status) }
                }
                if (matched) return
                SystemClock.sleep(100)
            } while (SystemClock.elapsedRealtime() < timeout)
            fail("Expected bookmark visibility $visible in state $status")
        }
        try {
            expect(false, "Start")
            inst.runOnMainSync {
                testMode.setBoolean(null, false)
                owner.set(null, NetworkControl.Owner.MANUAL)
                pending.arm()
                HubRuntime.serviceRunning = true
                HubRuntime.localRouteUrl = bookmark
                NetworkControl.addressReady(activity)
            }
            expect(true, "Waiting for the Tesla browser")
            assertEquals(ProjectionAccess.Result.NeedsPin, access.open(null, "car", null))
            expect(true, "PIN  ")
            val opened = access.open(null, "car", access.pairingCode()) as ProjectionAccess.Result.Opened
            expect(true, "Browser paired")
            inst.runOnMainSync {
                assertTrue(pending.takeClient())
                projection.setBoolean(null, true)
                ProjectionVideo.setActive(true)
                viewer.set(null, tab)
            }
            expect(true, "Browser connected")
            inst.runOnMainSync { tab.close() }
            expect(true, "Reopen the bookmark")
            assertTrue(HubRuntime.serviceRunning)
            assertTrue(access.open("teslink_viewer=" + opened.token, "car", null) is ProjectionAccess.Result.Opened)
            assertNull(access.pairingCode())
            HubRuntime.localRouteStatus = "Checking Tesla address…"
            HubRuntime.localRouteUrl = null
            expect(true, "Checking Tesla address")
            inst.runOnMainSync {
                projection.setBoolean(null, false)
                NetworkControl.launcherDestroyed(activity)
                assertNull(NetworkControl.launcherOwner)
                assertFalse(ProjectionVideo.receiverReady)
                assertFalse(access.hasOwner())
                HubRuntime.serviceRunning = false
            }
            expect(false, "Start")
        } finally {
            inst.runOnMainSync {
                projection.setBoolean(null, false)
                tab.close()
                pending.cancel()
                owner.set(null, null)
                ProjectionVideo.setActive(false)
                testMode.setBoolean(null, true)
                HubRuntime.serviceRunning = false
                HubRuntime.localRouteUrl = null
                HubRuntime.localRouteStatus = ""
                access.setReady(false)
                access.forgetAll()
                activity.finish()
            }
        }
    }
}
