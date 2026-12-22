// SPDX-License-Identifier: AGPL-3.0-or-later
package com.andrerinas.openheadunit.automation

import com.teslahub.app.AnnexB

/** Counts encoded picture units and Annex B parameter sets without retaining their contents. */
internal class HeadlessVideoProbe {
    data class Snapshot(
        val units: Long, val frames: Long, val keyframes: Long, val hasSps: Boolean, val hasPps: Boolean,
        val lastFrameMillis: Long, val lockedFrames: Long, val displayOffFrames: Long, val lockedDisplayOffFrames: Long
    )

    private var units = 0L
    private var frames = 0L
    private var keyframes = 0L
    private var hasSps = false
    private var hasPps = false
    private var lastFrameMillis = -1L
    private var lockedFrames = 0L
    private var displayOffFrames = 0L
    private var lockedDisplayOffFrames = 0L

    @Synchronized
    fun record(nals: List<AnnexB.Nal>, now: Long, locked: Boolean, displayOff: Boolean) {
        if (nals.isEmpty()) return
        units++
        var hasPicture = false
        var hasIdr = false
        for (nal in nals) {
            when (nal.type) {
                1, 2 -> hasPicture = true
                5 -> { hasPicture = true; hasIdr = true }
                7 -> hasSps = true
                8 -> hasPps = true
            }
        }
        if (hasPicture) {
            frames++
            if (hasIdr) keyframes++
            if (locked) lockedFrames++
            if (displayOff) displayOffFrames++
            if (locked && displayOff) lockedDisplayOffFrames++
            lastFrameMillis = now
        }
    }

    @Synchronized
    fun snapshot() = Snapshot(units, frames, keyframes, hasSps, hasPps, lastFrameMillis, lockedFrames, displayOffFrames, lockedDisplayOffFrames)
}
