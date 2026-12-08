package com.walhalla.shiftalarm.core.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.PowerManager
import android.os.UserManager
import androidx.core.app.NotificationCompat
import com.walhalla.shiftalarm.core.model.MonotonicClock
import com.walhalla.shiftalarm.core.model.RingEndDecision
import com.walhalla.shiftalarm.core.model.RingEndEffect
import com.walhalla.shiftalarm.core.model.RingEndReason
import com.walhalla.shiftalarm.core.model.RingSession
import com.walhalla.shiftalarm.core.model.RingTimeout
import com.walhalla.shiftalarm.core.model.RingTimeoutTick
import com.walhalla.shiftalarm.core.model.ringPresentation
import com.walhalla.shiftalarm.core.model.SettingsRepository
import com.walhalla.shiftalarm.core.model.UserSettings
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class RingingService : Service(), KoinComponent {
    private val scheduler: AlarmScheduler by inject()

    private val settingsRepository: SettingsRepository by inject()

    private val ringingLaunchIntent: RingingLaunchIntent by inject()

    private val clock: Clock by inject()

    private val monotonicClock: MonotonicClock by inject()

    private val scope: CoroutineScope by inject(ApplicationScope)

    private val ringIds: RingIds by inject()

    private var wakeLock: PowerManager.WakeLock? = null
    private val playback by lazy { RingingPlayback(this) }
    private val handler = Handler(Looper.getMainLooper())
    // Shared by every RingingService instance: see [RingIds].
    private val endMutex: Mutex
        get() = ringIds.mutex
    private var autoStopRunnable: Runnable? = null
    private var pendingArm: Runnable? = null
    @Volatile private var activeRingId: Long = 0L
    @Volatile private var ended: Boolean = true
    @Volatile private var ringingShiftName: String = "Смена"
    @Volatile private var ringStartedAt: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                val actionRingId = actionRingIdOf(intent)
                scope.launch { tryExecuteRingEnd(RingEndReason.UserStop, capturedRingId = actionRingId.sessionRingId(), actionRingId = actionRingId) }
            }
            ACTION_SNOOZE -> {
                val actionRingId = actionRingIdOf(intent)
                scope.launch { tryExecuteRingEnd(RingEndReason.UserSnooze, capturedRingId = actionRingId.sessionRingId(), actionRingId = actionRingId) }
            }
            else -> scope.launch(Dispatchers.Main.immediate) { startRinging(intent) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        markRingingServiceDestroyed(
            markEnded = { ended = true },
            removePendingArm = { cancelAutoStop() },
        )
        playback.stop()
        // onDestroy runs on the main thread: RingIds.endIfOwner takes the shared mutex off it, in the app scope.
        // The flag is cleared only if no newer ring (on this or a later service instance) took it over.
        val destroyedRingId = activeRingId
        scope.launch { ringIds.endIfOwner(destroyedRingId) }
        releaseWakeLock()
        super.onDestroy()
    }

    private suspend fun startRinging(intent: Intent?) {
        val shiftName = intent?.getStringExtra(AlarmIntents.EXTRA_SHIFT_NAME).orEmpty().ifBlank { "Смена" }
        val now = clock.millis()
        val triggerAt = intent?.getLongExtra(AlarmIntents.EXTRA_TRIGGER_AT_MILLIS, now) ?: now
        val snooze = intent?.getBooleanExtra(AlarmIntents.EXTRA_SNOOZE, false) ?: false
        ringingShiftName = shiftName
        FallbackRingNotification.cancel(this)
        // The id is allocated before the notification so its Stop/Snooze actions can carry it.
        // Ownership (RingIds.begin) is still taken under the session mutex in beginRingSession.
        val allocatedRingId = ringIds.next()
        val notification = buildNotification(shiftName, triggerAt, snooze, allocatedRingId)
        val ringId = startForegroundBeforeSessionLock(
            startForeground = { enterForeground(notification) },
            acquireSession = { beginRingSession(allocatedRingId) },
        )
        releaseWakeLock()
        acquireWakeLock()
        armAutoStop(ringId, RingTimeout.DURATION_MILLIS)
        scope.launch {
            val vibration = if (isUserUnlocked()) {
                runCatching { settingsRepository.settings.first().vibrationEnabled }.getOrDefault(true)
            } else {
                true
            }
            handler.post { if (ringIds.isRinging.value) playback.start(vibration) }
        }
    }

    private suspend fun beginRingSession(allocatedRingId: Long): Long = endMutex.withLock {
        if (allocatedRingId < activeRingId) {
            // A newer ring on this instance already started; this late start does not take over.
            return@withLock activeRingId
        }
        activeRingId = allocatedRingId
        // begin() sets currentRingId and the shared flag in one step, under the shared mutex held here.
        ringIds.begin(activeRingId)
        ended = false
        ringStartedAt = monotonicClock.elapsedRealtime()
        activeRingId
    }

    private fun cancelAutoStop() {
        autoStopRunnable?.let { handler.removeCallbacks(it) }
        autoStopRunnable = null
        pendingArm?.let { handler.removeCallbacks(it) }
        pendingArm = null
    }

    private fun armAutoStop(ringId: Long, delayMillis: Long) {
        val arm = Runnable {
            if (!shouldArmAutoStop(ringId, activeRingId, ended)) return@Runnable
            autoStopRunnable?.let { handler.removeCallbacks(it) }
            val task = Runnable { scope.launch { onAutoStop(ringId) } }
            autoStopRunnable = task
            handler.postDelayed(task, delayMillis)
        }
        pendingArm?.let { handler.removeCallbacks(it) }
        pendingArm = arm
        if (Looper.myLooper() == Looper.getMainLooper()) arm.run() else handler.post(arm)
    }

    private suspend fun onAutoStop(capturedRingId: Long) {
        val (stillCurrent, startedAt) = endMutex.withLock {
            (capturedRingId == activeRingId && !ended) to ringStartedAt
        }
        if (!stillCurrent) return
        val minutes = resolveSnoozeMinutes(isUserUnlocked()) {
            settingsRepository.settings.first().snoozeMinutes
        }
        val elapsed = monotonicClock.elapsedRealtime() - startedAt
        when (
            val tick = RingTimeout.tick(
                stillRinging = true,
                clock = clock,
                snoozeMinutes = minutes,
                elapsedMillis = elapsed,
            )
        ) {
            is RingTimeoutTick.Due -> tryExecuteRingEnd(RingEndReason.Timeout, capturedRingId, actionRingId = capturedRingId)
            is RingTimeoutTick.Rearm -> {
                val rearm = endMutex.withLock { capturedRingId == activeRingId && !ended }
                if (rearm) armAutoStop(capturedRingId, tick.remainingMillis)
            }
            RingTimeoutTick.NotRinging -> Unit
        }
    }

    private fun enterForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * [capturedRingId] decides the session end (null = this instance's active ring).
     * [actionRingId] decides the shared flag: the ringId carried by the Stop/Snooze intent,
     * or [STALE_RING_ID] when the extra is missing.
     */
    private suspend fun tryExecuteRingEnd(
        reason: RingEndReason,
        capturedRingId: Long?,
        actionRingId: Long = STALE_RING_ID,
    ) {
        val (effect, endingId, shiftName) = endMutex.withLock {
            val id = capturedRingId ?: activeRingId
            val (next, effect) = RingTimeout.tryEnd(RingSession(activeRingId, ended), reason, id)
            ended = next.ended
            Triple(effect, id, ringingShiftName)
        }
        if (effect is RingEndEffect.Ignore) {
            if (shouldStopSelfWhenEndIgnored(effect, reason, ended)) {
                handler.post {
                    if (ended) stopSelf()
                }
            }
            return
        }
        ringIds.endIfOwner(actionRingId)
        runThenStopRinging({ stopRinging(endingId) }) {
            val minutes = if (reason == RingEndReason.UserStop) {
                0
            } else {
                resolveSnoozeMinutes(isUserUnlocked()) {
                    settingsRepository.settings.first().snoozeMinutes
                }
            }
            when (val decision = RingTimeout.decide(reason, clock, minutes)) {
                is RingEndDecision.Snooze ->
                    scheduler.snooze(decision.atEpochMillis, shiftName.ifBlank { "Смена" })
                RingEndDecision.StopAndScheduleNext -> scheduler.dismiss()
            }
        }
    }

    private fun stopRinging(endingRingId: Long) {
        val stop = Runnable {
            if (!shouldStopRingingForSession(activeRingId, endingRingId)) return@Runnable
            cancelAutoStop()
            playback.stop()
            // Re-check under the shared mutex: a stale stop cannot clear a newer ring's flag.
            scope.launch { ringIds.endIfOwner(endingRingId) }
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) stop.run() else handler.post(stop)
    }


    /** ringId of the Stop/Snooze intent; [STALE_RING_ID] when the extra is missing (legacy intent). */
    private fun actionRingIdOf(intent: Intent?): Long =
        if (intent != null && intent.hasExtra(EXTRA_RING_ID)) {
            intent.getLongExtra(EXTRA_RING_ID, STALE_RING_ID)
        } else {
            STALE_RING_ID
        }

    private fun buildNotification(
        shiftName: String,
        triggerAt: Long,
        snooze: Boolean,
        ringId: Long,
    ): Notification {
        RingingChannels.ensureCreated(this)
        val content = PendingIntent.getActivity(
            this,
            AlarmIntents.REQUEST_CONTENT,
            ringingLaunchIntent.create(shiftName, triggerAt, snooze),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = serviceAction(ringingActionRequestCode(AlarmIntents.REQUEST_STOP, ringId), ACTION_STOP, ringId)
        val snoozeAction = serviceAction(ringingActionRequestCode(AlarmIntents.REQUEST_SNOOZE, ringId), ACTION_SNOOZE, ringId)
        val title = if (snooze) "Повтор: $shiftName" else shiftName
        val text = if (snooze) "Отложенный сигнал смены" else "Пора на смену"
        val canUseFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            scheduler.canUseFullScreenIntent()
        } else {
            true
        }
        val presentation = ringPresentation(canUseFullScreen)
        val builder = NotificationCompat.Builder(this, RingingChannels.RING)
            .setSmallIcon(R.drawable.ic_stat_shift)
            .setContentTitle(title)
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(content)
            .presentRinging(content, presentation.fullScreen)
        if (presentation.stopAction) builder.addAction(0, "Стоп", stop)
        if (presentation.snoozeAction) builder.addAction(0, "Отложить", snoozeAction)
        return builder.build()
    }

    private fun serviceAction(requestCode: Int, action: String, ringId: Long): PendingIntent {
        // Explicit component: the intent names RingingService, it is not an action-only implicit intent.
        val intent = Intent(this, RingingService::class.java)
            .setAction(action)
            .putExtra(EXTRA_RING_ID, ringId)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun acquireWakeLock() {
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shiftalarm:ringing").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MILLIS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            if (lock.isHeld) lock.release()
        }
        wakeLock = null
    }

    private fun isUserUnlocked(): Boolean {
        val userManager = getSystemService(UserManager::class.java) ?: return true
        return userManager.isUserUnlocked
    }

    companion object {
        const val ACTION_FIRE: String = "com.walhalla.shiftalarm.action.RINGING_FIRE"
        const val ACTION_STOP: String = "com.walhalla.shiftalarm.action.RINGING_STOP"
        const val ACTION_SNOOZE: String = "com.walhalla.shiftalarm.action.RINGING_SNOOZE"

        private const val NOTIFICATION_ID: Int = 7101
        // Margin so the lock outlives postDelayed(uptime) plus the suspend snooze/DataStore work.
        private const val WAKE_LOCK_TIMEOUT_MILLIS: Long = RingTimeout.DURATION_MILLIS + 60_000L
    }
}

/** Ringing notification channel. Settings reads it to see if the user switched it off. */
object RingingChannels {
    const val RING: String = "shift_alarm_ring"

    /** Sounding channel of the inexact fallback, used only when exact alarms are off. */
    const val FALLBACK: String = "shift_alarm_ring_fallback"

    /** Channels of earlier builds, deleted when the channels are created. */
    internal val LEGACY: List<String> = listOf("shift_alarm_ring_vibrate", "shift_alarm_ring_quiet")

    /**
     * Creates RING on every API that has channels, and FALLBACK on API 31–32.
     * Called from the Application so settings can see the channels before the first ring.
     * The service and the fallback notification call it again if the process started
     * without the Application. Existing channels are left as the user set them.
     */
    fun ensureCreated(context: Context) = ensureCreated(context, Build.VERSION.SDK_INT)

    internal fun ensureCreated(context: Context, sdkInt: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || sdkInt < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        LEGACY.forEach { manager.deleteNotificationChannel(it) }
        if (manager.getNotificationChannel(RING) == null) {
            manager.createNotificationChannel(
                NotificationChannel(RING, "Будильник смены", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Экран и кнопки сигнала смены. Звук идёт от будильника, а не от уведомления"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(null, null)
                    enableVibration(false)
                },
            )
        }
        if (sdkInt in Build.VERSION_CODES.S..Build.VERSION_CODES.S_V2 &&
            manager.getNotificationChannel(FALLBACK) == null
        ) {
            val audio = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            manager.createNotificationChannel(
                NotificationChannel(
                    FALLBACK,
                    "Будильник смены без точных будильников",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Звучит, пока не открыт экран будильника, когда точные будильники выключены"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), audio)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 600, 200, 600, 200, 800)
                },
            )
        }
    }
}

/**
 * Before the first unlock the credential-encrypted settings store is unavailable.
 * Snooze minutes then stay at the default and are not read from that store.
 */
internal suspend fun resolveSnoozeMinutes(
    userUnlocked: Boolean,
    readSettings: suspend () -> Int,
): Int {
    if (!userUnlocked) return UserSettings.DEFAULT_SNOOZE_MINUTES
    return readSettings()
}

internal suspend fun runThenStopRinging(stop: () -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } finally {
        stop()
    }
}

/**
 * Full-screen intent when the app may use one. Otherwise a high-priority heads-up
 * on the IMPORTANCE_HIGH ringing channel, with no full-screen intent.
 */
internal fun NotificationCompat.Builder.presentRinging(
    content: PendingIntent,
    fullScreen: Boolean,
): NotificationCompat.Builder = apply {
    setPriority(NotificationCompat.PRIORITY_MAX)
    setCategory(NotificationCompat.CATEGORY_ALARM)
    if (fullScreen) {
        setFullScreenIntent(content, true)
    }
}
