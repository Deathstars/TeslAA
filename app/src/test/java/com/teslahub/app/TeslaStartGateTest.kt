// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test
import com.teslahub.app.TeslaStartGate.Restart

class TeslaStartGateTest {
    @Test fun initialHealthChecksAndLongWaitNeverConsumeThePhoneStart() {
        val gate = TeslaStartGate()
        assertFalse(gate.takeClient())
        gate.arm()
        for (time in listOf(1L, 31_000L, 3_600_000L)) {
            assertEquals(Restart.NONE, gate.consumeRestart(time, false))
            assertTrue(gate.waitingForClient)
        }
        assertTrue(gate.takeClient())
        assertFalse(gate.takeClient())
        assertFalse(gate.waitingForClient)
    }

    @Test fun stopBeforeBrowserCancelsTheStart() {
        val gate = TeslaStartGate()
        gate.arm()
        gate.cancel()
        assertFalse(gate.takeClient())
        gate.arm()
        assertTrue(gate.takeClient())
    }

    @Test fun dpiRestartWaitsForUnbindAndOnlyConsumesOneHealthyCheck() {
        val gate = TeslaStartGate()
        gate.requestRestart(10)
        assertFalse(gate.takeClient())
        assertEquals(Restart.NONE, gate.consumeRestart(11, receiverActive = true))
        assertTrue(gate.restarting)
        assertEquals(Restart.READY, gate.consumeRestart(100, receiverActive = false))
        assertFalse(gate.restarting)
        assertEquals(Restart.NONE, gate.consumeRestart(101, false))
    }

    @Test fun stopTimeoutOrNewDriveInvalidatesDpiRestart() {
        val gate = TeslaStartGate()
        gate.requestRestart(10)
        gate.cancel()
        assertEquals(Restart.NONE, gate.consumeRestart(12, false))
        gate.requestRestart(13)
        assertEquals(Restart.EXPIRED, gate.consumeRestart(30_013, receiverActive = true))
        assertEquals(Restart.NONE, gate.consumeRestart(30_014, false))
        gate.requestRestart(40_000)
        gate.arm()
        assertEquals(Restart.NONE, gate.consumeRestart(40_002, false))
        assertTrue(gate.waitingForClient)
    }
}
