package com.shilapi.xcertplay.network

import android.net.wifi.p2p.WifiP2pGroup
import android.os.Build

/** Reads a P2P group's radio on API 29+, with the FAW Android 9 driver fallback. */
internal class P2pGroupRadioInfo {
    private val driverSettled = LegacyHotspotRadio.Settled()
    var detail: String = "frequency unavailable"
        private set

    fun frequencyMHz(group: WifiP2pGroup, interfaceName: String): Int? {
        val framework = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            group.frequency
        } else {
            runCatching {
                (group.javaClass.getMethod("getFrequency").invoke(group) as? Number)?.toInt()
            }.getOrNull()
        }
        if (framework != null && wifiFrequencyMhzToChannel(framework) != null) {
            detail = "frequencySource=group"
            return framework
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            detail = "group frequency unavailable"
            return null
        }

        val driver = LegacyHotspotRadio.readP2p(interfaceName)
        val settled = driverSettled.observe(driver.frequencyMHz, System.nanoTime() / 1_000_000)
        detail = driver.error ?: if (settled == null) {
            "driver frequency settling"
        } else {
            "frequencySource=driver"
        }
        return settled
    }
}
