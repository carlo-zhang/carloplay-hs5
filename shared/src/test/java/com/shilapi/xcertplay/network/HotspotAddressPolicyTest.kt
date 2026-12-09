package com.shilapi.xcertplay.network

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HotspotAddressPolicyTest {
    @Test fun reachableIpv4WinsEvenWhenLinkLocalIpv6IsListedFirst() {
        val ipv4 = address("192.168.43.1")
        assertEquals(
            ipv4,
            HotspotAddressPolicy.select(listOf(address("fe80::1234"), ipv4)),
        )
    }

    @Test fun unusableIpv4AddressesAreIgnored() {
        val ipv4 = address("192.168.43.1")
        assertEquals(
            ipv4,
            HotspotAddressPolicy.select(
                listOf(address("127.0.0.1"), address("0.0.0.0"), address("169.254.1.2"), ipv4),
            ),
        )
    }

    @Test fun linkLocalIpv6RemainsTheFallbackWithoutIpv4() {
        val ipv6 = address("fe80::1234")
        assertEquals(ipv6, HotspotAddressPolicy.select(listOf(ipv6)))
    }

    @Test fun emptyInterfaceHasNoAddress() {
        assertNull(HotspotAddressPolicy.select(emptyList()))
    }

    @Test fun ipv4AirPlayAddressSuppressesIpv6AndUnreachableAddresses() {
        val primary = address("192.168.49.1")
        val secondary = address("192.168.49.2")
        assertEquals(
            listOf(primary, secondary),
            HotspotAddressPolicy.airPlayAddresses(
                primary,
                listOf(address("fe80::1234"), address("127.0.0.1"), secondary, primary),
            ),
        )
    }

    @Test fun ipv6AirPlayAddressSuppressesIpv4AndGlobalIpv6() {
        val primary = address("fe80::1234")
        val secondary = address("fe80::5678")
        assertEquals(
            listOf(primary, secondary),
            HotspotAddressPolicy.airPlayAddresses(
                primary,
                listOf(address("192.168.49.1"), address("2001:db8::1"), secondary, primary),
            ),
        )
    }

    private fun address(value: String): InetAddress = InetAddress.getByName(value)
}
