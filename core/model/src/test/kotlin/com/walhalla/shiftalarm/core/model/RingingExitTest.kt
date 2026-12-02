package com.walhalla.shiftalarm.core.model

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingExitTest {
    private fun clockAt(epochMillis: Long): Clock =
        Clock.fixed(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC)

    @Test
    fun timeoutIsDueExactlyAtTenMinutes() {
        assertEquals(false, RingTimeout.isDue(RingTimeout.DURATION_MILLIS - 1))
        assertEquals(true, RingTimeout.isDue(RingTimeout.DURATION_MILLIS))
        val atTen = RingTimeout.tick(
            stillRinging = true,
            clock = clockAt(RingTimeout.DURATION_MILLIS),
            snoozeMinutes = 10,
            elapsedMillis = RingTimeout.DURATION_MILLIS,
        )
        assertTrue(atTen is RingTimeoutTick.Due)
    }

    @Test
    fun stopBeforeTimeoutDoesNotAutoSnooze() {
        val stop = RingTimeout.decide(RingEndReason.UserStop, clockAt(9 * 60 * 1000L), 10)
        assertEquals(RingEndDecision.StopAndScheduleNext, stop)
        val tick = RingTimeout.tick(
            stillRinging = false,
            clock = clockAt(RingTimeout.DURATION_MILLIS),
            snoozeMinutes = 10,
            elapsedMillis = RingTimeout.DURATION_MILLIS,
        )
        assertEquals(RingTimeoutTick.NotRinging, tick)
    }

    @Test
    fun snoozeBeforeTimeoutDoesNotAutoSnooze() {
        val snooze = RingTimeout.decide(RingEndReason.UserSnooze, clockAt(9 * 60 * 1000L), 10)
        assertTrue(snooze is RingEndDecision.Snooze)
        val tick = RingTimeout.tick(
            stillRinging = false,
            clock = clockAt(RingTimeout.DURATION_MILLIS),
            snoozeMinutes = 10,
            elapsedMillis = RingTimeout.DURATION_MILLIS,
        )
        assertEquals(RingTimeoutTick.NotRinging, tick)
    }

    @Test
    fun wallClockMovedBackDuringRingStillTimesOut() {
        val wallAfterJump = 500_000L
        val elapsed = RingTimeout.DURATION_MILLIS
        val tick = RingTimeout.tick(
            stillRinging = true,
            clock = clockAt(wallAfterJump),
            snoozeMinutes = 10,
            elapsedMillis = elapsed,
        )
        val due = tick as RingTimeoutTick.Due
        assertEquals(wallAfterJump + 10 * 60_000L, due.decision.atEpochMillis)
    }

    @Test
    fun earlyTickRearmsForRemainder() {
        val elapsed = 3 * 60 * 1000L
        val tick = RingTimeout.tick(
            stillRinging = true,
            clock = clockAt(1_000L),
            snoozeMinutes = 10,
            elapsedMillis = elapsed,
        )
        assertEquals(RingTimeoutTick.Rearm(7 * 60 * 1000L), tick)
    }
}
