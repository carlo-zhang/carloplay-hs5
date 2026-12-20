package com.shilapi.xcertplay.hud

/** Firmware values other than the two documented states are treated as unavailable. */
internal fun positionLightOn(raw: Int?): Boolean? = when (raw) {
    0 -> false
    1 -> true
    else -> null
}
