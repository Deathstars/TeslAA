// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class ProjectionDpiPreferenceTest {
    @Test fun resolutionAndDpiAreIndependentAndDoNotStartAnIdleSession() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName == "com.teslahub.app.test")
        val store = ctx.getSharedPreferences("teslahub_settings", Context.MODE_PRIVATE)
        val key = "tesla_projection_resolution"
        val old = store.all[key] as? Int
        val prefs = HubPreferences(ctx)
        val dpi = prefs.projectionDpi
        val phoneResolution = prefs.resolution
        try {
            store.edit().remove(key).apply()
            assertEquals(720, prefs.projectionResolution)
            assertFalse(store.contains(key))
            for (height in listOf(480, 720)) {
                prefs.projectionResolution = height
                NetworkControl.restartForDisplayChange()
                val reloaded = HubPreferences(ctx)
                assertEquals(height, reloaded.projectionResolution)
                assertEquals(dpi, reloaded.projectionDpi)
                assertEquals(phoneResolution, reloaded.resolution)
                assertNull(NetworkControl.launcherOwner)
                assertFalse(HubRuntime.serviceRunning)
            }
            store.edit().putInt(key, 1080).apply()
            assertEquals(720, prefs.projectionResolution)
        } finally {
            if (old == null) store.edit().remove(key).apply()
            else store.edit().putInt(key, old).apply()
        }
    }

    @Test fun savedValueIsLocalToProjectionAndDoesNotStartAnIdleSession() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName == "com.teslahub.app.test")
        val store = ctx.getSharedPreferences("teslahub_settings", Context.MODE_PRIVATE)
        val key = "tesla_projection_dpi"
        val old = store.all[key] as? Int
        val phoneMode = HubPreferences(ctx).dpi
        val resolution = HubPreferences(ctx).projectionResolution
        try {
            store.edit().remove(key).apply()
            val prefs = HubPreferences(ctx)
            assertEquals(140, prefs.projectionDpi)
            ProjectionDpi.choices.forEach {
                prefs.projectionDpi = it
                NetworkControl.restartForDisplayChange()
                assertEquals(it, HubPreferences(ctx).projectionDpi)
                assertEquals(phoneMode, prefs.dpi)
                assertEquals(resolution, HubPreferences(ctx).projectionResolution)
                assertNull(NetworkControl.launcherOwner)
                assertFalse(NetworkControl.waitingForClient)
                assertFalse(HubRuntime.serviceRunning)
            }
            store.edit().putInt(key, 999).apply()
            assertEquals(140, prefs.projectionDpi)
        } finally {
            if (old == null) store.edit().remove(key).apply()
            else store.edit().putInt(key, old).apply()
        }
    }
}
