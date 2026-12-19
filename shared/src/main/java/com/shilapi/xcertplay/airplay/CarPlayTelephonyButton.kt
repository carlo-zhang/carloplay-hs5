package com.shilapi.xcertplay.airplay

import android.view.KeyEvent

/** Hardware phone keys -> CarPlay Telephony HID selector indices. */
object CarPlayTelephonyButton {
    /** Hook Switch (0x20) answers a ringing call but toggles hold during a call on this HS5. */
    const val HOOK_SWITCH = 1

    /** Drop (0x26) is also sent by the working Qisi long press. */
    const val HANG_UP = 3

    fun forKeyCode(keyCode: Int, ringing: Boolean, active: Boolean): Int? = when (keyCode) {
        KeyEvent.KEYCODE_ENDCALL -> HANG_UP
        KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_HEADSETHOOK -> when {
            ringing -> HOOK_SWITCH
            active -> HANG_UP
            // An incoming iPhone call can precede both audio and Android ringtone mode.
            keyCode == KeyEvent.KEYCODE_CALL -> HOOK_SWITCH
            else -> null
        }
        else -> null
    }
}
