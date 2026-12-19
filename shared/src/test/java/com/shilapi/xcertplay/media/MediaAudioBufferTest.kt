package com.shilapi.xcertplay.media

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaAudioBufferTest {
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
        assertEquals(57_600, MediaAudioBuffer.plan(true, 48_000, 2, 7_680, mediaMillis = 42).startBytes)
    }

    @Test
    fun `start level stays below a smaller granted buffer`() {
        assertEquals(98_000, MediaAudioBuffer.startBytesFor(192_000, 100_000, 2_048 - 48))
        assertEquals(57_600, MediaAudioBuffer.startBytesFor(57_600, 134_400, 2_048))
        assertEquals(57_600, MediaAudioBuffer.startBytesFor(57_600, 0, 2_048))
    }

    @Test fun repeatedMusicDrainsUseHeadroomAndStablePlaybackResetsIt() {
        val target = PlaybackBufferTarget(AudioChannel.MEDIA, 192000, 57600, 96000, 2048)
        assertEquals(57600, target.startBytes())
        assertEquals(67200, target.onDrain(0))
        assertEquals(76800, target.onDrain(1_000_000_000L))
        assertEquals(86400, target.onDrain(2_000_000_000L))
        assertEquals(86400, target.onDrain(3_000_000_000L))
        assertEquals(57600, target.onDrain(34_000_000_000L))
        assertEquals(512, MediaAudioBuffer.startBytesFor(4096, 1024, 2048))
    }

    @Test fun voicePromptsAndCallsHaveIndependentShortDeadlines() {
        val nav = PlaybackBufferTarget(AudioChannel.NAVIGATION, 32000, 4096, 16384, 2048)
        val phone = PlaybackBufferTarget(AudioChannel.PHONE, 32000, 4096, 16384, 2048)
        assertEquals(1920, nav.startBytes())
        assertEquals(60_000_000L, nav.tailWaitNs)
        assertEquals(1280, phone.onDrain(0))
        assertEquals(40_000_000L, phone.tailWaitNs)
    }
}
