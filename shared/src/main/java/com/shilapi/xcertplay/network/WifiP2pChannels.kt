package com.shilapi.xcertplay.network

import android.net.wifi.p2p.WifiP2pManager
import android.os.Build

/** Non-DFS channel choices. Android still enforces the radio's capabilities and country limits. */
object WifiP2pChannels {
    const val AUTO = 0
    val channels: List<Int> = listOf(36, 40, 44, 48, 149, 153, 157, 161, 165) + (1..11)

    fun isValid(channel: Int): Boolean = channel == AUTO || channel in channels

    /** The Hongqi Android 9 framework exposes the legacy channel setter used by FAW Play. */
    fun legacySelectionSupported(): Boolean =
        Build.VERSION.SDK_INT == Build.VERSION_CODES.P &&
            Build.MODEL == "HONG QI" &&
            Build.DEVICE == "t1c_acrn" &&
            runCatching {
                WifiP2pManager::class.java.getMethod(
                    "setWifiP2pChannels",
                    WifiP2pManager.Channel::class.java,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    WifiP2pManager.ActionListener::class.java,
                )
            }.isSuccess

    fun frequencyMhz(channel: Int): Int? {
        require(isValid(channel)) { "Unsupported Wi-Fi Direct channel: $channel" }
        return when {
            channel == AUTO -> null
            channel <= 11 -> 2407 + channel * 5
            else -> 5000 + channel * 5
        }
    }
}

internal class P2pChannelUnavailableException(channel: Int, details: String, cause: Throwable? = null) :
    java.io.IOException("Wi-Fi Direct could not use channel $channel. Choose Auto or another channel. $details", cause)
