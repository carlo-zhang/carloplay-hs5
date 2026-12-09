package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HongqiExteriorLightTest {
    @Test
    fun decodesTheTwoFirmwareLightStates() {
        assertEquals(false, HongqiHudBridge.positionLightOn(0))
        assertEquals(true, HongqiHudBridge.positionLightOn(1))
    }

    @Test
    fun rejectsUnavailableAndUndocumentedStates() {
        assertNull(HongqiHudBridge.positionLightOn(null))
        assertNull(HongqiHudBridge.positionLightOn(-2))
        assertNull(HongqiHudBridge.positionLightOn(254))
        assertNull(HongqiHudBridge.positionLightOn(255))
    }
}
