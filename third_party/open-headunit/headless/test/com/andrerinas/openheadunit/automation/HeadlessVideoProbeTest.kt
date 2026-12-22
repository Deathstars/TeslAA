package com.andrerinas.openheadunit.automation

import com.teslahub.app.AnnexB
import org.junit.Assert.*
import org.junit.Test

class HeadlessVideoProbeTest {
    @Test fun parameterSetsCountAsUnitsButOnlyPictureUnitsCountAsFrames() {
        val probe = HeadlessVideoProbe()
        probe.record(AnnexB.units(byteArrayOf(0, 0, 0, 1, 0x67, 11, 0, 0, 1, 0x68, 22), 0, 11), 50, false, false)
        assertTrue(probe.snapshot().hasSps)
        assertTrue(probe.snapshot().hasPps)
        assertEquals(1L, probe.snapshot().units)
        assertEquals(0L, probe.snapshot().frames)
        assertEquals(-1L, probe.snapshot().lastFrameMillis)
    }

    @Test fun countsTheAccessUnitOnceAndTracksLockAndDisplayState() {
        val probe = HeadlessVideoProbe()
        val payload = byteArrayOf(99, 0, 0, 1, 0x65, 99, 0, 0, 0, 1, 0x65, 12)
        probe.record(AnnexB.units(payload, 1, payload.size - 1), 100, true, true)
        probe.record(AnnexB.units(byteArrayOf(0, 0, 1, 0x41, 55), 0, 5), 200, true, false)
        val evidence = probe.snapshot()
        assertEquals(2L, evidence.frames)
        assertEquals(1L, evidence.keyframes)
        assertEquals(2L, evidence.lockedFrames)
        assertEquals(1L, evidence.displayOffFrames)
        assertEquals(1L, evidence.lockedDisplayOffFrames)
        assertEquals(200L, evidence.lastFrameMillis)
    }

    @Test fun sharedScanSeesParametersAndPictureOnceWithoutConsumingOrChangingThem() {
        val probe = HeadlessVideoProbe()
        val payload = byteArrayOf(99, 0, 0, 0, 1, 0x67, 11, 0, 0, 1, 0x68, 22, 0, 0, 1, 0x65, 33, 99)
        val nals = AnnexB.units(payload, 1, payload.size - 2)
        probe.record(nals, 123, false, false)
        assertEquals(listOf(AnnexB.Nal(5, 7, 7), AnnexB.Nal(10, 12, 8), AnnexB.Nal(15, 17, 5)), nals)
        val counts = probe.snapshot()
        assertTrue(counts.hasSps && counts.hasPps)
        assertEquals(1L, counts.frames)
        assertEquals(1L, counts.units)
        assertEquals(1L, counts.keyframes)
    }

    @Test fun ignoresBytesOutsideTheAssemblerPayload() {
        val probe = HeadlessVideoProbe()
        val payload = byteArrayOf(0, 0, 1, 0x65, 99, 0, 0, 1)
        probe.record(AnnexB.units(payload, 4, 4), 5, false, false)
        probe.record(AnnexB.units(payload, 4, 20), 5, false, false)
        assertEquals(0L, probe.snapshot().units)
        assertEquals(0L, probe.snapshot().frames)
    }
}
