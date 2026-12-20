package com.shilapi.xcertplay.media

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicFrameTest {
    @Test fun writesExpectedStereoHeaderAndOnlyTheRtpPayload() {
        val input = ByteBuffer.allocateDirect(10)
        val packet = ByteArray(12) { 99 } + byteArrayOf(1, 2, 3)
        assertEquals(10, MediaCodecSupport.writeMusicAac(input, packet, 48000, 2))
        val expected = byteArrayOf(-1, -15, 0x4c, -128, 1, 0x5f, -4, 1, 2, 3)
        input.flip()
        assertArrayEquals(expected, ByteArray(10).also { input.get(it) })
    }

    @Test fun directWritesMatchAdtsFramesAcrossLengthBoundariesAndSampleRates() {
        for (size in listOf(1, 8, 1024, 2040, 2041, 4084, 8184)) {
            val payload = ByteArray(size) { it.toByte() }
            val packet = ByteArray(12) + payload
            for (rate in listOf(44100, 48000)) {
                val expected = MediaCodecSupport.adtsFrame(payload, rate, 2)
                val input = ByteBuffer.allocate(3 + expected.size)
                input.position(3)
                assertEquals(expected.size, MediaCodecSupport.writeMusicAac(input, packet, rate, 2))
                assertEquals(input.capacity(), input.position())
                assertArrayEquals(ByteArray(3) + expected, input.array())
            }
        }
    }

    @Test fun rejectsEmptyOversizedOrTruncatedFramesBeforeWritingAnyBytes() {
        val input = ByteBuffer.allocate(8200)
        input.position(4)
        for (size in listOf(0, 11, 12, 12 + 8185)) {
            assertEquals(0, MediaCodecSupport.writeMusicAac(input, ByteArray(size), 48000, 2))
        }
        input.limit(11)
        assertEquals(0, MediaCodecSupport.writeMusicAac(input, ByteArray(13), 48000, 2))
        assertEquals(4, input.position())
        assertArrayEquals(ByteArray(input.capacity()), input.array())
    }
}
