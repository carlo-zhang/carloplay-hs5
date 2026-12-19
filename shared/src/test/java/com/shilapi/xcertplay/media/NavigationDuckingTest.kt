package com.shilapi.xcertplay.media

import org.junit.Assert.*
import org.junit.Test

class NavigationDuckingTest {
    @Test fun musicRampsDownAndBackUpEvenWithoutAStreamStop() {
        val events = mutableListOf<String>()
        val duck = NavigationDucking(30, events::add)
        assertEquals(1f, duck.gain(999))
        duck.guidance(1000, 100)
        assertEquals(1f, duck.gain(1000))
        assertEquals(0.65f, duck.gain(1060), 0.001f)
        assertEquals(0.3f, duck.gain(1120))
        assertEquals(0.3f, duck.gain(1550))
        assertEquals(0.65f, duck.gain(1750), 0.001f)
        assertEquals(1f, duck.gain(1950))
        assertEquals(2, events.size)
    }

    @Test fun repeatedOrOverlappingSpeechKeepsTheLongestTail() {
        val events = mutableListOf<String>()
        val duck = NavigationDucking(10, events::add)
        duck.guidance(0, 200)
        duck.guidance(100, 0)
        assertEquals(0.1f, duck.gain(645))
        duck.guidance(646, 40)
        assertEquals(0.1f, duck.gain(1100))
        assertEquals(1, events.size)
        assertEquals(1f, duck.gain(1600))
    }

    @Test fun nextPromptDuringRecoveryStartsAtCurrentGain() {
        val duck = NavigationDucking(50)
        duck.guidance(0, 0)
        val recovering = duck.gain(650)
        assertEquals(0.75f, recovering, 0.001f)
        duck.guidance(650, 0)
        assertEquals(recovering, duck.gain(650))
        assertEquals(0.5f, duck.gain(770))
        assertEquals(1f, duck.gain(3000))
    }

    @Test fun silentPcmAndUnwrittenPartsOfTheBufferDoNotTriggerDucking() {
        val bytes = byteArrayOf(0, 127, 0, 0, -1, -1, 0, -128)
        assertFalse(NavigationDucking.audible(bytes, 2, 4))
        assertFalse(NavigationDucking.audible(bytes, 2, 0))
        assertTrue(NavigationDucking.audible(bytes, 0, 2))
        assertTrue(NavigationDucking.audible(bytes, 6, 2))
    }

    @Test fun noStaleGainWhenMusicArrivesLateOrPlaybackHeadStalls() {
        val duck = NavigationDucking(30)
        duck.guidance(0, 999999)
        assertEquals(1f, duck.gain(1900))
        duck.guidance(2000, 0)
        assertEquals(0.3f, duck.gain(2200))
        duck.guidance(4000, 0)
        assertEquals(1f, duck.gain(4000))
    }

    @Test fun changingOrDisablingMidPromptIsSmooth() {
        val duck = NavigationDucking(100)
        duck.guidance(0, 50)
        assertEquals(1f, duck.gain(130))
        duck.configure(70, 150)
        assertEquals(0.7f, duck.gain(270))
        duck.configure(100, 300)
        assertEquals(0.7f, duck.gain(300))
        assertEquals(1f, duck.gain(700))
        duck.guidance(800, 0)
        assertEquals(1f, duck.gain(1000))
    }

    @Test fun onlyMusicIsLoweredAndExistingFocusLossIsRespected() {
        assertEquals(0.3f, NavigationDucking.volume(AudioChannel.MEDIA, 1f, 0.3f))
        assertEquals(0.2f, NavigationDucking.volume(AudioChannel.MEDIA, 0.2f, 0.3f))
        assertEquals(0.2f, NavigationDucking.volume(AudioChannel.MEDIA, 0.2f, 1f))
        for (channel in listOf(AudioChannel.PHONE, AudioChannel.NAVIGATION, AudioChannel.ASSISTANT)) {
            assertEquals(1f, NavigationDucking.volume(channel, 1f, 0.3f))
        }
    }
}
