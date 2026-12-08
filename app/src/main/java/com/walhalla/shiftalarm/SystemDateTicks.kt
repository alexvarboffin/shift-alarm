package com.walhalla.shiftalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** System broadcasts that can move "today" for a live process. */
internal object SystemDateActions {
    const val TIMEZONE_CHANGED: String = "android.intent.action.TIMEZONE_CHANGED"
    const val DATE_CHANGED: String = "android.intent.action.DATE_CHANGED"
    const val TIME_SET: String = "android.intent.action.TIME_SET"

    val ALLOWED: Set<String> = setOf(TIMEZONE_CHANGED, DATE_CHANGED, TIME_SET)

    fun isAllowed(action: String?): Boolean = action != null && action in ALLOWED
}

internal fun todayOn(clock: Clock): LocalDate = LocalDate.now(clock)

/**
 * Emits while collected, whenever the zone, the calendar date, or the wall clock changes.
 * Registered only for the lifetime of the collector.
 */
internal fun systemDateTicks(context: Context): Flow<Unit> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (SystemDateActions.isAllowed(intent?.action)) trySend(Unit)
        }
    }
    val filter = IntentFilter().apply {
        SystemDateActions.ALLOWED.forEach(::addAction)
    }
    if (Build.VERSION.SDK_INT >= 33) {
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    } else {
        @Suppress("UnspecifiedRegisterReceiverFlag")
        context.registerReceiver(receiver, filter)
    }
    awaitClose { runCatching { context.unregisterReceiver(receiver) } }
}
