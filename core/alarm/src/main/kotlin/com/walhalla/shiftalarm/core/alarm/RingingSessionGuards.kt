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

/**
 * N-1: clear the UI ringing flag only when this ending session is still the active one.
 * The guard runs first; [endFlag] is not called for a stale ring.
 */
internal fun endRingingFlagIfCurrent(
    activeRingId: Long,
    endingRingId: Long,
    endFlag: () -> Unit,
): Boolean {
    if (!shouldStopRingingForSession(activeRingId, endingRingId)) return false
    endFlag()
    return true
}

/**
 * N-4: startForeground must happen before the session mutex is acquired,
 * so stopSelf cannot run on a service that has not entered the foreground.
 */
internal suspend fun startForegroundBeforeSessionLock(
    startForeground: () -> Unit,
    acquireSession: suspend () -> Long,
): Long {
    startForeground()
    return acquireSession()
}

/** N-5: service destruction marks the session ended and drops the pending arm callback. */
internal fun markRingingServiceDestroyed(
    markEnded: () -> Unit,
    removePendingArm: () -> Unit,
) {
    markEnded()
    removePendingArm()
}

