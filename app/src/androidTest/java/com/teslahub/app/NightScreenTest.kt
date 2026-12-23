// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.RadioButton
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class NightScreenTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    // Optional layout snapshots of this isolated test application only.
    private fun preview(window: Window, name: String) {
        if (InstrumentationRegistry.getArguments().getString("nightPreview") != "true") return
        check(ctx.packageName == "com.teslahub.app.test")
        val view = window.decorView
        val bitmap = Bitmap.createBitmap(view.width / 2, view.height / 2, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap).apply { scale(.5f, .5f) })
        ctx.openFileOutput("night-$name.png", Context.MODE_PRIVATE).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    @Test fun pairingAndActiveStatesRetainTheBookmark() {
        check(ctx.packageName == "com.teslahub.app.test")
        val phone = inst.startActivitySync(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        inst.waitForIdleSync()
        try {
            inst.runOnMainSync {
                val root = phone.window.decorView
                val home = NightHome(phone)
                val address = phone.findViewById<TextView>(R.id.night_address)
                val code = phone.findViewById<TextView>(R.id.night_pin)
                fun checkLayout(name: String) {
                    root.measure(View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                    assertTrue(address.isShown)
                    assertEquals(LocalRoutePolicy.binding.url, address.text.toString())
                    assertTrue(address.layout.getEllipsisCount(0) == 0)
                    assertEquals("Stop", home.primary.text.toString())
                    preview(phone.window, name)
                }
                home.action(true, true, true)
                home.show("Pair your browser", "Enter this PIN once in the Tesla browser.",
                    "Model Y", "Car Bluetooth connected", "482156", false, true)
                assertTrue(code.isShown)
                checkLayout("pair")
                home.show("Android Auto active", "Browser connected",
                    "Model Y", "Car Bluetooth connected", null, true, true)
                assertFalse(code.isShown)
                checkLayout("active")
            }
        } finally {
            inst.runOnMainSync { phone.finish() }
        }
    }

    @Test fun cancelAndApplyKeepDisplayChoicesIndependent() {
        check(ctx.packageName == "com.teslahub.app.test")
        val store = ctx.getSharedPreferences("teslahub_settings", Context.MODE_PRIVATE)
        val key = "tesla_projection_resolution"
        val old = store.all[key] as? Int
        val prefs = HubPreferences(ctx)
        val initialDpi = prefs.projectionDpi
        store.edit().remove(key).apply()
        val phone = inst.startActivitySync(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val settings = MainActivity::class.java.getDeclaredField("settingsDialog").apply { isAccessible = true }
        fun open(): NightSettings {
            inst.runOnMainSync { phone.findViewById<View>(R.id.night_settings_button).performClick() }
            inst.waitForIdleSync()
            return settings.get(phone) as NightSettings
        }
        try {
            inst.waitForIdleSync()
            inst.runOnMainSync {
                assertEquals("Start", phone.findViewById<Button>(R.id.night_primary).text.toString())
                assertFalse(phone.findViewById<View>(R.id.night_address).isShown)
                preview(phone.window, "home")
            }
            val first = open()
            inst.runOnMainSync {
                val window = requireNotNull(first.window)
                assertTrue(window.findViewById<RadioButton>(R.id.night_high).isChecked)
                preview(window, "settings")
                window.findViewById<View>(R.id.night_low).performClick()
                assertEquals(720, prefs.projectionResolution)
                assertEquals("Set", window.findViewById<Button>(R.id.night_done).text.toString())
                window.findViewById<View>(R.id.night_back).performClick()
            }
            inst.waitForIdleSync()
            assertFalse(store.contains(key))
            val second = open()
            inst.runOnMainSync {
                val window = requireNotNull(second.window)
                window.findViewById<View>(R.id.night_low).performClick()
                window.findViewById<Button>(R.id.night_done).performClick()
            }
            inst.waitForIdleSync()
            val third = open()
            inst.runOnMainSync {
                val window = requireNotNull(third.window)
                assertTrue(window.findViewById<RadioButton>(R.id.night_low).isChecked)
                assertTrue(window.findViewById<TextView>(R.id.night_dpi).text.contains("$initialDpi DPI"))
                window.findViewById<Button>(R.id.night_done).performClick()
            }
            assertEquals(480, HubPreferences(ctx).projectionResolution)
            assertEquals(initialDpi, prefs.projectionDpi)
            assertFalse(HubRuntime.serviceRunning)
        } finally {
            inst.runOnMainSync { phone.finish() }
            if (old == null) store.edit().remove(key).apply() else store.edit().putInt(key, old).apply()
        }
    }
}
