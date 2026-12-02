package com.walhalla.shiftalarm.core.model

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * System clock whose zone follows [ZoneId.systemDefault] on every call.
 * [Clock.systemDefaultZone] captures the zone at construction, so a live
 * process would keep the old zone after TIMEZONE_CHANGED.
 */
object SystemZoneClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)

    override fun instant(): Instant = Instant.now()
}
