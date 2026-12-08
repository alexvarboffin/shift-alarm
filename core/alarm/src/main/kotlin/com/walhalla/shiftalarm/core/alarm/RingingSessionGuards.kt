package com.walhalla.shiftalarm.core.alarm

import com.walhalla.shiftalarm.core.model.RingEndEffect
import com.walhalla.shiftalarm.core.model.RingEndReason

/** Arm the timeout only if this ring is still the active, unfinished session. */
internal fun shouldArmAutoStop(capturedRingId: Long, activeRingId: Long, ended: Boolean): Boolean =
    capturedRingId == activeRingId && !ended

/** Tear down playback only for the session that just ended, not a newer ring. */
internal fun shouldStopRingingForSession(activeRingId: Long, endingRingId: Long): Boolean =
    activeRingId == endingRingId

/**
 * Stop/Snooze on an already-ended (empty) service must stopSelf.
 * A stale timeout Ignore must not kill a newer ring.
 */
internal fun shouldStopSelfWhenEndIgnored(
    effect: RingEndEffect,
    reason: RingEndReason,
    ended: Boolean,
): Boolean = effect is RingEndEffect.Ignore && reason != RingEndReason.Timeout && ended
