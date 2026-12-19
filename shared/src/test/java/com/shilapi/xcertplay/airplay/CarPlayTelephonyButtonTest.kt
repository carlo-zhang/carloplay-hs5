package com.shilapi.xcertplay.airplay

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarPlayTelephonyButtonTest {
    @Test
    fun hs5ShortPressAnswersThenSendsTheSameDropAsLongPress() {
        val phone = KeyEvent.KEYCODE_CALL
        assertEquals(1, CarPlayTelephonyButton.forKeyCode(phone, ringing = false, active = false))
        assertEquals(1, CarPlayTelephonyButton.forKeyCode(phone, ringing = true, active = false))
        assertEquals(3, CarPlayTelephonyButton.forKeyCode(phone, ringing = false, active = true))
        assertEquals(3, CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_ENDCALL, false, true))
    }

    @Test
    fun ringingTakesPriorityOverEarlyAudioUnlessExplicitlyHangingUp() {
        assertEquals(1, CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_CALL, true, true))
        assertEquals(1, CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_HEADSETHOOK, true, true))
        assertEquals(3, CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_ENDCALL, true, true))
        assertEquals(3, CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_ENDCALL, true, false))
    }

    @Test
    fun headsetOnlyControlsCallsWhileRingingOrActive() {
        val headset = KeyEvent.KEYCODE_HEADSETHOOK
        assertNull(CarPlayTelephonyButton.forKeyCode(headset, false, false))
        assertEquals(1, CarPlayTelephonyButton.forKeyCode(headset, true, false))
        assertEquals(3, CarPlayTelephonyButton.forKeyCode(headset, false, true))
    }

    @Test
    fun mediaAndVoiceKeysAreNotConsumedAsPhoneKeys() {
        assertNull(CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT, true, true))
        assertNull(CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_VOICE_ASSIST, false, true))
    }
}
