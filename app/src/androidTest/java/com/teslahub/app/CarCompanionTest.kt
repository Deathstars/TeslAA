// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.companion.DevicePresenceEvent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Android 16+ isolated emulator only. Seed the test package's association via cmd companiondevice.
 * CDM sends real service callbacks. Only the selected car's audio profile is simulated in memory.
 */
class CarCompanionTest {
    @SuppressLint("MissingPermission")
    @Test fun classicConnectionStartsOncePerDrive() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("simulateCompanion") == "true" && Build.VERSION.SDK_INT >= 36)
        val id = checkNotNull(args.getString("associationId")?.toIntOrNull())
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val address = "02:00:00:00:00:33"
        check(ctx.packageName == "com.teslahub.app.test" && !HubRuntime.serviceRunning)
        check(CarBluetoothMonitor.permitted(ctx) && CarAssociation.matches(ctx, id, address))
        val adapter = ctx.getSystemService(BluetoothManager::class.java).adapter
        check(adapter.isEnabled)
        val car = adapter.getRemoteDevice(address)
        val prefs = HubPreferences(ctx)
        val oldStop = prefs.stopOnDisconnect
        val action = DriveActionGate.Action.TESLA
        val monitor = CarAutoStart::class.java.getDeclaredField("monitor").apply { isAccessible = true }
        val profiles = CarBluetoothMonitor::class.java.getDeclaredField("profiles").apply { isAccessible = true }
        var supplied: Any? = null
        fun event(type: Int) {
            val fd = inst.uiAutomation.executeShellCommand("cmd companiondevice simulate-device-event $id $type")
            val output = ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText() }
            check(output.isBlank()) { "CDM event $type failed. $output" }
        }
        fun awaitState(label: String, ready: () -> Boolean) {
            val until = SystemClock.elapsedRealtime() + 12_000
            do {
                var done = false
                inst.runOnMainSync {
                    val current = monitor.get(null)
                    if (current != null && current !== supplied) {
                        @Suppress("UNCHECKED_CAST")
                        val map = profiles.get(current) as MutableMap<Int, BluetoothProfile>
                        val proxy = map[BluetoothProfile.A2DP]
                        if (proxy != null) {
                            supplied = current
                            // Return the actual system proxy before the monitor closes it.
                            map[BluetoothProfile.A2DP] = object : BluetoothProfile {
                                override fun getConnectedDevices(): MutableList<BluetoothDevice> {
                                    map[BluetoothProfile.A2DP] = proxy
                                    return mutableListOf(car)
                                }
                                override fun getConnectionState(target: BluetoothDevice) =
                                    if (target == car) BluetoothProfile.STATE_CONNECTED else BluetoothProfile.STATE_DISCONNECTED
                                override fun getDevicesMatchingConnectionStates(states: IntArray) = mutableListOf(car)
                            }
                        }
                    }
                    done = ready()
                }
                if (done) return
                SystemClock.sleep(100)
            } while (SystemClock.elapsedRealtime() < until)
            fail("Timed out waiting for $label. ${HubRuntime.bluetoothStatus} ${HubRuntime.automationLastError}")
        }
        fun expectIdle() {
            val until = SystemClock.elapsedRealtime() + 2_500
            awaitState("idle server") {
                assertFalse(HubRuntime.serviceRunning)
                assertNull(NetworkControl.launcherOwner)
                SystemClock.elapsedRealtime() >= until
            }
        }
        fun connect() {
            event(DevicePresenceEvent.EVENT_BT_CONNECTED)
            awaitState("automatic browser server") {
                HubRuntime.serviceRunning && NetworkControl.waitingForClient
            }
            assertEquals(NetworkControl.Owner.AUTOMATIC, NetworkControl.launcherOwner)
            assertFalse(AndroidAutoController.teslaActive())
            assertFalse(ProjectionVideo.receiverReady)
        }
        try {
            inst.runOnMainSync {
                prefs.selectCar(address, "Test Tesla")
                prefs.stopOnDisconnect = false
                prefs.setAutoStart(address)
                assertNull(CarAssociation.observe(ctx, address))
            }
            assertEquals(address, HubPreferences(ctx).autoStartCar)
            assertFalse(CarAssociation.matches(ctx, id + 1, address))
            inst.runOnMainSync { CarAutoStart.connected(ctx, "02:00:00:00:00:44") }
            assertNull(monitor.get(null))
            event(DevicePresenceEvent.EVENT_BLE_APPEARED)
            expectIdle()
            event(DevicePresenceEvent.EVENT_BLE_DISAPPEARED)
            connect()
            inst.runOnMainSync { NetworkControl.stopFromPhone(ctx) }
            awaitState("manual stop") { !HubRuntime.serviceRunning && prefs.suppressed(action) }
            event(DevicePresenceEvent.EVENT_BT_CONNECTED)
            expectIdle()
            assertTrue(prefs.suppressed(action))
            event(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
            awaitState("disconnect clears manual stop") { !prefs.suppressed(action) }
            connect()
            inst.runOnMainSync {
                CarAutoStart.disable(ctx)
                assertNull(HubPreferences(ctx).autoStartCar)
                assertEquals(address, HubPreferences(ctx).carAddress)
                assertFalse(HubPreferences(ctx).stopOnDisconnect)
                assertTrue(HubRuntime.serviceRunning)
                NetworkControl.stopFromPhone(ctx)
                CarAutoStart.connected(ctx, address)
                assertNull(monitor.get(null))
            }
            expectIdle()
        } finally {
            try {
                if (CarAssociation.matches(ctx, id, address)) event(DevicePresenceEvent.EVENT_BT_DISCONNECTED)
            } finally {
                inst.runOnMainSync {
                    if (NetworkControl.launcherOwner != null || HubRuntime.serviceRunning) NetworkControl.stopTeslaMode(ctx)
                    prefs.clearCar()
                    prefs.stopOnDisconnect = oldStop
                }
            }
        }
    }
}
