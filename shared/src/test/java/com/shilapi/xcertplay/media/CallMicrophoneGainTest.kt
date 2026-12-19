package com.shilapi.xcertplay.media

import org.junit.Assert.*
import org.junit.Test

class CallMicrophoneGainTest {
    private fun scaled(sample: Int, gain: Int): Int {
        val pcm = byteArrayOf(sample.toByte(), (sample shr 8).toByte())
        CallMicrophoneGain.apply(pcm, gain)
        return (pcm[0].toInt() and 255) or (pcm[1].toInt() shl 8)
    }

    @Test fun offPreservesSamplesAndSilenceStaysSilent() {
        for (sample in listOf(-32768, -1, 0, 1, 32767)) assertEquals(sample, scaled(sample, 0))
        for (gain in CallMicrophoneGain.levels) assertEquals(0, scaled(0, gain))
    }

    @Test fun raisesQuietVoiceWithoutWrappingPeaks() {
        assertEquals(1995, scaled(1000, 6))
        assertEquals(-1995, scaled(-1000, 6))
        for (gain in listOf(3, 6, 9)) {
            var previous = -32000
            for (sample in -32768..32767) {
                val value = scaled(sample, gain)
                assertTrue(value in previous..32000)
                previous = value
            }
        }
    }
}
