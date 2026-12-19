package com.shilapi.xcertplay.media

/** PCM16 gain before the telephony encoder. Keep a little headroom and soften loud peaks. */
object CallMicrophoneGain {
    val levels = listOf(0, 3, 6, 9)
    const val DEFAULT_DB = 6
    fun sanitize(db: Int): Int = db.takeIf { it in levels } ?: DEFAULT_DB

    internal fun apply(frame: ByteArray, db: Int) {
        val multiplier = when (db) {
            3 -> 1446
            6 -> 2043
            9 -> 2886
            else -> return
        }
        var i = 0
        while (i + 1 < frame.size) {
            val sample = (frame[i].toInt() and 255) or (frame[i + 1].toInt() shl 8)
            val level = (kotlin.math.abs(sample) * multiplier + 512) shr 10
            // A continuous soft knee above 24000 avoids wrapping or hard clipping.
            val excess = level - 24000
            val limited = if (excess <= 0) level else 24000 + excess * 8000 / (excess + 8000)
            val out = if (sample < 0) -limited else limited
            frame[i] = out.toByte()
            frame[i + 1] = (out shr 8).toByte()
            i += 2
        }
    }
}
