// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import com.teslahub.app.BatteryOptimization.*
import org.junit.Assert.*
import org.junit.Test

class BatteryOptimizationTest {
    @Test fun explicitRestrictionTakesPrecedence() {
        for (exempt in listOf(true, false, null))
            assertEquals(RESTRICTED, BatteryOptimization.classify(true, exempt))
    }

    @Test fun onlyAnExemptionIsReportedAsUnrestricted() {
        assertEquals(OPTIMIZED, BatteryOptimization.classify(false, false))
        assertEquals(UNRESTRICTED, BatteryOptimization.classify(false, true))
    }

    @Test fun incompleteReadingsAreUnknown() {
        for (exempt in listOf(true, false, null))
            assertEquals(UNKNOWN, BatteryOptimization.classify(null, exempt))
        assertEquals(UNKNOWN, BatteryOptimization.classify(false, null))
    }

    @Test fun recommendationIsOptionalAndOncePerInstall() {
        for (state in BatteryOptimization.entries) {
            assertFalse(state.recommendOnce(autoStart = false, shown = false))
            assertFalse(state.recommendOnce(autoStart = true, shown = true))
            assertEquals(state == OPTIMIZED || state == RESTRICTED,
                state.recommendOnce(autoStart = true, shown = false))
        }
    }
}
