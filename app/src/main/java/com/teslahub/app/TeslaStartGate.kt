// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

/** Only a phone Start arms a drive. A health probe can never consume a browser start. */
internal class TeslaStartGate {
    enum class Restart { NONE, READY, EXPIRED }
    var waitingForClient = false
        private set
    private var restartAt: Long? = null
    val restarting get() = restartAt != null

    fun arm() {
        restartAt = null
        waitingForClient = true
    }

    fun takeClient(): Boolean {
        if (!waitingForClient) return false
        waitingForClient = false
        return true
    }

    fun requestRestart(now: Long) {
        check(!waitingForClient)
        restartAt = now
    }

    fun cancel() {
        waitingForClient = false
        restartAt = null
    }

    fun consumeRestart(now: Long, receiverActive: Boolean): Restart {
        val start = restartAt ?: return Restart.NONE
        val result = when {
            now - start !in 0L until 30_000L -> Restart.EXPIRED
            receiverActive -> return Restart.NONE
            else -> Restart.READY
        }
        restartAt = null
        return result
    }
}
