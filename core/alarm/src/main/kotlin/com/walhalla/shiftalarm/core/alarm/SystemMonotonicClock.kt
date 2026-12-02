package com.walhalla.shiftalarm.core.alarm

import android.os.SystemClock
import com.walhalla.shiftalarm.core.model.MonotonicClock

/** Production [MonotonicClock]: [SystemClock.elapsedRealtime]. */
class SystemMonotonicClock : MonotonicClock {
    override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
}
