package com.walhalla.shiftalarm

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemDateActionsTest {
    @Test
    fun whitelistAcceptsZoneDateAndTimeSet() {
        assertTrue(SystemDateActions.isAllowed(SystemDateActions.TIMEZONE_CHANGED))
        assertTrue(SystemDateActions.isAllowed(SystemDateActions.DATE_CHANGED))
        assertTrue(SystemDateActions.isAllowed(SystemDateActions.TIME_SET))
        assertEquals(3, SystemDateActions.ALLOWED.size)
    }

    @Test
    fun whitelistRejectsNullAndUnknownActions() {
        assertFalse(SystemDateActions.isAllowed(null))
        assertFalse(SystemDateActions.isAllowed(""))
        assertFalse(SystemDateActions.isAllowed("android.intent.action.BOOT_COMPLETED"))
    }

    @Test
    fun todayOnUsesTheClockZoneAfterASwitch() {
        val instant = ZonedDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneId.of("Europe/Berlin")).toInstant()
        val berlin = Clock.fixed(instant, ZoneId.of("Europe/Berlin"))
        val newYork = Clock.fixed(instant, ZoneId.of("America/New_York"))
        assertEquals(LocalDate.of(2026, 6, 1), todayOn(berlin))
        assertEquals(LocalDate.of(2026, 6, 1), todayOn(newYork))
        val afterMidnightNy = Clock.fixed(
            Instant.parse("2026-06-02T04:00:00Z"),
            ZoneId.of("America/New_York"),
        )
        assertEquals(LocalDate.of(2026, 6, 2), todayOn(afterMidnightNy))
    }
}
