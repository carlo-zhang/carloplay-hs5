package com.shilapi.xcertplay.media

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAudioBufferTest {
    @Test fun musicWaitsForDecoderWithoutRetryingVoice() {
        var drains = 0
        val attempts = listOf(-1, -1, 4).iterator()
        assertEquals(4, MediaAudioBuffer.decoderInput(true, attempts::next) { drains++ })
        assertEquals(2, drains)
        assertEquals(-1, MediaAudioBuffer.decoderInput(false, { -1 }) { drains++ })
        assertEquals(2, drains)
        assertEquals(0, MediaAudioBuffer.decoderInput(true, { 0 }) { drains++ })
        assertEquals(2, drains)
    }

    @Test fun stalledMusicDecoderDoesNotWaitForever() {
        var attempts = 0
        assertEquals(-1, MediaAudioBuffer.decoderInput(true, { attempts++; -1 }) {})
        assertEquals(3, attempts)
    }

    @Test fun musicDefaultAbsorbsLongerGapsAndKeepsExplicitPresets() {
        assertEquals(500, MediaAudioBuffer.DEFAULT_MILLIS)
        for (ms in listOf(300, 500, 1000)) {
            assertEquals(ms * 192, MediaAudioBuffer.plan(true, 48000, 2, 7680, ms).startBytes)
        }
    }

    @Test
    fun `music buffers the chosen delay plus headroom`() {
        // 48 kHz stereo 16-bit = 192 000 bytes/s.
        val plan = MediaAudioBuffer.plan(true, 48_000, 2, minBufferBytes = 7_680, mediaMillis = 500)
        assertEquals(96_000, plan.startBytes)
        assertEquals(134_400, plan.trackBufferBytes)
    }

    @Test
    fun `all streams mapped to media receive the music buffer`() {
        val selection = AudioChannelMapper.map(
            "compatibility", 100, AudioChannelMappingMode.AUTOMOTIVE_BUS,
        )
        val plan = MediaAudioBuffer.plan(selection.channel == AudioChannel.MEDIA,
            48_000, 2, minBufferBytes = 7_680, mediaMillis = 500)
        assertEquals(96_000, plan.startBytes)
    }

    @Test
    fun `calls and prompts keep the low-latency buffer`() {
        val plan = MediaAudioBuffer.plan(false, 16_000, 1, minBufferBytes = 1_280, mediaMillis = 1000)
        assertEquals(4 * 1024, plan.startBytes)
        assertEquals(16 * 1024, plan.trackBufferBytes)
        val guidance = AudioChannelMapper.map("default", 100, AudioChannelMappingMode.AUTOMOTIVE_BUS)
        assertEquals(plan, MediaAudioBuffer.plan(guidance.channel == AudioChannel.MEDIA,
            16_000, 1, minBufferBytes = 1_280, mediaMillis = 1000))
    }

    @Test
    fun `unknown delay falls back to the default`() {
        assertEquals(MediaAudioBuffer.DEFAULT_MILLIS, MediaAudioBuffer.sanitize(250))
        assertEquals(96_000, MediaAudioBuffer.plan(true, 48_000, 2, 7_680, mediaMillis = 42).startBytes)
    }

    @Test
    fun `start level stays below a smaller granted buffer`() {
        assertEquals(98_000, MediaAudioBuffer.startBytesFor(192_000, 100_000, 2_048 - 48))
        assertEquals(57_600, MediaAudioBuffer.startBytesFor(57_600, 134_400, 2_048))
        assertEquals(57_600, MediaAudioBuffer.startBytesFor(57_600, 0, 2_048))
    }

    @Test fun mediaAndNavigationKeepOriginalStartLevelsAndPhoneKeepsShortBuffer() {
        fun start(channel: AudioChannel) = MediaAudioBuffer.playbackStartBytes(channel, 32000, 4096, 16384, 2048)
        assertEquals(4096, start(AudioChannel.MEDIA))
        assertEquals(4096, start(AudioChannel.NAVIGATION))
        assertEquals(1280, start(AudioChannel.PHONE))
        assertEquals(60_000_000L, MediaAudioBuffer.tailWaitNs(AudioChannel.NAVIGATION))
        assertEquals(40_000_000L, MediaAudioBuffer.tailWaitNs(AudioChannel.PHONE))
        assertEquals(512, MediaAudioBuffer.startBytesFor(4096, 1024, 2048))
    }
}
