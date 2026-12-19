package com.shilapi.xcertplay.orchestration

import org.junit.Assert.*
import org.junit.Test

class FactoryAudioProfileTest {
    @Test fun onlyCurrentPhoneConnectionsTriggerTheMatchingProfile() {
        for (profile in FactoryAudioProfile.entries) {
            assertEquals(profile, FactoryAudioProfile.reconnected(profile.action, true, true))
            assertNull(FactoryAudioProfile.reconnected(profile.action, true, false))
            assertNull(FactoryAudioProfile.reconnected(profile.action, false, true))
        }
        assertNull(FactoryAudioProfile.reconnected("unrelated", true, true))
    }

    @Test fun samePhoneCanReconnectWithoutReplacingAnotherPhonesPendingRestore() {
        assertTrue(FactoryAudioProfile.shouldRequest(false, false, false))
        assertFalse(FactoryAudioProfile.shouldRequest(true, true, false))
        assertTrue(FactoryAudioProfile.shouldRequest(true, true, true))
        assertFalse(FactoryAudioProfile.shouldRequest(true, false, true))
    }
}
