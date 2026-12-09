package com.shilapi.xcertplay.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Looper
import com.shilapi.xcertplay.orchestration.ManualHotspotValidation
import com.shilapi.xcertplay.transport.Iap2WirelessSecurity
import java.io.IOException
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.TimeUnit

/**
 * Uses the Wi-Fi network already provided by the vehicle/TBOX instead of trying to create an AP.
 * This is the topology used by the Hongqi HS5: both the IVI and iPhone join the same vehicle LAN.
 */
class ExistingWifiManager(
    context: Context,
    ssid: String,
    passphrase: String,
    private val onDiagnostic: (String) -> Unit = {},
) : WirelessHotspotManager {
    private val appContext = context.applicationContext
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        ?: throw IllegalStateException("ConnectivityManager is unavailable")
    private val wifi = appContext.getSystemService(WifiManager::class.java)
        ?: throw IllegalStateException("WifiManager is unavailable")
    private val expectedSsid = ssid
    private val passphrase = passphrase

    @Volatile private var closed = false
    @Volatile private var lastSnapshot = "existingWifi=not_started"

    init {
        ManualHotspotValidation.validate(expectedSsid, passphrase)?.let { throw IllegalArgumentException(it) }
    }

    override fun start(timeoutMillis: Long): WirelessHotspotInfo {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "ExistingWifiManager.start must not run on the main thread"
        }
        require(timeoutMillis > 0) { "timeoutMillis must be positive" }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        var lastReason = "the configured vehicle Wi-Fi is not connected"
        while (!closed && System.nanoTime() < deadline) {
            try {
                currentInfo()?.let { return it }
                lastReason = lastSnapshot
            } catch (failure: IOException) {
                lastReason = failure.message ?: lastReason
            }
            Thread.sleep(200)
        }
        check(!closed) { "ExistingWifiManager is closed" }
        throw IOException("Timed out waiting for existing Wi-Fi: $lastReason")
    }

    override fun close() {
        closed = true
    }

    override fun connectionDiagnosticSnapshot(): String = lastSnapshot

    private fun currentInfo(): WirelessHotspotInfo? {
        val network = selectedWifiNetwork() ?: run {
            lastSnapshot = "existingWifi=disconnected expectedSsid='$expectedSsid'"
            return null
        }
        val properties = connectivity.getLinkProperties(network) ?: return null
        val interfaceName = properties.interfaceName ?: return null
        val networkInterface = runCatching { NetworkInterface.getByName(interfaceName) }.getOrNull()
            ?: return null
        val addresses = existingWifiHostAddresses(
            Collections.list(networkInterface.inetAddresses),
            networkInterface.index,
        )
        val host = wirelessHostAddress(addresses, networkInterface.index) ?: run {
            lastSnapshot = "existingWifi=connected iface=$interfaceName address=unavailable"
            return null
        }
        val connection = runCatching { wifi.connectionInfo }.getOrNull()
        val observedSsid = connection?.ssid?.let(::unquoteSsid)
        if (!observedSsid.isNullOrBlank() && observedSsid != UNKNOWN_SSID && observedSsid != expectedSsid) {
            throw IOException("Connected Wi-Fi '$observedSsid' does not match '$expectedSsid'")
        }
        val frequency = connection?.frequency?.takeIf { it > 0 }
        val channel = frequency?.let(::wifiFrequencyMhzToChannel) ?: 0
        val apBssid = connection?.bssid?.let(::parseBssid)
        val localMac = runCatching { networkInterface.hardwareAddress?.toMacText() }.getOrNull()
            ?.takeUnless { it == "02:00:00:00:00:00" || it == "00:00:00:00:00:00" }
        lastSnapshot = "existingWifi=attached iface=$interfaceName ssid='$expectedSsid' " +
            "host=${host.hostAddress} bssidKnown=${apBssid != null} channel=$channel"
        onDiagnostic(lastSnapshot)
        return WirelessHotspotInfo(
            ssid = expectedSsid,
            passphrase = passphrase,
            security = if (passphrase.isEmpty()) Iap2WirelessSecurity.NONE else Iap2WirelessSecurity.WPA_WPA2,
            channel = channel,
            frequencyMHz = frequency,
            bssid = localMac,
            interfaceName = interfaceName,
            hostAddress = host,
            hostAddresses = addresses.ifEmpty { listOf(host) },
            bandLabel = when (frequency) {
                in 2400..2500 -> "2.4 GHz"
                in 5000..5900 -> "5 GHz"
                else -> "Auto"
            },
            backend = WirelessHotspotBackend.EXISTING_WIFI,
            accessPointBssid = apBssid,
        )
    }

    private fun selectedWifiNetwork(): Network? {
        fun isWifi(network: Network): Boolean {
            val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
            return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
        return connectivity.activeNetwork?.takeIf(::isWifi)
            ?: connectivity.allNetworks.firstOrNull(::isWifi)
    }

    private fun unquoteSsid(value: String): String =
        if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
            value.substring(1, value.length - 1)
        } else value

    private fun parseBssid(value: String): ByteArray? {
        if (!BSSID.matches(value) || value.equals("02:00:00:00:00:00", true) ||
            value.equals("00:00:00:00:00:00", true)
        ) return null
        val bytes = value.split(':').map { it.toInt(16).toByte() }.toByteArray()
        // Reject multicast addresses; parameter 6 of 0x5703 identifies an infrastructure AP.
        return bytes.takeUnless { (it[0].toInt() and 1) != 0 }
    }

    private fun ByteArray.toMacText(): String = joinToString(":") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        private const val UNKNOWN_SSID = "<unknown ssid>"
        private val BSSID = Regex("(?i)^[0-9a-f]{2}(:[0-9a-f]{2}){5}$")
    }
}
