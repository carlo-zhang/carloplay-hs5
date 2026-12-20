package com.shilapi.xcertplay.media

import org.junit.Assert.*
import org.junit.Test

class MusicBufferPolicyTest {
    @Test fun automaticBufferStartsAt500WithRoomToGrowAndHonoursSmallTracks() {
        val auto = MediaAudioBuffer.plan(true, 48000, 2, 7680, MediaAudioBuffer.AUTO)
        assertEquals(96000, auto.startBytes)
        assertTrue(auto.trackBufferBytes >= 192000)
        assertEquals(9600, MusicBufferPolicy().requestedFrames(48000, 9600))
        assertEquals(26880, MusicBufferPolicy().requestedFrames(48000, 57600))
        val voice = MediaAudioBuffer.plan(false, 16000, 1, 1280, MediaAudioBuffer.AUTO)
        assertEquals(MediaAudioBuffer.plan(false, 16000, 1, 1280, 300), voice)
    }

    @Test fun sparseOrPausedTrafficCannotShrinkBuffer() {
        val policy = MusicBufferPolicy()
        repeat(30) {
            policy.observe(1, 12)
            policy.observe(0, 0)
        }
        assertEquals(500, policy.targetMs)
        policy.observe(200, 720)
        assertEquals(900, policy.targetMs)
        policy.resume(5000)
        assertEquals(500, policy.targetMs)
    }

    @Test fun shortOutageRaisesTargetAndRecoveryIsGradual() {
        val policy = MusicBufferPolicy()
        policy.resume(550)
        assertEquals(700, policy.targetMs)
        repeat(5) { policy.observe(220, 28) }
        assertEquals(700, policy.targetMs)
        policy.observe(220, 29)
        assertEquals(600, policy.targetMs)
        repeat(150) { policy.observe(220, 29) }
        assertEquals(300, policy.targetMs)
        repeat(100) { policy.resume(1199) }
        assertEquals(1000, policy.targetMs)
    }

    @Test fun stableWifiAndBurstsStayWithinBoundsOverLongSessions() {
        val policy = MusicBufferPolicy()
        repeat(2160) { i ->
            val gap = when (i % 120) {
                0 -> 650L
                1 -> 430L
                else -> 22L
            }
            policy.observe(230, gap)
            assertTrue(policy.targetMs in 300..1000)
            assertTrue(policy.requestedFrames(44100, 16384) in 1..16384)
        }
    }
}
