// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.view.accessibility.AccessibilityNodeInfo

/** Stateless inspection shared with the isolated emulator test. Never cache a Settings tree. */
internal object HotspotPanel {
    class Control(val toggle: AccessibilityNodeInfo, private val button: AccessibilityNodeInfo,
                  private val target: String, private val expected: HotspotRow.Node) {
        fun refresh(): Boolean {
            // Refresh both handles so that recycled rows or a changed switch cannot cause a blind toggle.
            if (!toggle.refresh() || !button.refresh() || !toggle.isCheckable || !toggle.isEnabled ||
                !toggle.isVisibleToUser || !button.isVisibleToUser || !button.isClickable || !button.isEnabled ||
                toggle.packageName?.toString() != target || button.packageName?.toString() != target ||
                toggle.text?.toString() != expected.label || toggle.contentDescription?.toString() != expected.description) return false
            return true
        }
        @Suppress("DEPRECATION")
        fun click(on: Boolean) = refresh() && toggle.isChecked != on &&
            button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun find(root: AccessibilityNodeInfo, target: String, window: Int): Control? {
        val nodes = mutableListOf<HotspotRow.Node>()
        val actual = mutableListOf<AccessibilityNodeInfo>()
        // Android's switch bar wraps its one labeled row inside two inert layouts.
        // Flatten only that single-child chain. Never cross a sibling or another control.
        fun collect(node: AccessibilityNodeInfo, parent: Int, wraps: Int = 0): Boolean {
            if (node.packageName?.toString() != target || node.windowId != window ||
                node.className?.toString()?.contains("Dialog", ignoreCase = true) == true) return false
            if (!node.isVisibleToUser) return true
            if (actual.size >= 250 || node.childCount > 100) return false
            if (parent > 0 && wraps < 2 && actual[parent].isClickable && actual[parent].childCount == 1 &&
                node.childCount in 1..2 && node.className?.toString() == "android.widget.LinearLayout" &&
                node.isEnabled && !node.isClickable && !node.isCheckable && !node.isScrollable &&
                node.text.isNullOrBlank() && node.contentDescription.isNullOrBlank()) {
                for (i in 0 until node.childCount) {
                    if (!collect(node.getChild(i) ?: return false, parent,
                            if (node.childCount == 1) wraps + 1 else 2)) return false
                }
                return true
            }
            val index = actual.size
            actual.add(node)
            val switch = node.isCheckable && node.className?.toString()?.contains("Switch") == true
            nodes.add(HotspotRow.Node(parent,
                if (node.isPassword) null else node.text?.toString(),
                if (node.isPassword) null else node.contentDescription?.toString(),
                switch, node.isClickable, node.isEnabled))
            for (i in 0 until node.childCount) {
                if (!collect(node.getChild(i) ?: return false, index)) return false
            }
            return true
        }
        if (!collect(root, -1)) return null
        val i = HotspotRow.find(nodes) ?: return null
        val toggle = actual[i]
        val button = if (toggle.isClickable) toggle else actual[nodes[i].parent]
        return Control(toggle, button, target, nodes[i])
    }
}
