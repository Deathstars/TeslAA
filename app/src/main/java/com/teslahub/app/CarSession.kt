// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import com.teslahub.app.ConnectionSession.Observation

/** An already running server stops only after 30 seconds of confirmed car absence. */
internal class CarSession {
    private val timing = ConnectionSession(activeAtRestore = true)

    fun shouldStop(observation: Observation, now: Long): Boolean {
        if (observation == Observation.UNKNOWN) timing.cancelDisconnect()
        return timing.update(observation, now, GRACE_MS) == ConnectionSession.Effect.STOP
    }

    fun remaining(now: Long) = timing.remainingSeconds(now, GRACE_MS)

    companion object {
        private const val GRACE_MS = 30_000L

        fun match(car: String, media: List<String>?, calls: List<String>?): Observation = when {
            media?.contains(car) == true || calls?.contains(car) == true -> Observation.CONNECTED
            media == null || calls == null -> Observation.UNKNOWN
            else -> Observation.DISCONNECTED
        }
    }
}
