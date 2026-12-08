package com.walhalla.shiftalarm.core.alarm

import com.walhalla.shiftalarm.core.model.RingEndEffect
import com.walhalla.shiftalarm.core.model.RingEndReason
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingSessionGuardTest {
    @Test
    fun armAutoStopSkippedForStaleOrEndedSession() {
        assertTrue(shouldArmAutoStop(capturedRingId = 2L, activeRingId = 2L, ended = false))
        assertFalse(shouldArmAutoStop(capturedRingId = 1L, activeRingId = 2L, ended = false))
        assertFalse(shouldArmAutoStop(capturedRingId = 2L, activeRingId = 2L, ended = true))
    }

    @Test
    fun stopRingingSkippedWhenANewerSessionStarted() {
        assertTrue(shouldStopRingingForSession(activeRingId = 1L, endingRingId = 1L))
        assertFalse(shouldStopRingingForSession(activeRingId = 2L, endingRingId = 1L))
    }

    @Test
    fun emptyServiceStopOrSnoozeRequestsStopSelf() {
        assertTrue(
            shouldStopSelfWhenEndIgnored(RingEndEffect.Ignore, RingEndReason.UserStop, ended = true),
        )
        assertTrue(
            shouldStopSelfWhenEndIgnored(RingEndEffect.Ignore, RingEndReason.UserSnooze, ended = true),
        )
    }

    @Test
    fun staleTimeoutIgnoreDoesNotStopSelf() {
        assertFalse(
            shouldStopSelfWhenEndIgnored(RingEndEffect.Ignore, RingEndReason.Timeout, ended = true),
        )
        assertFalse(
            shouldStopSelfWhenEndIgnored(RingEndEffect.Ignore, RingEndReason.UserStop, ended = false),
        )
        assertFalse(
            shouldStopSelfWhenEndIgnored(RingEndEffect.Dismiss, RingEndReason.UserStop, ended = true),
        )
    }

    @Test
    fun staleRingIdDoesNotClearRingingFlag() {
        val steps = mutableListOf<String>()
        val cleared = endRingingFlagIfCurrent(activeRingId = 2L, endingRingId = 1L) {
            steps += "end"
        }
        assertFalse(cleared)
        assertEquals(emptyList<String>(), steps)
    }

    @Test
    fun matchingRingIdClearsRingingFlagAfterGuard() {
        val steps = mutableListOf<String>()
        val cleared = endRingingFlagIfCurrent(activeRingId = 1L, endingRingId = 1L) {
            steps += "end"
        }
        assertTrue(cleared)
        assertEquals(listOf("end"), steps)
    }

    @Test
    fun startForegroundIsRecordedBeforeSessionLock() = runBlocking {
        val steps = mutableListOf<String>()
        val ringId = startForegroundBeforeSessionLock(
            startForeground = { steps += "startForeground" },
            acquireSession = {
                steps += "sessionLock"
                7L
            },
        )
        assertEquals(7L, ringId)
        assertEquals(listOf("startForeground", "sessionLock"), steps)
    }

    @Test
    fun destroyMarksEndedThenRemovesPendingArm() {
        val steps = mutableListOf<String>()
        markRingingServiceDestroyed(
            markEnded = { steps += "ended" },
            removePendingArm = { steps += "removeArm" },
        )
        assertEquals(listOf("ended", "removeArm"), steps)
    }
}
