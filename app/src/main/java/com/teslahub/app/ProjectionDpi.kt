// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

/** Shared by the phone controls and the separate projection process. */
object ProjectionDpi {
    const val DEFAULT = 140
    private val sizes = mapOf(
        140 to "Smallest",
        160 to "Small",
        180 to "Medium",
        200 to "Large",
        220 to "Larger",
        240 to "Largest"
    )
    val choices = sizes.keys.toList()
    fun sizeName(dpi: Int) = sizes.getValue(dpi)
    fun label(dpi: Int) = "$dpi DPI · ${sizeName(dpi)}"
    fun pickerLabel(dpi: Int) = if (dpi == DEFAULT) "${label(dpi)} (default)" else label(dpi)
    fun validated(dpi: Int) = dpi.takeIf { it in choices } ?: DEFAULT
}
