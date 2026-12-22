// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

/** In-memory events only. No IP, URL, pairing code or request body is retained here. */
object BrowserContact {
    enum class Event { NONE, CONNECTED, HTTPS, TLS_ERROR, PAGE, TOUCH, BAD_HOST, REJECTED }
    @Volatile var last = Event.NONE
        private set
    @Synchronized fun reset() { last = Event.NONE }
    @Synchronized fun connected() { if (last == Event.NONE) last = Event.CONNECTED }
    @Synchronized fun record(event: Event) {
        if (last != Event.TOUCH || event == Event.TOUCH) last = event
    }
    fun describe(secure: Boolean = false) = when (last) {
        Event.NONE -> if (secure) "No browser connection yet. Verify Wi-Fi, DNS and port 8765."
            else "No browser connection yet. Check the Tesla Wi-Fi and type http:// including port 8765."
        Event.TLS_ERROR -> "HTTPS handshake failed. Check the hostname, certificate and device clock."
        Event.CONNECTED -> "A device connected. Waiting for the browser page."
        Event.HTTPS -> "Browser tried HTTPS. Enter http:// including port 8765."
        Event.PAGE -> "Browser requested the page. Tap Test touch in the car."
        Event.TOUCH -> "Touch reached the phone."
        Event.BAD_HOST -> "Address mismatch. Type the complete address shown above."
        Event.REJECTED -> "Connection rejected. Check the car is on this phone’s hotspot."
    }
}
