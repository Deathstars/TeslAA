// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test

class HotspotTripTest {
    private val trip = HotspotTrip("Tesla")
    private val wifi = setOf("ap0")

    private fun start() {
        trip.tethered(emptySet())
        assertEquals(true, trip.requested)
        trip.accepted(true)
        assertNull(trip.requested)
    }

    @Test fun confirmedActivationCanStopOnce() {
        start()
        trip.tethered(wifi)
        assertNull(trip.requested)
        trip.end()
        assertEquals(false, trip.requested)
        trip.accepted(false)
        trip.tethered(wifi)
        assertNull(trip.requested)
        trip.tethered(emptySet())
        assertTrue(trip.finished)
    }

    @Test fun preExistingHotspotAndLaterManualChangesStayManual() {
        trip.tethered(wifi)
        trip.tethered(emptySet())
        assertNull(trip.requested)
        trip.tethered(wifi)
        trip.end()
        assertTrue(trip.finished)
        assertNull(trip.requested)
    }

    @Test fun aClickAloneDoesNotGrantOwnership() {
        start()
        trip.end()
        assertNull(trip.requested)
        trip.tethered(emptySet())
        assertNull(trip.requested)
        trip.tethered(wifi)
        assertEquals(false, trip.requested)
    }

    @Test fun neverStopUserRestartOrReplacement() {
        for (other in listOf(emptySet(), setOf("wlan3"), wifi + "ap1", null)) {
            val t = HotspotTrip("car")
            t.tethered(emptySet())
            t.accepted(true)
            t.tethered(wifi)
            t.tethered(other)
            t.tethered(wifi)
            t.end()
            assertNull(t.requested)
            assertTrue(t.finished)
        }
    }

    @Test fun neverStartOnUnknownOrAfterLeaving() {
        assertNull(trip.requested)
        trip.tethered(null)
        assertNull(trip.requested)
        trip.connected = false
        trip.tethered(emptySet())
        assertNull(trip.requested)
        trip.end()
        trip.tethered(emptySet())
        assertNull(trip.requested)
    }

    @Test fun externalStartWhileWaitingForUnlockDoesNotGrantOwnership() {
        trip.tethered(emptySet())
        trip.tethered(wifi)
        assertNull(trip.requested)
        trip.end()
        assertNull(trip.requested)
    }

    @Test fun lossOfBluetoothDuringSetupPausesUntilVerified() {
        trip.tethered(emptySet())
        trip.connected = false
        assertNull(trip.requested)
        trip.reconnect()
        assertEquals(true, trip.requested)
    }

    @Test fun cancellationAndLateNetworkEventsDoNotRearm() {
        start()
        trip.relinquish()
        trip.tethered(wifi)
        trip.end()
        assertNull(trip.requested)
    }

    @Test fun shortDisconnectDoesNotStopAndReconnectionCancelsDelayedShutdown() {
        start()
        trip.tethered(wifi)
        trip.connected = false
        assertNull(trip.requested)
        trip.end()
        assertEquals(false, trip.requested)
        trip.reconnect()
        assertNull(trip.requested)
        trip.end()
        assertEquals(false, trip.requested)
    }
}
