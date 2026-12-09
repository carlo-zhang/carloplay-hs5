package com.shilapi.xcertplay.orchestration

import com.shilapi.xcertplay.airplay.AirPlayListenerIdentity
import com.shilapi.xcertplay.airplay.AirPlayTcpAccepted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstTcpWatchdogTest {
    private var now = 0L
    private var deadline: Long? = null
    private var timer: (() -> Unit)? = null
    private var failures = 0
    private val identity = AirPlayListenerIdentity(7)

    private fun watchdog() = FirstTcpWatchdog(
        identity,
        { delay, action ->
            deadline = now + delay
            timer = action
            { deadline = null }
        },
        { failures++ },
        { now * 1_000_000 },
    )

    private fun event(owner: AirPlayListenerIdentity = identity, internal: Boolean = false) =
        AirPlayTcpAccepted(owner, internal, now * 1_000_000)

    @Test fun startArmsOneFixedDeadline() {
        val watch = watchdog()
        assertNull(timer)
        watch.startSessionSent(0)
        now = 20_000
        watch.startSessionSent(now * 1_000_000)
        assertEquals(30_000L, deadline)
        now = 30_000
        timer!!()
        assertEquals(1, failures)
        assertTrue(watch.terminated)
    }

    @Test fun externalAcceptCancelsTimeout() {
        val watch = watchdog()
        watch.startSessionSent(0)
        now = 10_000
        assertTrue(watch.accepted(event()))
        now = 30_000
        timer!!()
        assertEquals(0, failures)
        assertFalse(watch.terminated)
    }

    @Test fun internalAndOldGenerationConnectionsDoNotCancelTimeout() {
        val watch = watchdog()
        watch.startSessionSent(0)
        assertFalse(watch.accepted(event(internal = true)))
        assertFalse(watch.accepted(event(AirPlayListenerIdentity(6))))
        now = 30_000
        timer!!()
        assertEquals(1, failures)
    }
}
