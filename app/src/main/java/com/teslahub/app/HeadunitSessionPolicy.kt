package com.teslahub.app

/** Manual receiver sessions survive car disconnection. A live receiver keeps its server. */
object HeadunitSessionPolicy {
    fun automaticStop(starting: Boolean, startingAutomatic: Boolean, connected: Boolean,
        receiverAutomatic: Boolean, serverAutomatic: Boolean): Boolean {
        if (starting && !startingAutomatic || connected && !receiverAutomatic) return false
        return starting || receiverAutomatic || serverAutomatic
    }
    fun serverCanStop(starting: Boolean, connected: Boolean, serviceRunning: Boolean) =
        !starting && !connected && !serviceRunning
}

/** An explicit phone action authorizes at most one matching Settings task.
 * Kept in memory so a process restart, rebind or unlock cannot create a request.
 */
internal class HeadunitActionGate {
    private var requestedOn: Boolean? = null
    private var issuedAt: Long? = null
    val deferredStart get() = requestedOn == true && issuedAt == null

    // A single Start tap may wait for a paired client for the lifetime of this drive.
    fun authorizeForDrive() {
        requestedOn = true
        issuedAt = null
    }

    fun cancelStart() {
        if (requestedOn == true) clear()
    }

    fun authorize(on: Boolean, now: Long) {
        requestedOn = on
        issuedAt = now
    }

    fun clear() {
        requestedOn = null
    }

    fun consume(on: Boolean, now: Long): Boolean {
        if (requestedOn != on) return false
        val time = issuedAt
        clear()
        return time == null || now - time in 0L until 30_000L
    }
}
