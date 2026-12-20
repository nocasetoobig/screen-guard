package io.github.nocasetoobig.screenguard

import org.junit.Assert.*
import org.junit.Test

class CallTrackerTest {
    private val voice = CallTracker.VOICE

    @Test fun onlyVoice() {
        assertFalse(CallTracker.matches("another.app", true, false, true, true, true))
        assertTrue(CallTracker.matches(voice, true, false, false, false, false))
    }

    @Test fun rejectRingingMissedAndMessages() {
        assertFalse(CallTracker.matches(voice, false, true, true, true, false))
        assertFalse(CallTracker.matches(voice, false, false, true, false, false))
        assertFalse(CallTracker.matches(voice, false, false, false, false, false))
    }

    @Test fun legacyOngoingCalls() {
        assertTrue(CallTracker.matches(voice, false, false, true, true, false))
        assertTrue(CallTracker.matches(voice, false, false, false, true, true))
        assertFalse(CallTracker.matches(voice, false, false, false, true, false))
    }

    @Test fun replacementAndRepeatedUpdates() {
        val calls = CallTracker()
        calls.update("a", true)
        calls.update("a", true)
        calls.update("b", true)
        calls.update("a", false)
        assertTrue(calls.active)
        calls.update("b", false)
        assertFalse(calls.active)
    }

    @Test fun timeoutAndReconnect() {
        val calls = CallTracker()
        calls.update("a", true)
        calls.expire()
        calls.update("a", true)
        assertFalse(calls.active)
        calls.update("a", false)
        calls.update("b", true)
        assertTrue(calls.active)
        calls.clear()
        assertFalse(calls.active)
    }
}
