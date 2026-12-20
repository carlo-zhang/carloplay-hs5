package com.shilapi.xcertplay.media

import org.junit.Assert.*
import org.junit.Test

class MusicActivityTest {
    private val window = 960
    private val music = MusicActivity(48_000, 4)
    private val sound = ByteArray(window * 4) { if (it % 4 == 3) -2 else 0 }
    private val silence = ByteArray(window * 4)

    @Test fun musicWaitsForAudibleFramesToPlayAndIgnoresPrefill() {
        repeat(3) { music.written(silence, 0, window) }
        repeat(6) { music.written(sound, 0, window) }
        assertFalse(music.playing(0, false, 0))
        assertFalse(music.playing(0, true, 10))
        assertFalse(music.playing(5L * window, true, 110))
        assertTrue(music.playing(6L * window, true, 130))
    }

    @Test fun nearSilenceClicksAndShortBurstsDoNotStartMusic() {
        val noise = ByteArray(window * 4) { if (it % 2 == 0) 96 else 0 }
        noise[3] = 32
        repeat(8) { music.written(noise, 0, window) }
        repeat(2) { music.written(sound, 0, window) }
        repeat(2) { music.written(silence, 0, window) }
        assertFalse(music.playing(12L * window, true, 240))
    }

    @Test fun quietPassagesPauseAndProlongedSilenceAreDistinct() {
        repeat(4) { music.written(sound, 0, window) }
        repeat(5) { music.written(silence, 0, window) }
        assertTrue(music.playing(4L * window, true, 80))
        assertTrue(music.playing(8L * window, true, 160))
        assertFalse(music.playing(9L * window, true, 180))
        repeat(3) { music.written(sound, 0, window) }
        assertTrue(music.playing(12L * window, true, 240))
        assertFalse(music.playing(12L * window, false, 250))
    }

    @Test fun fallbackUsesProgressOnlyAfterPlaybackAndExpiresWhenWritesStop() {
        repeat(4) { music.written(sound, 0, window) }
        assertFalse(music.playing(null, false, 0))
        assertTrue(music.playing(null, true, 100))
        assertTrue(music.playing(null, true, 190))
        assertFalse(music.playing(null, true, 200))
        assertFalse(music.playing(null, true, 400))
    }

    @Test fun monoWithPartialWritesAndLongPlaybackReusesBoundedHistory() {
        val mono = MusicActivity(44_100, 2)
        val frames = 882
        val data = ByteArray(frames * 2 + 6) { if (it >= 6 && it % 2 == 1) 5 else 0 }
        repeat(1024) { idx ->
            mono.written(data, 6, 300)
            mono.written(data, 606, frames - 300)
            assertEquals(idx >= 2, mono.playing((idx + 1L) * frames, true, 20L * idx))
        }
    }

    @Test fun staleHeadExpiresEvenAsMoreMusicQueues() {
        repeat(10) { music.written(sound, 0, window) }
        assertTrue(music.playing(5L * window, true, 100))
        assertFalse(music.playing(5L * window, true, 210))
        assertTrue(music.playing(10L * window, true, 300))
    }
}
