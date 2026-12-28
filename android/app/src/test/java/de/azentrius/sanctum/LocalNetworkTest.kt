// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkTest {

    /** An address literal: nothing is looked up. */
    private fun ip(address: String): InetAddress = InetAddress.getByName(address)

    private fun link(address: String, length: Int) = IpBlock(ip(address), length)

    private val home = listOf(
        link("192.168.178.20", 24),
        link("fe80::1c2d:3e4f:5a6b:7c8d", 64),
        link("2001:db8:1:2::20", 64),
    )

    @Test
    fun `a private address is local, also from another subnet of its block`() {
        assertTrue(LocalNetwork.isLocal(ip("192.168.178.5"), home))
        assertTrue(LocalNetwork.isLocal(ip("192.168.2.5"), home))
    }

    @Test
    fun `a private address of another block is not in this network`() {
        assertFalse(LocalNetwork.isLocal(ip("10.0.0.5"), home))
        assertFalse(LocalNetwork.isLocal(ip("172.16.0.5"), home))
    }

    @Test
    fun `knows the edges of every private block`() {
        val blocks = mapOf(
            "10.0.0.1" to ("10.255.255.255" to "11.0.0.0"),
            "172.16.0.1" to ("172.31.255.255" to "172.32.0.0"),
            "100.64.0.1" to ("100.127.255.255" to "100.128.0.0"),
            "169.254.0.1" to ("169.254.255.255" to "169.255.0.0"),
            "192.168.0.1" to ("192.168.255.255" to "192.169.0.0"),
        )
        for ((own, edges) in blocks) {
            assertTrue(own, LocalNetwork.isLocal(ip(edges.first), listOf(link(own, 24))))
            assertFalse(own, LocalNetwork.isLocal(ip(edges.second), listOf(link(own, 24))))
        }
    }

    @Test
    fun `a public server is not local`() {
        assertFalse(LocalNetwork.isLocal(ip("203.0.113.7"), home))
        assertFalse(LocalNetwork.isLocal(ip("2001:db8:ffff::7"), home))
    }

    @Test
    fun `a public IPv6 address with the phone's own prefix is local`() {
        assertTrue(LocalNetwork.isLocal(ip("2001:db8:1:2::7"), home))
        assertTrue(LocalNetwork.isLocal(ip("fe80::7"), home))
        assertFalse(LocalNetwork.isLocal(ip("2001:db8:1:3::7"), home))
    }

    @Test
    fun `a phone with a public IPv4 address has no local IPv4 network`() {
        val mobile = listOf(link("203.0.113.20", 32))
        assertFalse(LocalNetwork.isLocal(ip("203.0.113.21"), mobile))
        assertFalse(LocalNetwork.isLocal(ip("192.168.178.5"), mobile))
    }

    @Test
    fun `nothing is local without a network`() {
        assertFalse(LocalNetwork.isLocal(ip("192.168.178.5"), emptyList()))
    }

    @Test
    fun `names of multicast DNS are local`() {
        assertTrue(LocalNetwork.isLocalName("nextcloud.local"))
        assertTrue(LocalNetwork.isLocalName("Nextcloud.LOCAL."))
        assertFalse(LocalNetwork.isLocalName("cloud.example.com"))
        assertFalse(LocalNetwork.isLocalName("local.example.com"))
    }
}
