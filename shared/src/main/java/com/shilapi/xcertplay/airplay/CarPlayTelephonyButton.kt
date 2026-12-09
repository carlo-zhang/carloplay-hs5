package com.shilapi.xcertplay.airplay

import android.view.KeyEvent

/** Hardware phone keys -> CarPlay Telephony HID selector indices. */
object CarPlayTelephonyButton {
    /** Telephony usage 0x20 (Hook Switch): the HS5 combined key answers or ends a call. */
    const val ANSWER_OR_END = 1

    /** Telephony usage 0x26 (Drop): terminate the current call. */
    const val HANG_UP = 3

    /** The HS5 factory Carlink app receives its combined phone button as KEYCODE_CALL (5). */
    fun forKeyCode(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_CALL -> ANSWER_OR_END
        KeyEvent.KEYCODE_ENDCALL -> HANG_UP
        else -> null
    }
}
