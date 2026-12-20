package com.shilapi.xcertplay.hud

import org.junit.Assert.*
import org.junit.Test

class HongqiAmbientModeTest {
    private class Fake(var mode: Boolean?) : HongqiAmbientMode.Device {
        val events = mutableListOf<String>()
        var acceptPlayback = true
        var acceptMode = true
        override fun musicMode(): Boolean? {
            events.add("read")
            return mode
        }
        override fun setMusicMode(enabled: Boolean): Boolean {
            events.add("mode=$enabled")
            if (acceptMode) mode = enabled
            return acceptMode
        }
        override fun setPlayback(playing: Boolean): Boolean {
            events.add("play=$playing")
            return acceptPlayback
        }
    }

    @Test fun keepsTheFactoryModeAndAvoidsRepeatingCommands() {
        for (previous in listOf(false, true)) {
            val device = Fake(previous)
            val ambient = HongqiAmbientMode()
            repeat(20) { assertTrue(ambient.apply(true, device)) }
            assertTrue(ambient.applied)
            repeat(20) { assertTrue(ambient.apply(false, device)) }
            assertFalse(ambient.applied)
            assertEquals(previous, device.mode)
            assertEquals(listOf("read", "mode=true", "play=true", "play=false", "mode=$previous"), device.events)
        }
    }

    @Test fun unknownOriginalModePreventsAccidentalOverwrite() {
        val device = Fake(null)
        val ambient = HongqiAmbientMode()
        assertFalse(ambient.apply(true, device))
        assertTrue(ambient.apply(false, device))
        assertEquals(listOf("read"), device.events)
    }

    @Test fun failedStartRollsBackBothPlaybackAndMode() {
        val device = Fake(false).apply { acceptPlayback = false }
        val ambient = HongqiAmbientMode()
        assertFalse(ambient.apply(true, device))
        assertFalse(ambient.applied)
        assertEquals(false, device.mode)
        assertEquals(listOf("read", "mode=true", "play=true", "play=false", "mode=false"), device.events)
        device.acceptPlayback = true
        assertTrue(ambient.apply(false, device))
    }

    @Test fun controllerRebindPreservesTheOriginalModeEvenAfterAFailedRestore() {
        val device = Fake(false)
        val ambient = HongqiAmbientMode()
        assertTrue(ambient.apply(true, device))
        device.acceptMode = false
        assertFalse(ambient.apply(false, device))
        ambient.disconnected()
        device.acceptMode = true
        assertTrue(ambient.apply(true, device))
        assertTrue(ambient.apply(false, device))
        assertEquals(1, device.events.count { it == "read" })
        assertEquals(false, device.mode)
    }

    @Test fun turningOffWhileDisconnectedRestoresTheNextAvailableController() {
        val device = Fake(false)
        val ambient = HongqiAmbientMode()
        assertTrue(ambient.apply(true, device))
        ambient.disconnected()
        assertTrue(ambient.apply(false, device))
        assertEquals(false, device.mode)
    }

    @Test fun onlyNormalPlaybackGapsDeferTheRestore() {
        assertEquals(1200L, HongqiAmbientMode.holdMs(true, false, false))
        assertEquals(0L, HongqiAmbientMode.holdMs(true, false, true))
        assertEquals(0L, HongqiAmbientMode.holdMs(false, false, true))
        assertEquals(0L, HongqiAmbientMode.holdMs(false, true, false))
    }
}
