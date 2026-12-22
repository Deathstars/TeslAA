// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import java.net.InetAddress
import java.net.Inet4Address
import org.junit.Assert.*
import org.junit.Test

class RamPreflightTest {
    private fun link(ip: String, nic: String, station: Boolean = false) =
        LocalNetwork.Binding(InetAddress.getByName(ip) as Inet4Address, 24, nic, station)

    @Test fun ignoresPlaceholderAndDisabledPackages() {
        assertFalse(ReceiverSessionEvidence.usableInstallation(true,"1.2.566700-stub"))
        assertFalse(ReceiverSessionEvidence.usableInstallation(false,"18.2"))
        assertFalse(ReceiverSessionEvidence.usableInstallation(true,null))
        assertTrue(ReceiverSessionEvidence.usableInstallation(true,"18.2.123"))
    }
    @Test fun noServerOnNormalWifiOrUsb() {
        val links = listOf(link("10.1.1.1","wlan0",true),link("192.168.55.1","rndis0"))
        assertNull(LocalNetwork.singleHotspot(links,emptySet()))
        assertNull(LocalNetwork.singleHotspot(links,setOf("wlan0")))
        assertNull(LocalNetwork.singleHotspot(links,setOf("wlan1")))
    }
    @Test fun systemReportedWifiTetherOnly() {
        val tether = link("192.168.130.1","ap_br_wlan2")
        val links = listOf(link("10.1.1.1","wlan0",true),tether)
        assertEquals(tether,LocalNetwork.singleHotspot(links,setOf(tether.interfaceName)))
        assertNull(LocalNetwork.singleHotspot(links+link("192.168.131.1","wlan3"),setOf(tether.interfaceName,"wlan3")))
        assertNull(LocalNetwork.singleHotspot(listOf(link("100.64.0.1","ap0")),setOf("ap0")))
    }
}
