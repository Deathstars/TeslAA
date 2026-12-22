// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import com.teslahub.app.HotspotRow.Node
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HotspotRowTest {
    private val root = Node(-1, null, null, false, false, true)
    private fun text(parent: Int, label: String? = null, clickable: Boolean = false) =
        Node(parent, label, null, false, clickable, true)
    private fun toggle(parent: Int, label: String? = null, description: String? = null) =
        Node(parent, label, description, true, true, true)
    private fun find(vararg nodes: Node) = HotspotRow.find(listOf(root, *nodes))

    @Test fun acceptsExactSwitchNamesInEitherField() {
        for (title in listOf("Mobile Hotspot", "Personal hotspot", "Use Wi-Fi hotspot",
            "Portable Wi-Fi hotspot", "נקודה חמה ניידת", "נקודה חמה אישית", "נקודת גישה ניידת",
            "נקודת גישה אישית", "שימוש בנקודת Wi-Fi לשיתוף אינטרנט")) {
            assertEquals(title, 1, find(toggle(0, title)))
            assertEquals(title, 1, find(toggle(0, "Off", title)))
        }
        assertEquals(1, find(toggle(0, "  USE\u00a0Wi\u2011Fi    hotspot ")))
        assertEquals(1, find(toggle(0, "שימוש בנקודה לשיתוף אינטרנט ב-\u200fWi\u2011Fi\u200e")))
    }

    @Test fun separatesTetheringRowsAndReturnsTheCheckableIndex() {
        assertEquals(6, find(
            text(0, "Mobile Hotspot and Tethering"),
            text(0), text(2, "Bluetooth tethering"), toggle(2),
            text(0), toggle(5, "On"), text(5, "Mobile Hotspot"),
            text(0), text(8, "USB tethering"), toggle(8)
        ))
        assertEquals(5, find(
            text(0), text(1), text(2, "Personal hotspot"), text(1), toggle(4),
            toggle(0, "Auto hotspot")
        ))
        assertEquals(3, find(text(0), text(1, "נקודה חמה ניידת"), toggle(1, "כבויה")))
    }

    @Test fun onlyTheImmediateBoundedRowCanBeAClickFallback() {
        val inert = toggle(1).copy(clickable = false)
        assertEquals(3, find(text(0, clickable = true), text(1, "Wi-Fi hotspot"), inert))
        assertEquals(2, find(text(0, "Mobile Hotspot", clickable = true), inert))
        assertNull(find(text(0), text(1, "Mobile Hotspot"), inert))
        assertNull(find(text(0, clickable = true), text(1), inert.copy(parent = 2, label = "Personal hotspot")))
        assertNull(find(text(0, clickable = true), text(1, "Wi-Fi hotspot"), inert, toggle(1)))
    }

    @Test fun ignoresSimilarButDifferentPreferences() {
        for (other in listOf("Auto Hotspot", "Mobile hotspot timeout", "Wi-Fi", "Hotspot & tethering",
            "Hotspot password", "USB tethering", "Bluetooth tethering", "Turn off hotspot automatically",
            "נקודה חמה אוטומטית", "נקודה חמה ניידת וקישור", "נקודת גישה אישית אוטומטית")) {
            assertNull(other, find(toggle(0, other)))
            assertNull(other, find(text(0), text(1, "Personal hotspot"), toggle(1, other)))
            assertNull(other, find(toggle(0, "Mobile Hotspot", other)))
        }
    }

    @Test fun neverBorrowsThePageHeadingOrAnotherPreferencesTitle() {
        assertNull(find(text(0, "Wi-Fi hotspot"), toggle(0, "On")))
        assertNull(find(text(0, "Mobile Hotspot"), text(0), toggle(2)))
        assertNull(find(text(0), text(1, "Personal hotspot"), text(1), toggle(3)))
        assertNull(find(text(0), text(1, "Personal hotspot"), text(1, "Timeout"), toggle(1)))
        assertNull(find(text(0), text(1, "Personal hotspot", clickable = true), toggle(1)))
        assertNull(find(text(0), text(1, "Wi-Fi hotspot"), text(1), text(3), toggle(4)))
    }

    @Test fun declinesAmbiguousDisabledAndDialogControls() {
        assertNull(find(toggle(0, "Personal hotspot"), toggle(0, "Mobile Hotspot")))
        assertNull(find(text(0), text(1, "Mobile Hotspot"), toggle(1), toggle(1)))
        assertNull(find(text(0), text(1, "Mobile Hotspot"), text(1, "Mobile Hotspot"), toggle(1)))
        assertNull(find(toggle(0, "Use Wi-Fi hotspot").copy(enabled = false)))
        assertNull(find(text(0).copy(enabled = false), toggle(1, "Mobile Hotspot")))
        assertNull(find(toggle(0, "Mobile Hotspot"), text(0, "Cancel", clickable = true)))
        assertNull(find(text(0), text(1, "נקודה חמה ניידת"), toggle(1), text(0, "אישור", true)))
        assertNull(find(text(0, "Turn on mobile hotspot?"), toggle(0, "Don't ask again")))
    }

    @Test fun invalidTreesFailClosed() {
        assertNull(HotspotRow.find(emptyList()))
        assertNull(find(toggle(-1, "Personal hotspot")))
        assertNull(find(toggle(1, "Personal hotspot")))
        assertNull(find(toggle(10, "Personal hotspot")))
    }
}
