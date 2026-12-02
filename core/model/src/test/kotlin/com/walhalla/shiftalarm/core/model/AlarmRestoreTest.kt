package com.walhalla.shiftalarm.core.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRestoreTest {
    private val berlin: ZoneId = ZoneId.of("Europe/Berlin")
    private val newYork: ZoneId = ZoneId.of("America/New_York")

    @Test
    fun stopThenBootCompletedArmsTheSameSingleAlarm() {
        val pattern = daily(LocalDate.of(2026, 6, 1), LocalTime.of(7, 0))
        val now = ZonedDateTime.of(2026, 6, 1, 8, 0, 0, 0, berlin)
        val request = request(now, pattern, berlin, snoozeAt = now.toInstant().toEpochMilli() + 10 * 60_000L)
        val afterStop = AlarmRestore.afterStop(request)
        val afterBoot = AlarmRestore.resolve(
            request.copy(pendingSnoozeEpochMillis = null, pendingSnoozeShiftName = ""),
        )
        assertNotNull(afterStop.selected)
        assertFalse(afterStop.selected!!.snooze)
        assertEquals(afterStop.selected, afterBoot.selected)
        assertEquals(
            ZonedDateTime.of(2026, 6, 2, 7, 0, 0, 0, berlin).toInstant().toEpochMilli(),
            afterStop.selected!!.epochMillis,
        )
        assertEquals(null, afterStop.pendingSnoozeEpochMillis)
        assertEquals(null, afterBoot.pendingSnoozeEpochMillis)
    }

    @Test
    fun rebootDuringSnoozeRestoresSnoozeAndKeepsTheNextRegularAlarm() {
        val pattern = daily(LocalDate.of(2026, 6, 1), LocalTime.of(7, 0))
        val now = ZonedDateTime.of(2026, 6, 1, 8, 0, 0, 0, berlin)
        val snoozeAt = now.toInstant().toEpochMilli() + 10 * 60_000L
        val afterBoot = AlarmRestore.resolve(request(now, pattern, berlin, snoozeAt = snoozeAt, snoozeName = "День"))
        assertTrue(afterBoot.selected!!.snooze)
        assertEquals(snoozeAt, afterBoot.selected!!.epochMillis)
        assertEquals(snoozeAt, afterBoot.pendingSnoozeEpochMillis)
        val regular = AlarmRestore.afterStop(request(now, pattern, berlin, snoozeAt = snoozeAt, snoozeName = "День"))
        assertFalse(regular.selected!!.snooze)
        assertEquals(
            ZonedDateTime.of(2026, 6, 2, 7, 0, 0, 0, berlin).toInstant().toEpochMilli(),
            regular.selected!!.epochMillis,
        )
        assertTrue(regular.selected!!.epochMillis > snoozeAt)
    }

    @Test
    fun stopBeforeBerlinSpringForwardKeepsTheCorrectNextTrigger() {
        val day = LocalDate.of(2026, 3, 29)
        val pattern = daily(day, LocalTime.of(7, 0))
        val now = ZonedDateTime.of(day, LocalTime.of(1, 0), berlin)
        val result = AlarmRestore.afterStop(request(now, pattern, berlin))
        assertEquals(
            ZonedDateTime.of(day, LocalTime.of(7, 0), berlin).toInstant().toEpochMilli(),
            result.selected!!.epochMillis,
        )
        assertFalse(result.selected!!.snooze)
    }

    @Test
    fun stopBeforeBerlinFallBackUsesTheEarlierOffset() {
        val day = LocalDate.of(2026, 10, 25)
        val pattern = daily(day, LocalTime.of(2, 30))
        val now = ZonedDateTime.of(day, LocalTime.of(1, 0), berlin)
        val result = AlarmRestore.afterStop(request(now, pattern, berlin))
        val trigger = ZonedDateTime.of(day, LocalTime.of(2, 30), berlin)
        assertEquals(trigger.toInstant().toEpochMilli(), result.selected!!.epochMillis)
        assertEquals(trigger.offset, trigger.withEarlierOffsetAtOverlap().offset)
    }

    @Test
    fun timezoneChangeAfterStopRecomputesTheNextLocalTrigger() {
        val pattern = daily(LocalDate.of(2026, 6, 1), LocalTime.of(7, 0))
        val nowBerlin = ZonedDateTime.of(2026, 6, 1, 8, 0, 0, 0, berlin)
        val afterStop = AlarmRestore.afterStop(request(nowBerlin, pattern, berlin))
        assertEquals(
            ZonedDateTime.of(2026, 6, 2, 7, 0, 0, 0, berlin).toInstant().toEpochMilli(),
            afterStop.selected!!.epochMillis,
        )
        val afterZoneChange = AlarmRestore.resolve(
            request(nowBerlin, pattern, berlin).copy(zone = newYork),
        )
        assertEquals(
            ZonedDateTime.of(2026, 6, 1, 7, 0, 0, 0, newYork).toInstant().toEpochMilli(),
            afterZoneChange.selected!!.epochMillis,
        )
    }

    private fun daily(start: LocalDate, time: LocalTime): ShiftPattern {
        val shift = ShiftType(
            id = "daily",
            kind = ShiftKind.DAY,
            name = "День",
            colorLight = 0L,
            colorDark = 0L,
            startTime = time,
            alarmLeadMinutes = 0,
        )
        return ShiftTemplates.custom("daily", "Каждый день", start, listOf(shift))
    }

    private fun request(
        now: ZonedDateTime,
        pattern: ShiftPattern,
        zone: ZoneId,
        snoozeAt: Long? = null,
        snoozeName: String = "",
    ): AlarmRestoreRequest = AlarmRestoreRequest(
        nowEpochMillis = now.toInstant().toEpochMilli(),
        zone = zone,
        pattern = pattern,
        pendingSnoozeEpochMillis = snoozeAt,
        pendingSnoozeShiftName = snoozeName,
    )
}
