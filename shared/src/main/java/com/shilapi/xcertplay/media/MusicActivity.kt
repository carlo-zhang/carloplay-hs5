package com.shilapi.xcertplay.media

/**
 * Match audible PCM to the playback head. A fixed ring holds one flag per 20 ms,
 * so prebuffering does not turn the lights on and no audio is retained.
 * A single music renderer owns this object.
 */
internal class MusicActivity(sampleRate: Int, private val frameBytes: Int) {
    private val window = (sampleRate / 50).coerceAtLeast(1)
    private val audible = BooleanArray(128) // 2.56 s, longer than the largest supported audio buffer
    private var written = 0L
    private var played = 0L
    private var peaks = 0
    private var loudWindows = 0
    private var quietWindows = 0
    private var lastProgressMs = 0L
    var active = false
        private set

    /** Inspect a small subset of little-endian signed stereo/mono samples in accepted writes. */
    fun written(data: ByteArray, offset: Int, frames: Int) {
        var consumed = 0
        while (consumed < frames) {
            val inWindow = (written % window).toInt()
            val count = minOf(frames - consumed, window - inWindow)
            var index = offset + consumed * frameBytes
            val limit = index + count * frameBytes
            while (index < limit && peaks < MIN_PEAKS) {
                var channel = 0
                while (channel < frameBytes) {
                    val pos = index + channel
                    val sample = (data[pos].toInt() and 255) or (data[pos + 1].toInt() shl 8)
                    if (sample !in -96..96) {
                        peaks++
                        break
                    }
                    channel += 2
                }
                index += frameBytes * 7
            }
            if (inWindow + count == window) {
                audible[((written / window) % audible.size).toInt()] = peaks >= MIN_PEAKS
                peaks = 0
            }
            written += count
            consumed += count
        }
    }

    /** If the firmware cannot report its head, use successful writes only after play(). */
    fun playing(playedFrames: Long?, started: Boolean, nowMs: Long): Boolean {
        val end = (playedFrames ?: written).coerceIn(0, written) / window
        if (end - played > audible.size) {
            played = end - audible.size
            reset()
        }
        if (started && end > played) {
            lastProgressMs = nowMs
            while (played < end) {
                if (audible[(played % audible.size).toInt()]) {
                    quietWindows = 0
                    if (++loudWindows >= 3) active = true
                } else {
                    loudWindows = 0
                    if (++quietWindows >= 5) active = false
                }
                played++
            }
        } else if (!started || nowMs - lastProgressMs >= 100L) {
            reset()
        }
        return active
    }

    private fun reset() {
        active = false
        loudWindows = 0
        quietWindows = 0
    }

    private companion object {
        const val MIN_PEAKS = 4
    }
}
