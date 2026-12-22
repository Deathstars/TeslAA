// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import org.junit.Assert.*
import org.junit.Test

class BrowserConnectionTest {
    private fun ip(value: String) = InetAddress.getByName(value) as Inet4Address
    private val hotspot = LocalNetwork.Binding(ip("192.168.7.1"), 24, "ap0")
    private val car = ip("192.168.7.2")
    private val route = LocalRoutePolicy.binding
    private fun allowed(peer: Inet4Address, destination: LocalNetwork.Binding, active: Boolean = true) =
        LocalRoutePolicy.allowsRequest(peer, destination, hotspot, active)

    @Test fun onlyTeslaAddressWithActiveVpnAndConfirmedHotspotIsAllowed() {
        assertTrue(allowed(car, route))
        assertTrue(allowed(route.address, route))
        assertFalse(allowed(ip("192.168.8.1"), route))
        assertFalse(allowed(ip("100.95.0.2"), route))
        assertFalse(LocalRoutePolicy.allowsRequest(car, route, null, true))
        assertFalse(allowed(car, route, false))
        assertFalse(allowed(car, hotspot))
        assertFalse(allowed(hotspot.address, hotspot))
        assertFalse(allowed(car, hotspot, false))
        assertFalse(allowed(car, hotspot.copy(interfaceName="wlan1")))
    }

    @Test fun selfProbesCannotClaimBrowserSessions() {
        assertFalse(LocalRoutePolicy.isHotspotPeer(route.address, hotspot))
        assertFalse(LocalRoutePolicy.isHotspotPeer(hotspot.address, hotspot))
        assertFalse(LocalRoutePolicy.isHotspotPeer(car, null))
        assertTrue(LocalRoutePolicy.isHotspotPeer(car, hotspot))
    }

    @Test fun healthIsSilentAndExternalProtocolAndTouchAreDistinguishable() {
        val local = LocalNetwork.Binding(ip("127.0.0.1"), 24, "fixture")
        val other = ip("127.0.0.2")
        val listener = ServerSocket()
        val service = LocalHttpServer(
            readAsset = { "test page".toByteArray() },
            onRequestError = {}, onListenerError = {},
            onExternalConnection = { BrowserContact.connected() },
            onBrowserEvent = BrowserContact::record,
            allowClient = { _, _ -> true }, hotspotClient = { it == other },
            port = 0, socketFactory = { listener })
        BrowserContact.reset()
        try {
            service.reconcile(listOf(local))
            val port = listener.localPort
            val host = "127.0.0.1:$port"
            fun send(message: ByteArray) = Socket().use {
                it.soTimeout = 2000
                it.bind(InetSocketAddress(other, 0))
                it.connect(InetSocketAddress(local.address,port),2000)
                it.getOutputStream().write(message)
                it.getInputStream().bufferedReader().readText()
            }
            val request = "GET / HTTP/1.1\r\nHost: $host\r\n\r\n"
            assertTrue(ServerHealthCheck.check(local,port).passed)
            assertEquals(BrowserContact.Event.NONE, BrowserContact.last)
            send(byteArrayOf(0x16, 0x03))
            assertEquals(BrowserContact.Event.HTTPS, BrowserContact.last)
            assertTrue(send(request.replace(host,"other:8765").toByteArray()).startsWith("HTTP/1.1 403"))
            assertEquals(BrowserContact.Event.BAD_HOST,BrowserContact.last)
            assertTrue(send(request.toByteArray()).endsWith("test page"))
            assertEquals(BrowserContact.Event.PAGE, BrowserContact.last)
            val touch = "POST /api/test-touch HTTP/1.1\r\nHost: $host\r\nOrigin: http://$host\r\n\r\n"
            assertTrue(send(touch.toByteArray()).endsWith("Touch reached the phone."))
            assertEquals(BrowserContact.Event.TOUCH, BrowserContact.last)
        } finally { service.close(); BrowserContact.reset() }
    }

    @Test fun closedPortDoesNotReportSuccess() {
        val local = LocalNetwork.Binding(ip("127.0.0.1"), 24, "fixture")
        val port = ServerSocket(0, 1, local.address).use { it.localPort }
        assertFalse(ServerHealthCheck.check(local,port).passed)
    }
}
