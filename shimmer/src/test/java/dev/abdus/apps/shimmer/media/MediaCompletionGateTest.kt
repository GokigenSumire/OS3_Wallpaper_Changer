package dev.abdus.apps.shimmer.media

import org.junit.Assert.*
import org.junit.Test

class MediaCompletionGateTest {
    @Test fun oneRequestPerPresentationAndNewPresentationMayAdvance() {
        val gate = MediaCompletionGate(); val a = Any(); val b = Any()
        assertTrue(gate.claim(a, a, true)); assertFalse(gate.claim(a, a, true))
        assertTrue(gate.claim(b, b, true)); assertFalse(gate.claim(a, b, true))
    }
    @Test fun blockedOrStaleCallbacksDoNotConsumeTheCurrentTicket() {
        val gate = MediaCompletionGate(); val token = Any()
        assertFalse(gate.claim(token, token, false))
        assertFalse(gate.claim(token, Any(), true))
        assertFalse(gate.claim(token, null, true))
        assertTrue(gate.claim(token, token, true))
    }
    @Test fun finishedPlaybackRetainsOnlyItsExistingFrame() {
        assertTrue(MediaFrameContinuity.show(true, false, false, false, true, MediaFrameState.WAITING_NEXT))
        assertFalse(MediaFrameContinuity.show(false, false, false, false, true, MediaFrameState.WAITING_NEXT))
        assertFalse(MediaFrameContinuity.show(true, false, false, false, true, MediaFrameState.ENDED))
    }
}
