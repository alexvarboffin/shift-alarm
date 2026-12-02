package com.walhalla.shiftalarm.core.model

/**
 * Monotonic elapsed time, independent of the wall clock.
 * The Android implementation lives in `:core:alarm` and is bound in Koin.
 * Tests supply a fake. Wall time stays on [java.time.Clock]; do not mix the two.
 */
fun interface MonotonicClock {
    fun elapsedRealtime(): Long
}
