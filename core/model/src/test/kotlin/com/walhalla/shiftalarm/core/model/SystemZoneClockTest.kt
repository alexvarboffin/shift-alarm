package com.walhalla.shiftalarm.core.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SystemZoneClockTest {
    private lateinit var previous: TimeZone

    @Before
    fun saveDefaultZone() {
        previous = TimeZone.getDefault()
    }

    @After
    fun restoreDefaultZone() {
        TimeZone.setDefault(previous)
    }

    @Test
    fun getZoneTracksSystemDefaultAfterTimezoneChange() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        assertEquals(ZoneId.of("Europe/Berlin"), SystemZoneClock.zone)
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        assertEquals(ZoneId.of("America/New_York"), SystemZoneClock.zone)
    }

    @Test
    fun restoreAfterZoneSwitchUsesSevenAmInTheNewZone() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val zone = SystemZoneClock.zone
        val pattern = daily(LocalDate.of(2026, 6, 1), LocalTime.of(7, 0))
        val nowBerlin = ZonedDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneId.of("Europe/Berlin"))
        val result = AlarmRestore.resolve(
            AlarmRestoreRequest(
                nowEpochMillis = nowBerlin.toInstant().toEpochMilli(),
                zone = zone,
                pattern = pattern,
            ),
        )
        assertEquals(ZoneId.of("America/New_York"), zone)
        assertEquals(
            ZonedDateTime.of(2026, 6, 1, 7, 0, 0, 0, ZoneId.of("America/New_York")).toInstant().toEpochMilli(),
            result.selected!!.epochMillis,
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
}
