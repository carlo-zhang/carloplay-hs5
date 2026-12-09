package com.shilapi.xcertplay

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class DiPlayConnectionPauseTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        context.getSharedPreferences("diplay", Context.MODE_PRIVATE).edit().clear().commit()
        DiPlayPreferences.resumeConnectionForTrip()
    }

    @After fun tearDown() = DiPlayPreferences.resumeConnectionForTrip()

    @Test fun tripPauseDoesNotChangeSavedAutoConnectPreference() {
        DiPlayPreferences.saveAutoConnect(context, true)

        DiPlayPreferences.pauseConnectionForTrip()

        assertTrue(DiPlayPreferences.connectionPausedForTrip())
        assertTrue(DiPlayPreferences.autoConnect(context))

        DiPlayPreferences.resumeConnectionForTrip()
        assertFalse(DiPlayPreferences.connectionPausedForTrip())
        assertTrue(DiPlayPreferences.autoConnect(context))
    }

    @Test fun remembersSelectsAndRemovesMultiplePhones() {
        DiPlayPreferences.savePhone(context, "00:11:22:33:44:55", "Carlo’s iPhone")
        DiPlayPreferences.savePhone(context, "AA:BB:CC:DD:EE:FF", "Work iPhone")

        assertEquals(listOf("Carlo’s iPhone", "Work iPhone"),
            DiPlayPreferences.knownPhones(context).map { it.name })
        assertEquals("AA:BB:CC:DD:EE:FF", DiPlayPreferences.phoneAddress(context))

        assertTrue(DiPlayPreferences.selectPhone(context, "00:11:22:33:44:55"))
        assertEquals("Carlo’s iPhone", DiPlayPreferences.phoneName(context))

        DiPlayPreferences.removePhone(context, "00:11:22:33:44:55")
        assertNull(DiPlayPreferences.phoneAddress(context))
        assertEquals(listOf("Work iPhone"), DiPlayPreferences.knownPhones(context).map { it.name })
    }
}
