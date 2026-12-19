package com.shilapi.xcertplay.orchestration

/** Only the iPhone in the current wireless session may yield a factory profile. */
internal enum class FactoryAudioProfile(val action: String) {
    CALL("android.bluetooth.headsetclient.profile.action.CONNECTION_STATE_CHANGED"),
    MEDIA("android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED");

    companion object {
        fun reconnected(action: String?, connected: Boolean, sameDevice: Boolean): FactoryAudioProfile? =
            if (connected && sameDevice) entries.firstOrNull { it.action == action } else null

        fun shouldRequest(pending: Boolean, sameAddress: Boolean, recheck: Boolean): Boolean =
            !pending || (recheck && sameAddress)
    }
}
