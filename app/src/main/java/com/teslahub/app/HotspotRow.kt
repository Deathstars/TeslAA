// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

/** Match one switch in a visible, parent-first Settings tree. Never infer a switch from the page title. */
internal object HotspotRow {
    data class Node(
        val parent: Int, val label: String?, val description: String?,
        val toggle: Boolean, val clickable: Boolean, val enabled: Boolean
    )

    private val titles = setOf(
        "mobile hotspot", "personal hotspot", "wi-fi hotspot", "wifi hotspot",
        "portable hotspot", "portable wi-fi hotspot", "portable wifi hotspot",
        "use wi-fi hotspot", "use wifi hotspot", "use mobile hotspot", "use personal hotspot",
        "נקודה חמה ניידת", "נקודה חמה אישית", "נקודת גישה ניידת", "נקודת גישה אישית",
        "נקודה חמה ב-wi-fi", "נקודת גישה ב-wi-fi", "נקודת wi-fi לשיתוף אינטרנט",
        "נקודה לשיתוף אינטרנט", "שימוש בנקודה לשיתוף אינטרנט",
        "נקודה לשיתוף אינטרנט ב-wi-fi", "שימוש בנקודה לשיתוף אינטרנט ב-wi-fi",
        "שימוש בנקודת wi-fi לשיתוף אינטרנט", "שימוש בנקודה חמה ב-wi-fi",
        "שימוש בנקודת גישה ב-wi-fi", "שימוש בנקודה חמה ניידת", "שימוש בנקודת גישה אישית"
    )
    private val states = setOf("", "on", "off", "מופעל", "מופעלת", "כבוי", "כבויה", "מושבת", "מושבתת",
        "פעיל", "פעילה", "לא פעיל", "לא פעילה")
    private val dialogActions = setOf(
        "ok", "cancel", "allow", "deny", "turn on", "turn off", "yes", "no", "not now",
        "אישור", "ביטול", "כן", "לא", "הפעלה", "כיבוי", "לא עכשיו"
    )
    private val directions = Regex("[\u061c\u200e\u200f\u202a-\u202e\u2066-\u2069]")
    private val spacing = Regex("[\\s\\p{Zs}]+")

    private fun clean(value: String) = value.replace(directions, "").replace(spacing, " ").trim()
        .replace('\u2010', '-').replace('\u2011', '-').lowercase()

    /** Return the checkable node. Only its immediate clickable row may stand in for a non-clickable switch. */
    fun find(nodes: List<Node>): Int? {
        if (nodes.firstOrNull()?.parent != -1) return null
        val children = Array(nodes.size) { mutableListOf<Int>() }
        val enabled = BooleanArray(nodes.size)
        enabled[0] = nodes[0].enabled
        for (i in 1 until nodes.size) {
            val parent = nodes[i].parent
            if (parent !in 0 until i) return null
            children[parent].add(i)
            enabled[i] = enabled[parent] && nodes[i].enabled
        }
        val labels = nodes.map { node ->
            listOfNotNull(node.label, node.description).map(::clean).distinct().filterNot { it in states }
        }
        if (nodes.indices.any { i -> nodes[i].clickable && !nodes[i].toggle &&
                labels[i].any { it in dialogActions } }) return null

        // A preference row can wrap the text and switch separately. Never cross into
        // another actionable row, borrow a second label, or climb to the window root.
        fun rowMatches(row: Int, target: Int): Boolean {
            if (row <= 0 || nodes[row].toggle || children[row].size !in 1..4) return false
            val parts = mutableListOf(row)
            for (child in children[row]) {
                parts.add(child)
                if (children[child].size > 3) return false
                for (nested in children[child]) {
                    if (children[nested].isNotEmpty()) return false
                    parts.add(nested)
                }
            }
            if (parts.size > 8 || parts.any { i ->
                    !enabled[i] || (i != target && nodes[i].toggle) ||
                        (i != target && i != row && nodes[i].clickable)
                }) return false
            val title = parts.singleOrNull { labels[it].isNotEmpty() } ?: return false
            if (!nodes[row].clickable && (title == row ||
                    (nodes[target].parent != row && nodes[title].parent == row))) return false
            return labels[title].singleOrNull() in titles
        }

        return nodes.indices.singleOrNull { i ->
            val node = nodes[i]
            val parent = node.parent
            when {
                !node.toggle || !enabled[i] -> false
                node.clickable && labels[i].singleOrNull() in titles -> true
                parent <= 0 -> false
                !node.clickable -> nodes[parent].clickable && rowMatches(parent, i)
                rowMatches(parent, i) -> true
                // One inert widget frame may sit between a switch and the preference row.
                else -> !nodes[parent].clickable && children[parent].size == 1 &&
                    rowMatches(nodes[parent].parent, i)
            }
        }
    }
}
