// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Context
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class CarHotspotPreferenceTest {
    private val car = "02:00:00:00:00:33"
    private val other = "02:00:00:00:00:44"

    private fun isolated(test: (Context, SharedPreferences) -> Unit) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName == "com.teslahub.app.test")
        check(!HubRuntime.serviceRunning && NetworkControl.launcherOwner == null)
        val store = ctx.getSharedPreferences("teslahub_settings", Context.MODE_PRIVATE)
        val keys = listOf(
            "car_address", "companion_car", "automation_enabled", "autoTeslaAndroidAutoEnabled",
            "ram_hotspot_car", "stop_until_disconnect_TESLA", "stop_on_disconnect",
            "android_auto_enabled", "hotspot_enabled", "autoHotspotEnabled",
            "hotspot_accessibility_approved", "automatic_hotspot_owned",
            "headunit_assistance_approved", "manage_headunit_server"
        )
        val before = store.all
        val reset = store.edit()
        keys.forEach { reset.remove(it) }
        reset.apply()
        // Reuse this instance after restoration so legacy keys aren't migrated a second time.
        val publisher = HubPreferences(ctx)
        try {
            test(ctx, store)
            assertNull(NetworkControl.launcherOwner)
            assertFalse(HubRuntime.serviceRunning)
        } finally {
            val restore = store.edit()
            for (key in keys) {
                when (val old = before[key]) {
                    null -> restore.remove(key)
                    is String -> restore.putString(key, old)
                    is Boolean -> restore.putBoolean(key, old)
                    else -> error("Unexpected preference type for $key")
                }
            }
            restore.apply()
            publisher.publish()
        }
    }

    // Simulate a completed link in the test package only. No CDM, pairing, or disassociation calls.
    private fun link(ctx: Context, store: SharedPreferences): HubPreferences {
        store.edit().putString("car_address", car).apply()
        return HubPreferences(ctx).apply { setAutoStart(car) }
    }

    @Test fun newInstallAndServerAssistanceDoNotGrantHotspotAccess() = isolated { ctx, store ->
        val fresh = HubPreferences(ctx)
        assertNull(fresh.autoStartCar)
        assertFalse(fresh.carHotspotEnabled)
        assertThrows(IllegalArgumentException::class.java) { fresh.carHotspotEnabled = true }
        val linked = link(ctx, store)
        linked.headunitAssistanceApproved = true
        linked.manageHeadunitServer = true
        assertEquals(car, HubPreferences(ctx).autoStartCar)
        assertFalse(HubPreferences(ctx).carHotspotEnabled)
    }

    @Test fun migratedAutomationAndOldOwnershipDoNotAuthorizeTheHotspot() = isolated { ctx, store ->
        store.edit().putBoolean("hotspot_enabled", true).putBoolean("android_auto_enabled", true)
            .putBoolean("hotspot_accessibility_approved", true)
            .putBoolean("automatic_hotspot_owned", true).apply()
        val linked = link(ctx, store)
        assertFalse(store.contains("hotspot_enabled"))
        assertTrue(linked.autoHotspotEnabled)
        assertFalse(HubPreferences(ctx).carHotspotEnabled)
    }

    @Test fun carSpecificOptInAndOptOutSurviveReloadWithoutChangingAutoStart() = isolated { ctx, store ->
        val linked = link(ctx, store)
        linked.carHotspotEnabled = true
        val reloaded = HubPreferences(ctx)
        assertTrue(reloaded.carHotspotEnabled)
        assertFalse(reloaded.headunitAssistanceApproved)
        reloaded.carHotspotEnabled = false
        assertFalse(HubPreferences(ctx).carHotspotEnabled)
        assertEquals(car, HubPreferences(ctx).autoStartCar)
    }

    @Test fun disablingAutoStartRevokesConsentEvenAfterRelinkingTheSameCar() = isolated { ctx, store ->
        val linked = link(ctx, store)
        linked.carHotspotEnabled = true
        linked.setAutoStart(null)
        assertNull(HubPreferences(ctx).autoStartCar)
        assertFalse(HubPreferences(ctx).carHotspotEnabled)
        assertEquals(car, linked.carAddress)
        linked.setAutoStart(car)
        assertFalse(HubPreferences(ctx).carHotspotEnabled)
    }

    @Test fun aStaleApprovalDoesNotApplyToADifferentCar() = isolated { ctx, store ->
        link(ctx, store).carHotspotEnabled = true
        store.edit().putString("car_address", other).apply()
        assertNull(HubPreferences(ctx).autoStartCar)
        assertFalse(HubPreferences(ctx).carHotspotEnabled)
        HubPreferences(ctx).setAutoStart(other)
        assertEquals(other, HubPreferences(ctx).autoStartCar)
        assertFalse(HubPreferences(ctx).carHotspotEnabled)
    }
}
