package com.walhalla.shiftalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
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

/**
 * androidx.core 1.18.0 ContextCompat.RECEIVER_NOT_EXPORTED = 0x4.
 * ContextCompat applies its own not-exported permission below API 33, so this flag
 * is used on every sdkInt.
 */
internal const val RECEIVER_NOT_EXPORTED_FLAG: Int = 0x4

internal fun dateReceiverFlags(@Suppress("UNUSED_PARAMETER") sdkInt: Int): Int =
    RECEIVER_NOT_EXPORTED_FLAG

internal fun todayOn(clock: Clock): LocalDate = LocalDate.now(clock)

/**
 * Registers for a set of broadcast actions and returns the unregister callback.
 * No Android types in the signature, so the flow can be tested with a fake.
 */
internal fun interface ReceiverRegistrar {
    fun register(actions: Set<String>, flags: Int, onAction: (String) -> Unit): () -> Unit
}

/**
 * Emits while collected, whenever the zone, the calendar date, or the wall clock changes.
 * The subscription is closed in awaitClose. Unknown actions are ignored here.
 */
internal fun dateTicks(source: ReceiverRegistrar, flags: Int): Flow<Unit> = callbackFlow {
    val unregister = source.register(SystemDateActions.ALLOWED, flags) { action ->
        if (SystemDateActions.isAllowed(action)) trySend(Unit)
    }
    awaitClose { unregister() }
}

/** Thin Android adapter: filter + ContextCompat.registerReceiver, forwards intent.action. */
internal class ContextDateChangeSource(
    private val context: Context,
) : ReceiverRegistrar {
    override fun register(
        actions: Set<String>,
        flags: Int,
        onAction: (String) -> Unit,
    ): () -> Unit {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                onAction(action)
            }
        }
        val filter = IntentFilter().apply {
            actions.forEach(::addAction)
        }
        ContextCompat.registerReceiver(context, receiver, filter, flags)
        return { runCatching { context.unregisterReceiver(receiver) } }
    }
}

internal fun systemDateTicks(context: Context): Flow<Unit> =
    dateTicks(ContextDateChangeSource(context), dateReceiverFlags(Build.VERSION.SDK_INT))
