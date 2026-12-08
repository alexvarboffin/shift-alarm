package com.walhalla.shiftalarm.core.alarm

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Intent extra with the ringId a Stop/Snooze action belongs to. Absent (0) means a legacy intent. */
internal const val EXTRA_RING_ID: String = "com.walhalla.shiftalarm.extra.RING_ID"

/** ringId carried by a Stop/Snooze intent; [STALE_RING_ID] when the extra is missing (legacy intent). */
internal const val STALE_RING_ID: Long = 0L

/**
 * Process-wide ring ids and the lock that guards the shared ringing flag ([isRinging]).
 *
 * Every [RingingService] instance in the process uses the same [RingIds] (Koin `single`),
 * so ring ids never repeat across instances and every flag change is serialized by one [mutex].
 * [currentRingId] is the id of the ring that owns the ringing flag right now; 0 means none.
 */
internal class RingIds {
    private val seq = AtomicLong(0L)

    /** Lock for starting a ring session and for every ringing-flag change tied to a ring id. */
    val mutex = Mutex()

    @Volatile
    var currentRingId: Long = 0L
        private set

    /**
     * UI-only "a ring is going on" flag. Switched on only by [begin] and off only by
     * [endIfOwner], both under [mutex].
     */
    private val ringingFlag = MutableStateFlow(false)
    val isRinging: StateFlow<Boolean> = ringingFlag.asStateFlow()

    /** New id, unique for the whole process. Safe to call without [mutex]. */
    fun next(): Long = seq.incrementAndGet()

    /**
     * The ring [ringId] now owns the shared ringing flag, and the flag is switched on.
     * A ring older than the current owner (its start ran late) does not take ownership.
     * Call while holding [mutex].
     */
    fun begin(ringId: Long) {
        if (ringId < currentRingId) return
        currentRingId = ringId
        ringingFlag.value = true
    }

    /**
     * The only way to clear the shared ringing flag. Clears it only if [ringId] is the
     * current owner; a stale id (including [STALE_RING_ID] for a legacy intent) leaves it.
     * Takes [mutex] itself: do not call while holding it.
     */
    suspend fun endIfOwner(ringId: Long): Boolean = mutex.withLock {
        if (ringId == STALE_RING_ID) return@withLock false
        endRingingFlagIfCurrent(currentRingId, ringId) { ringingFlag.value = false }
    }
}

/**
 * Session id for a Stop/Snooze intent. An intent that carries its ringId ends only that ring.
 * A legacy intent without the extra (or with 0) keeps the old behaviour: it ends this
 * instance's active ring (null = "use activeRingId").
 */
internal fun Long.sessionRingId(): Long? = if (this == STALE_RING_ID) null else this

/**
 * PendingIntent request code for a ringing Stop/Snooze action: unique per ringId and per action.
 * PendingIntent equality ignores extras, so with a shared request code and FLAG_UPDATE_CURRENT an
 * old notification's action could be re-pointed at a newer ring; a per-ring code keeps each
 * notification's action bound to its own ringId. Ring ids stay far below 2^31 in one process.
 */
internal fun ringingActionRequestCode(actionBase: Int, ringId: Long): Int =
    (actionBase.toLong() + ringId * RING_REQUEST_CODE_STRIDE).toInt()

private const val RING_REQUEST_CODE_STRIDE: Long = 16L
