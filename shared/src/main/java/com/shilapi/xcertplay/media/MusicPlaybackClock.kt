package com.shilapi.xcertplay.media

/** Translate frames consumed by AudioTrack into the phone's 32-bit RTP sample clock.
 * The renderer owns all writes. Feedback reads the last published position without touching the track.
 */
internal class MusicPlaybackClock(val firstSample: Int) {
    private data class Anchor(val frame: Long, val sample: Int)
    private val jumps = ArrayDeque<Anchor>()
    private var base = firstSample
    private var nextSample = firstSample
    private var lastDecoded = firstSample
    private var written = 0L
    var played = 0L
        private set

    @Volatile var sampleTime = firstSample.toLong() and MASK
        private set
    @Volatile var mode = "waiting"
        private set

    /** Some decoders repeat timestamps or return zero. Continue at the next frame in that case. */
    fun decodedSample(sample: Int): Int {
        val repeat = written > 0 && sample == lastDecoded
        lastDecoded = sample
        return if (repeat || sample == 0) nextSample else sample
    }

    /** Store only discontinuities. A missing packet affects feedback when playback reaches the gap. */
    fun written(sample: Int, frames: Int) {
        if (frames <= 0) return
        if (sample != nextSample) {
            if (jumps.size == 256) {
                // A broken decoder timestamp must never grow an unbounded history.
                jumps.clear()
                base = sample - written.toInt()
            } else {
                jumps.addLast(Anchor(written, sample))
            }
        }
        written += frames
        nextSample = sample + frames
    }

    fun advance(rawHead: Int) {
        val delta = (rawHead.toLong() - played) and MASK
        if (delta > written - played) {
            // Transient backward reading after a route change. Keep the last valid sample.
            return
        }
        played += delta
        while (jumps.isNotEmpty() && jumps.first().frame <= played) {
            val jump = jumps.removeFirst()
            base = jump.sample - jump.frame.toInt()
        }
        sampleTime = (base.toLong() + played) and MASK
        if (played > 0 && mode != "head") mode = "head"
    }

    fun queuedMs(rate: Int): Long = (written - played) * 1000L / rate

    private companion object {
        const val MASK = 0xffff_ffffL
    }
}
