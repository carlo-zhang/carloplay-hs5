package com.shilapi.xcertplay.media

/**
 * Jitter buffer for streams mapped to the media channel. Wireless CarPlay delivers audio over the same Wi-Fi link as
 * video; radio gaps of several hundred milliseconds are normal, so music needs a buffer that
 * outlasts them. Calls, Siri and navigation prompts keep the small low-latency buffer.
 */
object MediaAudioBuffer {
    const val DEFAULT_MILLIS = 500
    const val AUTO = 0
    val presets = listOf(AUTO, 300, DEFAULT_MILLIS, 1000)

    private const val HEADROOM_MILLIS = 200 // room above the start level so bursts after a gap fit
    private const val MIN_TRACK_BUFFER_BYTES = 16 * 1024
    private const val MIN_START_BUFFER_BYTES = 4 * 1024

    fun sanitize(millis: Int): Int = millis.takeIf { it in presets } ?: DEFAULT_MILLIS

    /** Drain pending output before retrying the same music packet. Bound the wait on a stalled codec. */
    internal inline fun decoderInput(isMusic: Boolean, dequeue: () -> Int, drain: () -> Unit): Int {
        val first = dequeue()
        if (first >= 0 || !isMusic) return first
        repeat(2) {
            drain()
            val next = dequeue()
            if (next >= 0) return next
        }
        return first
    }

    data class Plan(val trackBufferBytes: Int, val startBytes: Int)

    /** AudioTrack capacity and the amount to queue before play() for one output stream. */
    fun plan(isMedia: Boolean, sampleRate: Int, channels: Int, minBufferBytes: Int, mediaMillis: Int): Plan {
        val lowLatency = Plan(
            trackBufferBytes = maxOf(minBufferBytes * 4, MIN_TRACK_BUFFER_BYTES),
            startBytes = maxOf(minBufferBytes, MIN_START_BUFFER_BYTES),
        )
        if (!isMedia) return lowLatency
        val bytesPerSecond = sampleRate.toLong() * channels.coerceIn(1, 2) * 2
        val initial = if (mediaMillis == AUTO) DEFAULT_MILLIS else sanitize(mediaMillis)
        val maximum = if (mediaMillis == AUTO) MusicBufferPolicy.MAX_MS else initial
        val start = (bytesPerSecond * initial / 1000).toInt()
        val capacity = (bytesPerSecond * (maximum + HEADROOM_MILLIS) / 1000).toInt()
        return Plan(
            trackBufferBytes = maxOf(capacity, lowLatency.trackBufferBytes),
            startBytes = maxOf(start, lowLatency.startBytes),
        )
    }

    /**
     * The device may grant a smaller AudioTrack than requested. Writes block while the track is
     * paused and full, so the start level must stay below the real capacity or play() never runs.
     */
    fun startBytesFor(plannedStartBytes: Int, actualCapacityBytes: Int, writeChunkBytes: Int): Int {
        if (actualCapacityBytes <= 0) return plannedStartBytes
        val headroom = minOf(writeChunkBytes, actualCapacityBytes / 2)
        return minOf(plannedStartBytes, actualCapacityBytes - headroom)
    }

    internal fun playbackStartBytes(channel: AudioChannel, bytesPerSecond: Int, planned: Int,
        capacity: Int, chunk: Int): Int {
        val level = when (channel) {
            AudioChannel.MEDIA, AudioChannel.NAVIGATION -> planned
            AudioChannel.PHONE, AudioChannel.ASSISTANT -> minOf(planned, bytesPerSecond * 40 / 1000)
        }
        return startBytesFor(level, capacity, chunk)
    }

    internal fun tailWaitNs(channel: AudioChannel): Long = when (channel) {
        AudioChannel.MEDIA -> 500_000_000L
        AudioChannel.NAVIGATION -> 60_000_000L
        else -> 40_000_000L
    }
}
