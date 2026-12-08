package com.walhalla.shiftalarm.core.alarm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mirrors how one RingingService instance uses the shared [RingIds]:
 * start = allocate id, then under the shared mutex [RingIds.begin];
 * every flag reset (stop, snooze, timeout/onAutoStop, onDestroy) = [RingIds.endIfOwner].
 */
private class FakeServiceInstance(private val ringIds: RingIds) {
    var activeRingId: Long = 0L
        private set

    suspend fun startRing(): Long {
        val allocated = ringIds.next()
        ringIds.mutex.withLock {
            if (allocated >= activeRingId) {
                activeRingId = allocated
                ringIds.begin(activeRingId)
            }
        }
        return allocated
    }

    /** Stop/Snooze intent or timeout carrying [actionRingId]. */
    suspend fun endRing(actionRingId: Long): Boolean = ringIds.endIfOwner(actionRingId)
}

class RingIdsTest {
    @Test
    fun twoInstancesSharingRingIdsNeverGetCollidingIds() = runBlocking {
        val shared = RingIds()
        val first = FakeServiceInstance(shared)
        val second = FakeServiceInstance(shared)

        val ids = mutableListOf<Long>()
        repeat(50) {
            ids += first.startRing()
            ids += second.startRing()
        }

        assertEquals(100, ids.size)
        assertEquals(100, ids.toSet().size)
    }

    @Test
    fun concurrentInstancesSharingRingIdsNeverGetCollidingIds() = runBlocking {
        val shared = RingIds()
        val instances = List(4) { FakeServiceInstance(shared) }
        val perInstance = List(4) { mutableListOf<Long>() }

        instances.mapIndexed { index, instance ->
            launch(Dispatchers.Default) {
                repeat(250) { perInstance[index] += instance.startRing() }
            }
        }.joinAll()

        val all = perInstance.flatten()
        assertEquals(1000, all.size)
        assertEquals(1000, all.toSet().size)
    }

    @Test
    fun beginTurnsFlagOnAndTakesOwnership() = runBlocking {
        val shared = RingIds()
        assertFalse(shared.isRinging.value)

        val id = FakeServiceInstance(shared).startRing()

        assertEquals(id, shared.currentRingId)
        assertTrue(shared.isRinging.value)
    }

    @Test
    fun staleEndFromOldInstanceDoesNotClearFlagForNewInstanceRing() = runBlocking {
        val shared = RingIds()
        val oldInstance = FakeServiceInstance(shared)
        val newInstance = FakeServiceInstance(shared)

        val oldId = oldInstance.startRing()
        val newId = newInstance.startRing()
        assertTrue(oldId != newId)

        val cleared = oldInstance.endRing(oldId)

        assertFalse(cleared)
        assertTrue(shared.isRinging.value)
        assertEquals(newId, shared.currentRingId)
    }

    @Test
    fun staleStopDoesNotClearFlagOfNewRing() = runBlocking {
        val shared = RingIds()
        val oldId = FakeServiceInstance(shared).startRing()
        val newId = FakeServiceInstance(shared).startRing()

        // Notification "Stop" of the old ring, delivered after the new ring started.
        val stopRingId = oldId
        val cleared = shared.endIfOwner(stopRingId)

        assertFalse(cleared)
        assertTrue(shared.isRinging.value)
        assertEquals(newId, shared.currentRingId)
    }

    @Test
    fun staleSnoozeDoesNotClearFlagOfNewRing() = runBlocking {
        val shared = RingIds()
        val oldId = FakeServiceInstance(shared).startRing()
        val newId = FakeServiceInstance(shared).startRing()

        val snoozeRingId = oldId
        val cleared = shared.endIfOwner(snoozeRingId)

        assertFalse(cleared)
        assertTrue(shared.isRinging.value)
        assertEquals(newId, shared.currentRingId)
    }

    @Test
    fun staleAutoStopTimeoutDoesNotClearFlagOfNewRing() = runBlocking {
        val shared = RingIds()
        val oldInstance = FakeServiceInstance(shared)
        val oldId = oldInstance.startRing()
        val newId = FakeServiceInstance(shared).startRing()

        // onAutoStop -> tryExecuteRingEnd(Timeout, capturedRingId = oldId) -> endIfOwner(oldId)
        val cleared = oldInstance.endRing(oldId)

        assertFalse(cleared)
        assertTrue(shared.isRinging.value)
        assertEquals(newId, shared.currentRingId)
    }

    @Test
    fun legacyIntentWithoutRingIdIsStale() = runBlocking {
        val shared = RingIds()
        FakeServiceInstance(shared).startRing()

        val cleared = shared.endIfOwner(STALE_RING_ID)

        assertFalse(cleared)
        assertTrue(shared.isRinging.value)
    }

    @Test
    fun stopAndSnoozeWithCurrentIdClearFlag() = runBlocking {
        val shared = RingIds()
        FakeServiceInstance(shared).startRing()
        val current = FakeServiceInstance(shared).startRing()

        assertTrue(shared.endIfOwner(current))
        assertFalse(shared.isRinging.value)

        val again = FakeServiceInstance(shared).startRing()
        assertTrue(shared.endIfOwner(again))
        assertFalse(shared.isRinging.value)
    }

    @Test
    fun autoStopTimeoutWithCurrentIdClearsFlag() = runBlocking {
        val shared = RingIds()
        val instance = FakeServiceInstance(shared)
        val id = instance.startRing()

        assertTrue(instance.endRing(id))
        assertFalse(shared.isRinging.value)
    }

    @Test
    fun endBeforeBeginOfNewerRingKeepsNewerFlagOn() = runBlocking {
        val shared = RingIds()
        val oldId = FakeServiceInstance(shared).startRing()
        assertTrue(shared.endIfOwner(oldId))
        assertFalse(shared.isRinging.value)

        val newId = FakeServiceInstance(shared).startRing()

        // Late end of the old ring after the new ring began.
        assertFalse(shared.endIfOwner(oldId))
        assertTrue(shared.isRinging.value)
        assertEquals(newId, shared.currentRingId)
    }

    @Test
    fun lateBeginOfOlderRingDoesNotTakeOwnership() = runBlocking {
        val shared = RingIds()
        val olderAllocated = shared.next()
        val newerAllocated = shared.next()

        shared.mutex.withLock { shared.begin(newerAllocated) }
        // The older start reaches the session lock after the newer one.
        shared.mutex.withLock { shared.begin(olderAllocated) }

        assertEquals(newerAllocated, shared.currentRingId)
        assertFalse(shared.endIfOwner(olderAllocated))
        assertTrue(shared.isRinging.value)
        assertTrue(shared.endIfOwner(newerAllocated))
    }

    @Test
    fun endSuspendsWhileBeginHoldsSharedMutex() = runBlocking {
        val shared = RingIds()
        val id = shared.next()
        val release = CompletableDeferred<Unit>()
        val holderReady = CompletableDeferred<Unit>()

        val holder = launch(Dispatchers.Unconfined) {
            shared.mutex.withLock {
                holderReady.complete(Unit)
                release.await()
                shared.begin(id)
            }
        }
        holderReady.await()

        val end = async(Dispatchers.Unconfined) { shared.endIfOwner(id) }
        // endIfOwner is parked on the shared mutex: it has not run and the flag is still off.
        assertFalse(end.isCompleted)
        assertFalse(shared.isRinging.value)

        release.complete(Unit)
        holder.join()
        val cleared = end.await()

        // begin ran first under the lock, so the end that followed it cleared the flag.
        assertTrue(cleared)
        assertFalse(shared.isRinging.value)
    }
}
