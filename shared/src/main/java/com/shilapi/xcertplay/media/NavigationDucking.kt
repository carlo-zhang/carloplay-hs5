package com.shilapi.xcertplay.media

/** One envelope per session. The existing media worker samples it even when its packet queue is idle. */
internal class NavigationDucking(percent: Int, private val report: (String) -> Unit = {}) {
    private var percent = percent.coerceIn(1, 100)
    private var holdUntil = Long.MIN_VALUE
    private var from = 1f
    private var target = 1f
    private var startedAt = 0L
    private var duration = 1L

    @Synchronized
    fun configure(percent: Int, now: Long) {
        this.percent = percent.coerceIn(1, 100)
        update(now)
    }

    /** A silent/open guidance stream must not keep music quiet. Overlapping prompts extend one deadline. */
    @Synchronized
    fun guidance(now: Long, queuedMs: Long) {
        if (now >= holdUntil) update(now)
        holdUntil = maxOf(holdUntil, now + queuedMs.coerceIn(0, MAX_QUEUED_MS) + HOLD_MS)
        update(now)
    }

    @Synchronized
    fun gain(now: Long): Float {
        update(now)
        return value(now)
    }

    private fun update(now: Long) {
        val next = if (now < holdUntil) percent / 100f else 1f
        if (next == target) return
        // Release from the actual deadline even if music was stopped during the prompt.
        val start = if (now >= holdUntil && target < 1f) holdUntil else now
        from = value(start)
        target = next
        startedAt = start
        duration = if (next < from) ATTACK_MS else RELEASE_MS
        report("Audio: navigation duck musicPercent=${if (next == 1f) 100 else percent} rampMs=$duration")
    }

    private fun value(now: Long): Float {
        val elapsed = (now - startedAt).coerceAtLeast(0)
        if (elapsed >= duration) return target
        return from + (target - from) * elapsed / duration
    }

    companion object {
        private const val ATTACK_MS = 120L
        private const val HOLD_MS = 450L
        private const val RELEASE_MS = 400L
        private const val MAX_QUEUED_MS = 1000L

        // Decoders and the wired PCM byte swap both deliver signed little-endian 16-bit samples.
        fun audible(data: ByteArray, offset: Int, count: Int): Boolean {
            var i = offset
            while (i + 1 < offset + count) {
                val sample = (data[i].toInt() and 255) or (data[i + 1].toInt() shl 8)
                if (sample !in -96..96) return true
                i += 2
            }
            return false
        }

        fun volume(channel: AudioChannel, focus: Float, music: Float): Float =
            if (channel == AudioChannel.MEDIA) minOf(focus, music) else focus
    }
}
