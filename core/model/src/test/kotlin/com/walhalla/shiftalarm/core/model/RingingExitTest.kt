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

    @Test
    fun tickOneMillisecondBeforeTenMinutesRearmsForOneMs() {
        val tick = RingTimeout.tick(
            stillRinging = true,
            clock = clockAt(1_000L),
            snoozeMinutes = 10,
            elapsedMillis = RingTimeout.DURATION_MILLIS - 1,
        )
        assertEquals(RingTimeoutTick.Rearm(1L), tick)
    }

    @Test
    fun stopAndTimeoutInTheSameWindowYieldOneDismissAndZeroSnooze() {
        var session = RingSession(activeRingId = 1L, ended = false)
        val effects = mutableListOf<RingEndEffect>()
        val first = RingTimeout.tryEnd(session, RingEndReason.UserStop, capturedRingId = 1L)
        session = first.first
        effects += first.second
        val second = RingTimeout.tryEnd(session, RingEndReason.Timeout, capturedRingId = 1L)
        session = second.first
        effects += second.second
        assertEquals(listOf(RingEndEffect.Dismiss, RingEndEffect.Ignore), effects)
        assertEquals(1, effects.count { it == RingEndEffect.Dismiss })
        assertEquals(0, effects.count { it == RingEndEffect.Snooze })
        assertEquals(true, session.ended)
    }

    @Test
    fun staleRingIdTimeoutIsIgnored() {
        val session = RingSession(activeRingId = 2L, ended = false)
        val (next, effect) = RingTimeout.tryEnd(session, RingEndReason.Timeout, capturedRingId = 1L)
        assertEquals(RingEndEffect.Ignore, effect)
        assertEquals(false, next.ended)
        assertEquals(2L, next.activeRingId)
    }

    @Test
    fun secondEndIsIgnored() {
        var session = RingSession(activeRingId = 1L, ended = false)
        val first = RingTimeout.tryEnd(session, RingEndReason.UserStop, capturedRingId = 1L)
        session = first.first
        assertEquals(RingEndEffect.Dismiss, first.second)
        val second = RingTimeout.tryEnd(session, RingEndReason.UserSnooze, capturedRingId = 1L)
        assertEquals(RingEndEffect.Ignore, second.second)
        assertEquals(true, second.first.ended)
    }
}
