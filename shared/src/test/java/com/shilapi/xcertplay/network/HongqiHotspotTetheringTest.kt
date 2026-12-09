package com.shilapi.xcertplay.network

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], manifest = Config.NONE)
class HongqiHotspotTetheringTest {
    @Test fun queriesNetworkManagerNineAndUsesOemHotspotTransactions() {
        val network = FakeNetworkBinder()
        var requestedManager = -1
        val client = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code != 1) return false
                data.enforceInterface("ltd.qisi.adapterproxy.IVehicleRemoteClienter")
                requestedManager = data.readInt()
                reply!!.writeNoException()
                reply.writeStrongBinder(network)
                return true
            }
        }

        val result = HongqiHotspotTethering.queryNetworkBinder(client)
        assertEquals(9, requestedManager)
        assertSame(network, result)
        assertFalse(HongqiHotspotTethering.isEnabled(network)!!)
        assertTrue(HongqiHotspotTethering.open(network)!!)
        assertTrue(HongqiHotspotTethering.isEnabled(network)!!)
        assertFalse(HongqiHotspotTethering.isWifiEnabled(network)!!)
        assertTrue(HongqiHotspotTethering.openWifi(network)!!)
        assertTrue(HongqiHotspotTethering.isWifiEnabled(network)!!)
        assertEquals(listOf(18, 6, 18, 21, 4, 21), network.transactions)
    }

    private class FakeNetworkBinder : Binder() {
        var enabled = false
        var wifiEnabled = false
        val transactions = mutableListOf<Int>()

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            transactions += code
            data.enforceInterface("ltd.qisi.adapterproxy.ICarNetWorkManager")
            reply!!.writeNoException()
            return when (code) {
                18 -> { reply.writeInt(if (enabled) 1 else 0); true }
                6 -> { enabled = true; reply.writeInt(1); true }
                21 -> { reply.writeInt(if (wifiEnabled) 1 else 0); true }
                4 -> { wifiEnabled = true; reply.writeInt(1); true }
                else -> false
            }
        }
    }
}
