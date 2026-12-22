// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

/** The saved value is the height of a native Android Auto video profile. */
object ProjectionResolution {
    const val DEFAULT = 720
    val choices = listOf(480, 720)

    fun validated(value: Int) = value.takeIf { it in choices } ?: DEFAULT
    fun width(value: Int) = if (validated(value) == 720) 1280 else 800
    fun label(value: Int) = "${value}p · ${width(value)} × $value"
    fun pickerLabel(value: Int) = if (value == DEFAULT) "${label(value)} (default)" else label(value)

    // Compact side padding and the optional media card are defined only for 720p.
    internal fun sideMargin(value: Int, requested: Int) = if (value == 720) requested else 0
}
