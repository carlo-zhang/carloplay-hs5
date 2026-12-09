package com.shilapi.xcertplay.hud

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.IBinder
import android.os.Parcel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class HongqiFactoryInstrumentExitListenerTest {
    @Test fun qisiFirmwarePackageEnablesBridgeWhenServiceDiscoveryIsHidden() {
        val packageInfo = PackageInfo().apply {
            packageName = "ltd.qisi.navi"
            applicationInfo = ApplicationInfo().apply { packageName = "ltd.qisi.navi" }
        }
        shadowOf(RuntimeEnvironment.getApplication().packageManager).installPackage(packageInfo)

        assertTrue(HongqiHudBridge.available(RuntimeEnvironment.getApplication()))
    }

    @Test fun hardKeyQuitInvokesExitOnce() {
        var exits = 0
        val listener = HongqiFactoryInstrumentExitListener { exits++ }

        send(listener, 15, "OtherEvent")
        send(listener, 15, "HardKeyQuit")

        assertEquals(1, exits)
    }

    @Test fun publishesTheQisiListenerDescriptor() {
        val listener = HongqiFactoryInstrumentExitListener { }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            assertTrue(listener.transact(IBinder.INTERFACE_TRANSACTION, data, reply, 0))
            reply.setDataPosition(0)
            assertEquals(HongqiFactoryInstrumentExitListener.DESCRIPTOR, reply.readString())
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun send(listener: HongqiFactoryInstrumentExitListener, code: Int, event: String) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(HongqiFactoryInstrumentExitListener.DESCRIPTOR)
            data.writeString(event)
            assertTrue(listener.transact(code, data, reply, 0))
            reply.setDataPosition(0)
            reply.readException()
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}
