package com.shilapi.xcertplay.network

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Chooses the address that an iPhone can reliably reach on an access-point interface. */
internal object HotspotAddressPolicy {
    fun select(addresses: List<InetAddress>): InetAddress? {
        var linkLocalIpv6: InetAddress? = null
        for (address in addresses) {
            if (address is Inet4Address && usable(address)) return address
            if (address is Inet6Address && address.isLinkLocalAddress && linkLocalIpv6 == null) {
                linkLocalIpv6 = address
            }
        }
        return linkLocalIpv6
    }

    /**
     * Keeps every wireless CarPlay endpoint on the same address family as the address sent in
     * iAP2. Advertising an IPv6 Bonjour record while iAP2 names an IPv4 receiver (or vice versa)
     * lets iOS select a route on which the AirPlay listener is not actually reachable.
     */
    fun airPlayAddresses(preferred: InetAddress, addresses: List<InetAddress>): List<InetAddress> {
        val compatible = addresses.filter { candidate ->
            when (preferred) {
                is Inet4Address -> candidate is Inet4Address && usable(candidate)
                is Inet6Address -> candidate is Inet6Address &&
                    candidate.isLinkLocalAddress &&
                    !candidate.isLoopbackAddress &&
                    !candidate.isAnyLocalAddress &&
                    !candidate.isMulticastAddress
                else -> false
            }
        }
        return (listOf(preferred) + compatible).distinctBy { it.address.toList() }
    }

    private fun usable(address: InetAddress): Boolean =
        !address.isLoopbackAddress && !address.isAnyLocalAddress &&
            !address.isLinkLocalAddress && !address.isMulticastAddress
}
