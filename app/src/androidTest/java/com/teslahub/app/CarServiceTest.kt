// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt in on an isolated Android emulator with Bluetooth enabled and no hotspot.
 * Uses the real foreground service and clock. Substitute one media profile in memory.
 */
class CarServiceTest {
    @Test fun closingTabKeepsServiceUntilTheSelectedCarDisconnects() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("simulateCar") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        check(ctx.packageName == "com.teslahub.app.test" && !HubRuntime.serviceRunning)
        check(CarBluetoothMonitor.permitted(ctx))
        val activity = inst.startActivitySync(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val address = "02:00:00:00:00:33"
        val device = ctx.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(address)
        val prefs = HubPreferences(ctx)
        val profile = object : BluetoothProfile {
            override fun getConnectedDevices() = mutableListOf(device)
            override fun getConnectionState(target: BluetoothDevice) =
                if (target == device) BluetoothProfile.STATE_CONNECTED else BluetoothProfile.STATE_DISCONNECTED
            override fun getDevicesMatchingConnectionStates(states: IntArray) = mutableListOf(device)
        }
        val live = HubService::class.java.getDeclaredField("live").apply { isAccessible = true }
        val monitorField = HubService::class.java.getDeclaredField("carMonitor").apply { isAccessible = true }
        val profileField = CarBluetoothMonitor::class.java.getDeclaredField("profiles").apply { isAccessible = true }
        val viewer = ProjectionVideo::class.java.getDeclaredField("viewer").apply { isAccessible = true }
        val tab = ProjectionVideo.Viewer(54, ProjectionWebSocket.Mode.LEGACY, 0, false) {}
        fun awaitState(name: String, timeout: Long = 12_000, check: () -> Boolean) {
            val end = SystemClock.elapsedRealtime() + timeout
            while (!check()) {
                if (SystemClock.elapsedRealtime() >= end) fail("Timed out at $name. ${HubRuntime.bluetoothStatus}")
                SystemClock.sleep(150)
            }
        }
        try {
            inst.runOnMainSync {
                prefs.selectCar(address, "Simulated car")
                assertNull(NetworkControl.startTeslaMode(activity, automatic = false))
            }
            awaitState("real Bluetooth profiles ready") { HubRuntime.shutdownRemainingSeconds != null }
            val monitor = monitorField.get(live.get(null))
            @Suppress("UNCHECKED_CAST")
            val profiles = profileField.get(monitor) as MutableMap<Int, BluetoothProfile>
            val media = checkNotNull(profiles.put(BluetoothProfile.A2DP, profile))
            try {
                awaitState("connected") { HubRuntime.carConnected && HubRuntime.shutdownRemainingSeconds == null }
                // No hotspot on the emulator. Supply the successful health-check event
                // while keeping the normal Start, foreground service and car monitor.
                inst.runOnMainSync {
                    NetworkControl.addressReady(ctx)
                    NetworkControl.restartForDisplayChange()
                    assertTrue(NetworkControl.waitingForClient)
                    assertFalse(AndroidAutoController.teslaActive())
                }
                SystemClock.sleep(32_000)
                inst.runOnMainSync {
                    val access = ProjectionVideo.access
                    HubRuntime.localRouteUrl = "http://169.254.77.1:8765/"
                    NetworkControl.addressReady(ctx)
                    NetworkControl.clientReady(ctx, access.generation)
                    assertTrue(NetworkControl.waitingForClient)
                    assertFalse(AndroidAutoController.teslaActive())
                    assertFalse(ProjectionVideo.receiverReady)
                    assertEquals(ProjectionAccess.Result.NeedsPin, access.open(null, "car", null))
                    assertTrue(access.open(null, "car", access.pairingCode()) is ProjectionAccess.Result.Opened)
                    NetworkControl.clientReady(ctx, access.generation - 1)
                    assertTrue(NetworkControl.waitingForClient)
                    // Stand in for the unavailable receiver process only at handoff.
                    val preparing = AndroidAutoController::class.java.getDeclaredField("preparingTesla")
                    preparing.isAccessible = true
                    preparing.setBoolean(null, true)
                    try {
                        NetworkControl.clientReady(ctx, access.generation)
                        assertFalse(NetworkControl.waitingForClient)
                    } finally { preparing.setBoolean(null, false) }
                    ProjectionVideo.setActive(true)
                    viewer.set(null, tab)
                }
                SystemClock.sleep(2500)
                inst.runOnMainSync { tab.close() }
                SystemClock.sleep(35_000)
                assertTrue(HubRuntime.serviceRunning && HubRuntime.carConnected && !ProjectionVideo.hasViewer())
                assertTrue(ProjectionVideo.receiverReady && ProjectionVideo.access.hasOwner())
            } finally { profiles[BluetoothProfile.A2DP] = media }
            awaitState("disconnect countdown") { HubRuntime.shutdownRemainingSeconds != null }
            assertTrue(HubRuntime.serviceRunning)
            awaitState("automatic stop", 37_000) {
                HubRuntime.pingBrowser(false)
                !HubRuntime.serviceRunning
            }
            assertNull(NetworkControl.launcherOwner)
            assertFalse(NetworkControl.waitingForClient)
            assertFalse(ProjectionVideo.receiverReady)
            assertFalse(ProjectionVideo.access.hasOwner())
        } finally {
            inst.runOnMainSync {
                tab.close()
                if (HubRuntime.serviceRunning) NetworkControl.stopTeslaMode(ctx)
                ProjectionVideo.access.forgetAll()
                prefs.clearCar()
                activity.finish()
            }
        }
    }
}
