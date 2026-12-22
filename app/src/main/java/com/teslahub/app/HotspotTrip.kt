// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

/** One verified Bluetooth connection. Ownership is deliberately lost on process death. */
internal class HotspotTrip(val address: String) {
    private enum class Phase { READY, START_SENT, OWNED, STOP_SENT, MANUAL }
    private var phase = Phase.READY
    private var wifi: Set<String>? = null
    private var owned: String? = null
    var ending = false
        private set
    var connected = true
    val waitingForNetwork get() = phase == Phase.START_SENT || phase == Phase.STOP_SENT
    val waitingForSnapshot get() = phase == Phase.READY && wifi == null
    val finished get() = phase == Phase.MANUAL
    val requested: Boolean? get() = when {
        phase == Phase.READY && connected && !ending && wifi?.isEmpty() == true -> true
        phase == Phase.OWNED && ending && owned != null && wifi?.singleOrNull() == owned -> false
        else -> null
    }

    fun tethered(names: Set<String>?) {
        wifi = names
        when (phase) {
            Phase.READY -> if (!names.isNullOrEmpty()) relinquish()
            Phase.START_SENT -> when {
                names == null || names.size > 1 -> relinquish()
                names.size == 1 -> { owned = names.single(); phase = Phase.OWNED }
            }
            Phase.OWNED, Phase.STOP_SENT -> if (names?.singleOrNull() != owned) relinquish()
            Phase.MANUAL -> Unit
        }
    }

    // Only after Android accepts a click on a verified switch in the opposite state.
    fun accepted(on: Boolean) {
        check(requested == on)
        phase = if (on) Phase.START_SENT else Phase.STOP_SENT
    }

    fun end() {
        ending = true
        connected = false
        if (phase == Phase.READY) relinquish()
    }

    fun reconnect() {
        if (phase != Phase.STOP_SENT) ending = false
        connected = true
    }

    fun relinquish() {
        owned = null
        phase = Phase.MANUAL
    }
}
