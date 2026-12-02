package com.walhalla.shiftalarm.core.model

import java.time.Instant
import java.time.ZoneId

/** Input for the single next-alarm restore used after Stop, boot, and zone/clock changes. */
data class AlarmRestoreRequest(
    val nowEpochMillis: Long,
    val zone: ZoneId,
    val pattern: ShiftPattern?,
    val overrides: List<DayOverride> = emptyList(),
    val exceptions: List<AlarmException> = emptyList(),
    val pendingSnoozeEpochMillis: Long? = null,
    val pendingSnoozeShiftName: String = "",
)

data class AlarmRestoreResult(
    val selected: ScheduledTrigger?,
    val pendingSnoozeEpochMillis: Long?,
    val pendingSnoozeShiftName: String,
)

/**
 * Pure decision of the one alarm to arm. This object never schedules anything.
 * [scheduleNext] executes the result and is the only scheduling path: Stop, BOOT_COMPLETED,
 * TIME_SET and TIMEZONE_CHANGED all go through it (same PendingIntent request code).
 */
object AlarmRestore {
    fun resolve(request: AlarmRestoreRequest): AlarmRestoreResult {
        var snoozeEpoch = request.pendingSnoozeEpochMillis
        var snoozeName = request.pendingSnoozeShiftName
        if (snoozeEpoch != null && snoozeEpoch <= request.nowEpochMillis) {
            snoozeEpoch = null
            snoozeName = ""
        }
        val now = Instant.ofEpochMilli(request.nowEpochMillis).atZone(request.zone)
        val planned = request.pattern?.let { pattern ->
            NextAlarmPlanner.earliest(
                now = now,
                pattern = pattern,
                overrides = request.overrides.associateBy { it.date },
                alarmExceptions = request.exceptions.associateBy { it.date },
            )
        }
        val selected = NextTriggerSelector.select(
            nowEpochMillis = request.nowEpochMillis,
            snoozeEpochMillis = snoozeEpoch,
            snoozeShiftName = snoozeName,
            planned = planned,
        )
        return AlarmRestoreResult(
            selected = selected,
            pendingSnoozeEpochMillis = snoozeEpoch,
            pendingSnoozeShiftName = snoozeName,
        )
    }

    /** After Stop the snooze marker is gone; the next regular shift is armed immediately. */
    fun afterStop(request: AlarmRestoreRequest): AlarmRestoreResult =
        resolve(request.copy(pendingSnoozeEpochMillis = null, pendingSnoozeShiftName = ""))
}
