package com.shilapi.xcertplay.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPacketOrderTest {
    private val output = mutableListOf<Int>()
    private val order = MusicPacketOrder { _, sample -> output.add(sample) }

    private fun packet(sequence: Int, ms: Long, sample: Int = sequence, source: Int = 1) {
        val data = ByteArray(14)
        data[0] = 0x80.toByte()
        data[2] = (sequence ushr 8).toByte()
        data[3] = sequence.toByte()
        data[11] = source.toByte()
        order.offer(data, sample, ms * 1_000_000L)
    }

    @Test fun orderedFramesPassImmediatelyWithoutCopying() {
        val frame = ByteArray(14).apply { this[0] = 0x80.toByte() }
        var observed: ByteArray? = null
        val direct = MusicPacketOrder { bytes, _ -> observed = bytes }
        direct.offer(frame, 0, 0)
        assertSame(frame, observed)
        assertEquals(0, direct.pending)
    }

    @Test fun shortInversionAcrossSequenceWrapAndDuplicates() {
        packet(65534, 0)
        packet(0, 1)
        packet(0, 2)
        assertEquals(1, order.pending)
        packet(65535, 20)
        packet(65535, 21)
        packet(1, 22)
        assertEquals(listOf(65534, 65535, 0, 1), output)
        assertEquals(1L, order.reordered)
        assertEquals(2L, order.duplicates)
        assertEquals(0L, order.missing)
    }

    @Test fun gapExpiresWithoutMorePacketsOrADeadlineExtension() {
        packet(5, 0)
        packet(9, 10)
        packet(7, 35)
        order.tick(39_000_000)
        assertEquals(listOf(5), output)
        order.tick(40_000_000)
        packet(6, 41)
        packet(8, 42)
        assertEquals(listOf(5, 7, 9), output)
        assertEquals(2L, order.missing)
        assertEquals(2L, order.late)
        assertEquals(0, order.pending)
    }

    @Test fun continuousTrafficCannotHoldMissingFramesIndefinitely() {
        packet(0, 0)
        packet(2, 1)
        packet(3, 31)
        assertEquals(listOf(0, 2, 3), output)
        for (n in 5..99) {
            packet(n, 32)
            assertTrue(order.pending <= 8)
        }
        assertEquals(99, output.last())
        assertEquals(2L, order.missing)
    }

    @Test fun newSourceOrLargeJumpOrIdleRestartDoesNotDrainOldPendingPackets() {
        packet(100, 0)
        packet(102, 1)
        packet(1, 2, source = 2)
        packet(30000, 3, source = 2)
        packet(29990, 1500, source = 2)
        assertEquals(listOf(100, 1, 30000, 29990), output)
        assertEquals(3L, order.resets)
        assertEquals(0L, order.missing)
    }

    @Test fun stalePacketCannotResetAnActiveSourceOrClearPendingMusic() {
        packet(500, 0)
        packet(502, 10)
        packet(50, 12)
        packet(501, 17)
        assertEquals(listOf(500, 501, 502), output)
        assertEquals(0L, order.resets)
        assertEquals(1L, order.late)
    }

    @Test fun nonstandardHeaderOrFixedSequenceDoesNotSilenceMusic() {
        order.offer(ByteArray(13), 1, 0)
        order.offer(ByteArray(13), 2, 1)
        packet(0, 1, Int.MAX_VALUE)
        packet(0, 2, Int.MIN_VALUE)
        packet(0, 3, Int.MIN_VALUE + 1)
        assertEquals(listOf(1, 2, Int.MAX_VALUE, Int.MIN_VALUE, Int.MIN_VALUE + 1), output)
    }
}
