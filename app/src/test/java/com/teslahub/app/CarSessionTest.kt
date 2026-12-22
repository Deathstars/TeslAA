// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import com.teslahub.app.ConnectionSession.Observation.*
import org.junit.Assert.*
import org.junit.Test

class CarSessionTest {
    private val car = "car"
    private val other = listOf("speaker", "earbuds")

    @Test fun selectedCarCanUseEitherProfileAndOtherDevicesDoNotCount() {
        assertEquals(CONNECTED, CarSession.match(car, listOf(car), null))
        assertEquals(CONNECTED, CarSession.match(car, other, listOf(car)))
        assertEquals(DISCONNECTED, CarSession.match(car, other, other))
        assertEquals(UNKNOWN, CarSession.match(car, null, other))
        assertEquals(UNKNOWN, CarSession.match(car, emptyList(), null))
    }

    @Test fun closingBrowserOrLosingHotspotNeverEndsAConnectedDrive() {
        val session = CarSession()
        for (now in listOf(0L, 30_000L, 65_000L, 7_300_000L)) {
            assertFalse(session.shouldStop(CONNECTED, now))
            assertNull(session.remaining(now))
        }
    }

    @Test fun confirmedAbsenceStopsOnceEvenIfNoBrowserOpened() {
        val session = CarSession()
        assertFalse(session.shouldStop(DISCONNECTED, 500))
        assertEquals(30, session.remaining(500))
        assertFalse(session.shouldStop(DISCONNECTED, 30_499))
        assertTrue(session.shouldStop(DISCONNECTED, 30_500))
        assertFalse(session.shouldStop(DISCONNECTED, 33_000))
    }

    @Test fun reconnectOrUnknownAtDeadlineRequiresFreshConfirmation() {
        for (next in listOf(CONNECTED, UNKNOWN)) {
            val session = CarSession()
            assertFalse(session.shouldStop(CONNECTED, 0))
            assertFalse(session.shouldStop(DISCONNECTED, 1000))
            assertFalse(session.shouldStop(next, 31_000))
            assertNull(session.remaining(31_000))
            assertFalse(session.shouldStop(DISCONNECTED, 32_000))
            assertFalse(session.shouldStop(DISCONNECTED, 61_999))
            assertTrue(session.shouldStop(DISCONNECTED, 62_000))
        }
    }
}
