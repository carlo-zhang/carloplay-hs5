package com.shilapi.xcertplay.media

import org.junit.Assert.*
import org.junit.Test

class MusicPlaybackClockTest {
    @Test fun feedbackReflectsConsumedFramesAndFreezesDuringRefill() {
        val clock = MusicPlaybackClock(700)
        clock.written(700, 24000)
        clock.advance(0)
        assertEquals("waiting", clock.mode)
        assertEquals(700L, clock.sampleTime)
        assertEquals(500L, clock.queuedMs(48000))
        clock.advance(24000)
        assertEquals("head", clock.mode)
        assertEquals(24700L, clock.sampleTime)
        clock.written(24700, 4800)
        clock.advance(24000)
        assertEquals(24700L, clock.sampleTime)
        assertEquals(100L, clock.queuedMs(48000))
    }

    @Test fun lossIsReportedWhenOutputReachesItAndNotWhenQueued() {
        val clock = MusicPlaybackClock(10)
        clock.written(10, 1024)
        clock.written(2058, 1024)
        clock.advance(900)
        assertEquals(910L, clock.sampleTime)
        clock.advance(1024)
        assertEquals(2058L, clock.sampleTime)
        clock.advance(1100)
        assertEquals(2134L, clock.sampleTime)
        clock.advance(0)
        clock.advance(3000)
        assertEquals(2134L, clock.sampleTime)
    }

    @Test fun zeroOrRepeatedCodecTimestampDoesNotRewindTheMusicClock() {
        val clock = MusicPlaybackClock(3000)
        for (timestamp in listOf(0, 4024, 4024, 0, 0, 8120)) {
            clock.written(clock.decodedSample(timestamp), 1024)
        }
        clock.advance(3 * 1024)
        assertEquals(6072L, clock.sampleTime)
        clock.advance(6 * 1024)
        assertEquals(9144L, clock.sampleTime)
    }

    @Test fun trackHeadAndRtpWrapIndependently() {
        val clock = MusicPlaybackClock(-10)
        clock.written(-10, 1024)
        clock.advance(11)
        assertEquals(1L, clock.sampleTime)
        repeat(4) { i ->
            val frames = 1 shl 30
            clock.written(1014 + i * frames, frames)
            clock.advance(1024 + (i + 1) * frames)
        }
        assertEquals(1014L, clock.sampleTime)
        assertEquals(0L, clock.queuedMs(44100))
    }

    @Test fun reorderAndLossAcrossTwoSequenceWrapsPreservePlaybackTime() {
        val start = -1024
        val clock = MusicPlaybackClock(start)
        var next = 0
        val order = MusicPacketOrder { _, sample ->
            if (next == 3000) next++
            assertEquals(start + next * 1024, sample)
            clock.written(sample, 1024)
            next++
        }
        fun packet(seq: Int, ms: Long) {
            val raw = ByteArray(16)
            raw[0] = 0x80.toByte()
            raw[2] = (seq ushr 8).toByte()
            raw[3] = seq.toByte()
            order.offer(raw, start + seq * 1024, ms * 1_000_000L)
        }
        for (i in 0 until 132000 step 2) {
            val time = i * 21L
            if (i == 3000) {
                packet(i + 1, time)
            } else if (i % 200 == 10) {
                packet(i + 1, time)
                packet(i, time + 15)
                packet(i, time + 16)
            } else {
                packet(i, time)
                packet(i + 1, time + 20)
            }
            if (i > 24) clock.advance((i - 24) * 1024)
        }
        clock.advance(131999 * 1024)
        assertEquals(132000, next)
        assertEquals(660L, order.duplicates)
        assertEquals(660L, order.reordered)
        assertEquals(1L, order.missing)
        assertEquals(132000L * 1024 - 1024, clock.sampleTime)
    }
}
