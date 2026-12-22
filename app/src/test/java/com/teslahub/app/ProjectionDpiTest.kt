// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectionDpiTest {
    @Test fun pickerShowsSizesInOrderWithTheirSavedDpiValues() {
        assertEquals(listOf(140, 160, 180, 200, 220, 240), ProjectionDpi.choices)
        assertEquals(listOf(
            "140 DPI · Smallest", "160 DPI · Small", "180 DPI · Medium",
            "200 DPI · Large", "220 DPI · Larger", "240 DPI · Largest"
        ), ProjectionDpi.choices.map(ProjectionDpi::label))
    }

    @Test fun smallestIsTheOnlyDefaultAndExplicitChoicesSurvive() {
        assertEquals(140, ProjectionDpi.DEFAULT)
        assertEquals("140 DPI · Smallest (default)", ProjectionDpi.choices
            .map(ProjectionDpi::pickerLabel).single { it.endsWith("(default)") })
        assertEquals(140, ProjectionDpi.validated(0))
        ProjectionDpi.choices.forEach { assertEquals(it, ProjectionDpi.validated(it)) }
    }
}
