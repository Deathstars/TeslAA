// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test

class ProjectionResolutionTest {
    @Test fun nativeChoicesAndDefault() {
        assertEquals(listOf(480, 720), ProjectionResolution.choices)
        assertEquals(480, ProjectionResolution.DEFAULT)
        assertEquals(listOf("480p · 800 × 480 (default)", "720p · 1280 × 720"),
            ProjectionResolution.choices.map(ProjectionResolution::pickerLabel))
        assertEquals(720, ProjectionResolution.validated(720))
        for (bad in listOf(0, -1, 481, 1080)) {
            assertEquals(480, ProjectionResolution.validated(bad))
            assertEquals(800, ProjectionResolution.width(bad))
        }
    }

    @Test fun onlyTheLargerStreamAcceptsCompactBrowserMargins() {
        assertEquals(0, ProjectionResolution.sideMargin(480, 176))
        assertEquals(176, ProjectionResolution.sideMargin(720, 176))
        assertEquals(0, ProjectionResolution.sideMargin(0, 176))
    }
}
