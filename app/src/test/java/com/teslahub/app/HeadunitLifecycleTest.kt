package com.teslahub.app

import com.teslahub.app.HeadunitMenuTransaction.Decision.*
import org.junit.Assert.*
import org.junit.Test

class HeadunitLifecycleTest {
    @Test fun driveApprovalWaitsOnlyForOneStartAndCanBeCancelled() {
        val gate = HeadunitActionGate()
        gate.authorizeForDrive()
        assertTrue(gate.deferredStart)
        assertFalse(gate.consume(false, 100))
        assertTrue(gate.consume(true, 3_600_000))
        assertFalse(gate.consume(true, 3_600_001))
        gate.authorizeForDrive()
        gate.cancelStart()
        assertFalse(gate.consume(true, 4_000_000))
        gate.authorizeForDrive()
        gate.authorize(false, 100)
        gate.cancelStart()
        assertTrue(gate.consume(false, 101))
    }

    @Test fun staleMenuCannotCauseASecondStartOrFalseConfirmation() {
        val r = HeadunitMenuTransaction(true)
        assertEquals(CLICK_ONCE, r.observe(true, false, false))
        repeat(10) { assertEquals(WAIT, r.observe(true, false, false)) }
        assertEquals(WAIT, r.observe(false, true, false))
        assertEquals(COMPLETE, r.observe(false, true, true))
        assertTrue(r.startedByThisRequest)
    }
    @Test fun preexistingServerIsNotClaimed() {
        val r = HeadunitMenuTransaction(true)
        assertEquals(COMPLETE, r.observe(false, true, false))
        assertFalse(r.clicked); assertFalse(r.startedByThisRequest)
    }
    @Test fun stopIsConfirmedOnlyFromReopenedMenu() {
        val r = HeadunitMenuTransaction(false)
        assertEquals(CLICK_ONCE, r.observe(false, true, false))
        assertEquals(WAIT, r.observe(true, false, false))
        assertEquals(COMPLETE, r.observe(true, false, true))
    }
    @Test fun unknownOrAmbiguousMenuCannotChangeAnything() {
        val r = HeadunitMenuTransaction(true)
        assertEquals(INVALID, r.observe(false, false, false))
        assertEquals(INVALID, r.observe(true, true, false))
        assertFalse(r.clicked)
    }
    @Test fun aManualSessionAndManualStartupSurviveDisconnect() {
        assertFalse(HeadunitSessionPolicy.automaticStop(false, false, true, false, true))
        assertFalse(HeadunitSessionPolicy.automaticStop(true, false, false, false, true))
        assertTrue(HeadunitSessionPolicy.automaticStop(true, true, false, false, false))
        assertTrue(HeadunitSessionPolicy.automaticStop(false, false, true, true, true))
    }
    @Test fun gracefulReceiverShutdownMustFinishBeforeServerStops() {
        assertFalse(HeadunitSessionPolicy.serverCanStop(true, false, false))
        assertFalse(HeadunitSessionPolicy.serverCanStop(false, true, true))
        assertFalse(HeadunitSessionPolicy.serverCanStop(false, false, true))
        assertTrue(HeadunitSessionPolicy.serverCanStop(false, false, false))
    }

    @Test fun settingsActionsNeedOneFreshMatchingPhoneRequest() {
        val gate = HeadunitActionGate()
        assertFalse(gate.consume(true, 100))
        assertFalse(gate.consume(false, 100))
        gate.authorize(true, 101)
        assertFalse(gate.consume(false, 102))
        assertTrue(gate.consume(true, 102))
        assertFalse(gate.consume(true, 103))
        gate.authorize(false, 110)
        assertTrue(gate.consume(false, 119))
        assertFalse(gate.consume(false, 120))
    }

    @Test fun newerActionCancelsThePreviousOneAndRevocationClearsBoth() {
        val gate = HeadunitActionGate()
        gate.authorize(true, 100)
        gate.authorize(false, 102)
        assertFalse(gate.consume(true, 103))
        gate.clear()
        assertFalse(gate.consume(false, 104))
    }

    @Test fun settingsRequestExpiresEvenIfTheReceiverOrPhoneWasBusy() {
        val gate = HeadunitActionGate()
        gate.authorize(false, 100)
        assertTrue(gate.consume(false, 30_099))
        gate.authorize(false, 100)
        assertFalse(gate.consume(false, 30_100))
        gate.authorize(true, 100)
        assertFalse(gate.consume(true, 99))
    }

    @Test fun settingsScreenNeedsTwoDifferentRecognizedMarkers() {
        assertTrue(HeadunitMenuLabels.isLandingPage(sequenceOf("Connect a car", "Connection help")))
        assertFalse(HeadunitMenuLabels.isLandingPage(sequenceOf("Connect a car", "Connect a car")))
        assertFalse(HeadunitMenuLabels.isLandingPage(sequenceOf("More options", "Personal Hotspot")))
    }

    @Test fun menuCommandsMustBeExactAndDistinct() {
        assertTrue(HeadunitMenuLabels.isStart("Start head unit server"))
        assertTrue(HeadunitMenuLabels.isStop("Stop headunit server"))
        assertTrue(HeadunitMenuLabels.isMore("More options"))
        assertFalse(HeadunitMenuLabels.isStart("Start head unit server automatically"))
        assertFalse(HeadunitMenuLabels.isStop("Start headunit server"))
        assertFalse(HeadunitMenuLabels.isMore("Allow"))
        assertFalse(HeadunitMenuLabels.isStart(null))
        assertFalse(HeadunitMenuLabels.isStop("Personal Hotspot"))
    }
}
