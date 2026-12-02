package com.walhalla.shiftalarm.core.model

import java.time.Clock

/** Why the current ring is ending. */
enum class RingEndReason {
    Timeout,
    UserStop,
    UserSnooze,
}

sealed interface RingEndDecision {
    /** Next ring at [atEpochMillis], via the single scheduler snooze path. */
    data class Snooze(val atEpochMillis: Long, val minutes: Int) : RingEndDecision

    /** Clear the snooze chain and arm the next regular shift alarm. */
    data object StopAndScheduleNext : RingEndDecision
}

/**
 * Pure ringing end policy. Duration and "timeout -> snooze" live here.
 * The service only executes [decide]. Tests use a fake [Clock]; no real time.
 */
object RingTimeout {
    const val DURATION_MILLIS: Long = 10 * 60 * 1000L

    const val MIN_SNOOZE_MINUTES: Int = 1
    const val MAX_SNOOZE_MINUTES: Int = 120

    fun clampedSnoozeMinutes(minutes: Int): Int =
        minutes.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)

    fun snoozeAt(clock: Clock, snoozeMinutes: Int): Long {
        val minutes = clampedSnoozeMinutes(snoozeMinutes)
        return clock.millis() + minutes * 60_000L
    }

    /**
     * How this ring ends.
     *
     * [RingEndReason.Timeout] and [RingEndReason.UserSnooze] both arm the next ring at
     * now + the configured snooze. There is no cap and no silent end: every timeout
     * auto-snoozes again («совсем затихать нельзя») until the user presses Stop
     * ([RingEndReason.UserStop] → [RingEndDecision.StopAndScheduleNext]).
     */
    fun decide(reason: RingEndReason, clock: Clock, snoozeMinutes: Int): RingEndDecision {
        return when (reason) {
            RingEndReason.UserStop -> RingEndDecision.StopAndScheduleNext
            RingEndReason.Timeout, RingEndReason.UserSnooze -> {
                val minutes = clampedSnoozeMinutes(snoozeMinutes)
                RingEndDecision.Snooze(atEpochMillis = snoozeAt(clock, minutes), minutes = minutes)
            }
        }
    }

    /** True at exactly 10 minutes and later. [elapsedMillis] must be monotonic, not wall-clock. */
    fun isDue(elapsedMillis: Long): Boolean = elapsedMillis >= DURATION_MILLIS

    /** Remaining time until the 10-minute auto-snooze, from a monotonic [elapsedMillis]. */
    fun remainingMillis(elapsedMillis: Long): Long =
        (DURATION_MILLIS - elapsedMillis.coerceAtLeast(0L)).coerceAtLeast(0L)

    /**
     * Timeout tick. [elapsedMillis] comes from [MonotonicClock], so a wall-clock jump
     * cannot skip or delay the timeout.
     *
     * If the ring already ended, [RingTimeoutTick.NotRinging] — no auto-snooze.
     * If still ringing but not yet due, [RingTimeoutTick.Rearm] with the remaining delay.
     * If due, auto-snoozes. The chain has no cap.
     */
    fun tick(
        stillRinging: Boolean,
        clock: Clock,
        snoozeMinutes: Int,
        elapsedMillis: Long,
    ): RingTimeoutTick {
        if (!stillRinging) return RingTimeoutTick.NotRinging
        if (!isDue(elapsedMillis)) return RingTimeoutTick.Rearm(remainingMillis(elapsedMillis))
        val decision = decide(RingEndReason.Timeout, clock, snoozeMinutes)
        return RingTimeoutTick.Due(decision as RingEndDecision.Snooze)
    }

    /**
     * Whether this end should run. Timeout must pass the [capturedRingId] taken
     * at postDelayed time. Stop/Snooze pass the current [RingSession.activeRingId].
     * The first accepted end marks [RingSession.ended]; later or stale attempts
     * are ignored and must not schedule a second dismiss or snooze.
     */
    fun tryEnd(
        session: RingSession,
        reason: RingEndReason,
        capturedRingId: Long,
    ): Pair<RingSession, RingEndEffect> {
        if (session.ended || capturedRingId != session.activeRingId) {
            return session to RingEndEffect.Ignore
        }
        val next = session.copy(ended = true)
        val effect = when (reason) {
            RingEndReason.UserStop -> RingEndEffect.Dismiss
            RingEndReason.UserSnooze, RingEndReason.Timeout -> RingEndEffect.Snooze
        }
        return next to effect
    }
}

data class RingSession(
    val activeRingId: Long,
    val ended: Boolean,
)

sealed interface RingEndEffect {
    data object Dismiss : RingEndEffect
    data object Snooze : RingEndEffect
    data object Ignore : RingEndEffect
}

sealed interface RingTimeoutTick {
    data class Due(val decision: RingEndDecision.Snooze) : RingTimeoutTick
    data class Rearm(val remainingMillis: Long) : RingTimeoutTick
    data object NotRinging : RingTimeoutTick
}
