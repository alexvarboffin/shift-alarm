package com.walhalla.shiftalarm.core.model

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingExitTest {
    private fun clockAt(epochMillis: Long): Clock =
        Clock.fixed(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC)

    @Test
    fun timeoutIsDueExactlyAtTenMinutes() {
        assertFalse(RingTimeout.isDue(RingTimeout.DURATION_MILLIS - 1))
        assertTrue(RingTimeout.isDue(RingTimeout.DURATION_MILLIS))
        val atTen = RingTimeout.onTimeoutTick(
            stillRinging = true,
            clock = clockAt(RingTimeout.DURATION_MILLIS),
            snoozeMinutes = 10,
            elapsedMillis = RingTimeout.DURATION_MILLIS,
        )
        assertTrue(atTen is RingEndDecision.Snooze)
    }

    @Test
    fun stopBeforeTimeoutDoesNotAutoSnooze() {
        val stop = RingTimeout.decide(RingEndReason.UserStop, clockAt(9 * 60 * 1000L), 10)
        assertTrue(stop is RingEndDecision.StopAndScheduleNext)
        val tick = RingTimeout.onTimeoutTick(
            stillRinging = false,
            clock = clockAt(RingTimeout.DURATION_MILLIS),
            snoozeMinutes = 10,
            elapsedMillis = RingTimeout.DURATION_MILLIS,
        )
        assertNull(tick)
    }

    @Test
    fun snoozeBeforeTimeoutDoesNotAutoSnooze() {
        val snooze = RingTimeout.decide(RingEndReason.UserSnooze, clockAt(9 * 60 * 1000L), 10)
        assertTrue(snooze is RingEndDecision.Snooze)
        val tick = RingTimeout.onTimeoutTick(
            stillRinging = false,
            clock = clockAt(RingTimeout.DURATION_MILLIS),
            snoozeMinutes = 10,
            elapsedMillis = RingTimeout.DURATION_MILLIS,
        )
        assertNull(tick)
    }
}
