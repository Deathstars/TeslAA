// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AutoStopSettingTest {
    @Test fun legacyManualStopIsHonoredUntilTheUserChoosesOtherwise() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName == "com.teslahub.app.test")
        val settings = ctx.getSharedPreferences("teslahub_settings", Context.MODE_PRIVATE)
        val oldUi = ctx.getSharedPreferences("ram_ui", Context.MODE_PRIVATE)
        val original = settings.all["stop_on_disconnect"] as? Boolean
        val oldManual = oldUi.all["manualStop"] as? Boolean
        try {
            settings.edit().remove("stop_on_disconnect").apply()
            oldUi.edit().remove("manualStop").apply()
            assertTrue(HubPreferences(ctx).stopOnDisconnect)
            oldUi.edit().putBoolean("manualStop", true).apply()
            assertFalse(HubPreferences(ctx).stopOnDisconnect)
            HubPreferences(ctx).stopOnDisconnect = true
            assertTrue(HubPreferences(ctx).stopOnDisconnect)
        } finally {
            if (original == null) settings.edit().remove("stop_on_disconnect").apply()
            else settings.edit().putBoolean("stop_on_disconnect", original).apply()
            if (oldManual == null) oldUi.edit().remove("manualStop").apply()
            else oldUi.edit().putBoolean("manualStop", oldManual).apply()
            HubPreferences(ctx).publish()
        }
    }

    // Run on the isolated emulator with Bluetooth enabled and no matching car.
    @Test fun changingTheSettingCancelsAndRestartsTheLiveCountdown() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("simulateCar") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        check(ctx.packageName == "com.teslahub.app.test" && !HubRuntime.serviceRunning)
        check(CarBluetoothMonitor.permitted(ctx))
        val prefs = HubPreferences(ctx)
        val old = prefs.stopOnDisconnect
        val car = "02:00:00:00:00:33"
        val phone = inst.startActivitySync(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fun awaitState(timeout: Long = 12_000, condition: () -> Boolean) {
            val limit = SystemClock.elapsedRealtime() + timeout
            while (!condition()) {
                if (SystemClock.elapsedRealtime() >= limit) fail("Timed out. ${HubRuntime.bluetoothStatus}")
                SystemClock.sleep(120)
            }
        }
        try {
            inst.runOnMainSync {
                prefs.selectCar(car, "Test Tesla")
                phone.setAutoStop(true)
                assertNull(NetworkControl.startTeslaMode(phone, automatic = false))
            }
            awaitState { HubRuntime.shutdownRemainingSeconds != null }
            inst.runOnMainSync {
                ProjectionVideo.setActive(true)
                phone.setAutoStop(false)
                assertNull(HubRuntime.shutdownRemainingSeconds)
                assertFalse(HubPreferences(ctx).stopOnDisconnect)
                assertEquals(car, HubPreferences(ctx).carAddress)
            }
            SystemClock.sleep(33_000)
            assertTrue(HubRuntime.serviceRunning && ProjectionVideo.receiverReady)
            assertNull(HubRuntime.shutdownRemainingSeconds)
            assertTrue(HubRuntime.bluetoothStatus.contains("Auto-stop off"))
            val enabledAt = SystemClock.elapsedRealtime()
            inst.runOnMainSync { phone.setAutoStop(true) }
            awaitState { HubRuntime.shutdownRemainingSeconds != null }
            assertTrue(checkNotNull(HubRuntime.shutdownRemainingSeconds) >= 28)
            awaitState(37_000) { !HubRuntime.serviceRunning }
            assertTrue(SystemClock.elapsedRealtime() - enabledAt >= 30_000)
            assertFalse(ProjectionVideo.receiverReady)
            inst.runOnMainSync {
                phone.setAutoStop(false)
                assertNull(NetworkControl.startTeslaMode(phone, automatic = false))
            }
            awaitState { HubRuntime.serviceRunning && HubRuntime.bluetoothStatus.contains("Auto-stop off") }
            assertNull(HubRuntime.shutdownRemainingSeconds)
            inst.runOnMainSync { NetworkControl.stopFromPhone(ctx) }
            awaitState { !HubRuntime.serviceRunning }
            assertFalse(NetworkControl.waitingForClient)
            assertFalse(HubPreferences(ctx).stopOnDisconnect)
            assertEquals(car, HubPreferences(ctx).carAddress)
        } finally {
            inst.runOnMainSync {
                if (NetworkControl.launcherOwner != null) NetworkControl.stopTeslaMode(ctx)
                prefs.clearCar()
                prefs.stopOnDisconnect = old
                phone.finish()
            }
        }
    }
}
