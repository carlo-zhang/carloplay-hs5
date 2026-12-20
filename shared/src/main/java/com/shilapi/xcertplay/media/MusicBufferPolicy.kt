package com.shilapi.xcertplay.media

/** Render-thread policy. A new target never forces a pause or discards queued PCM. */
internal class MusicBufferPolicy {
    var targetMs = MediaAudioBuffer.DEFAULT_MILLIS
        private set
    private var stableWindows = 0

    /** Called once per five-second stats window. Long silence can be a call or user pause. */
    fun observe(packets: Int, maxGapMs: Long) {
        if (packets == 0 || maxGapMs >= IDLE_MS) {
            stableWindows = 0
        } else if (maxGapMs >= targetMs - 150) {
            val withMargin = ((maxGapMs.toInt() + 150 + 99) / 100) * 100
            targetMs = maxOf(targetMs, withMargin).coerceAtMost(MAX_MS)
            stableWindows = 0
        } else if (maxGapMs < targetMs - 250 && packets >= 50) {
            if (++stableWindows >= 6) {
                targetMs = (targetMs - 100).coerceAtLeast(MIN_MS)
                stableWindows = 0
            }
        } else {
            stableWindows = 0
        }
    }

    /** Wait for the next packet to distinguish a brief outage from a long intentional pause. */
    fun resume(gapMs: Long) {
        stableWindows = 0
        if (gapMs >= IDLE_MS) {
            targetMs = MediaAudioBuffer.DEFAULT_MILLIS
        } else {
            targetMs = (targetMs + 100).coerceAtMost(MAX_MS)
            observe(1, gapMs)
        }
    }

    fun requestedFrames(rate: Int, capacity: Int): Int =
        ((targetMs + 60) * rate / 1000).coerceAtMost(capacity)

    companion object {
        const val MAX_MS = 1000
        private const val MIN_MS = 300
        private const val IDLE_MS = 1500L
    }
}
