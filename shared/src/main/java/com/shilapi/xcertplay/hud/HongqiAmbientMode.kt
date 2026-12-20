package com.shilapi.xcertplay.hud

/** Main thread only. Keep the saved factory mode until a restore actually succeeds. */
internal class HongqiAmbientMode {
    interface Device {
        fun musicMode(): Boolean?
        fun setMusicMode(enabled: Boolean): Boolean
        fun setPlayback(playing: Boolean): Boolean
    }

    private var original: Boolean? = null
    private var playbackPending = false
    @Volatile var applied = false
        private set

    fun disconnected() {
        // Reapply after binding, but never replace the original with the mode we requested.
        applied = false
    }

    fun apply(enable: Boolean, target: Device): Boolean {
        if (!enable) return restore(target)
        if (applied) return true
        if (original == null) original = target.musicMode() ?: return false
        if (!target.setMusicMode(true)) {
            restore(target)
            return false
        }
        playbackPending = true
        if (!target.setPlayback(true)) {
            restore(target)
            return false
        }
        applied = true
        return true
    }

    private fun restore(target: Device): Boolean {
        val previous = original ?: return true
        applied = false
        if (playbackPending && target.setPlayback(false)) playbackPending = false
        val restored = target.setMusicMode(previous) && !playbackPending
        if (restored) original = null
        return restored
    }

    companion object {
        /** Bridge short playback gaps, but never defer a voice interruption or disconnect. */
        fun holdMs(wasPlaying: Boolean, playing: Boolean, immediateStop: Boolean) =
            if (wasPlaying && !playing && !immediateStop) 1200L else 0L
    }
}
