package com.walhalla.shiftalarm.core.alarm

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class ServiceRingingController(
    private val context: Context,
    private val ringIds: RingIds,
    private val scope: CoroutineScope,
) : RingingController {
    override val isRinging: kotlinx.coroutines.flow.StateFlow<Boolean> = ringIds.isRinging

    override fun stop() {
        sendAction(RingingService.ACTION_STOP)
    }

    override fun snooze() {
        sendAction(RingingService.ACTION_SNOOZE)
    }

    /**
     * The in-app Stop/Snooze acts on the ring that owns the flag now. The service decides both
     * the session end and the flag reset from this ringId, so a newer ring is not touched.
     */
    private fun sendAction(action: String) {
        val ringId = ringIds.currentRingId
        scope.launch { ringIds.endIfOwner(ringId) }
        context.startService(
            Intent(context, RingingService::class.java)
                .setAction(action)
                .putExtra(EXTRA_RING_ID, ringId),
        )
    }
}
