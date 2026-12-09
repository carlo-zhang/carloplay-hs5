package com.shilapi.xcertplay.airplay

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarPlayTelephonyButtonTest {
    @Test
    fun standardAndroidPhoneKeysMapToCarPlayTelephonyUsages() {
        assertEquals(CarPlayTelephonyButton.ANSWER_OR_END, CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_CALL))
        assertEquals(CarPlayTelephonyButton.HANG_UP, CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_ENDCALL))
    }

    @Test
    fun mediaAndVoiceKeysAreNotConsumedAsPhoneKeys() {
        assertNull(CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertNull(CarPlayTelephonyButton.forKeyCode(KeyEvent.KEYCODE_VOICE_ASSIST))
    }
}
