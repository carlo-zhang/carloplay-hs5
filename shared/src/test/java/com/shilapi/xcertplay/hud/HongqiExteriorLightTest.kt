package com.shilapi.xcertplay.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HongqiExteriorLightTest {
    @Test
    fun decodesTheTwoFirmwareLightStates() {
        assertEquals(false, positionLightOn(0))
        assertEquals(true, positionLightOn(1))
    }

    @Test
    fun rejectsUnavailableAndUndocumentedStates() {
        assertNull(positionLightOn(null))
        assertNull(positionLightOn(-2))
        assertNull(positionLightOn(254))
        assertNull(positionLightOn(255))
    }
}
