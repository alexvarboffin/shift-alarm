package com.walhalla.shiftalarm.feature.schedule

import com.walhalla.shiftalarm.core.model.DayOverride
import com.walhalla.shiftalarm.core.model.HomeWidgetRefresher
import com.walhalla.shiftalarm.core.model.ShiftPattern
import com.walhalla.shiftalarm.core.model.ShiftRepository
import com.walhalla.shiftalarm.core.model.ShiftType
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleTodayTest {
    @Test
    fun dateTickRecomputesTodayFromTheClock() {
        val clock = AdjustableClock(
            ZonedDateTime.of(2026, 6, 1, 8, 0, 0, 0, ZoneId.of("Europe/Berlin")).toInstant(),
            ZoneId.of("Europe/Berlin"),
        )
        val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val viewModel = ScheduleViewModel(
            repository = EmptyShiftRepository(),
            widgetRefresher = object : HomeWidgetRefresher { override suspend fun refresh() = Unit },
            clock = clock,
            scopeOverride = scope,
            dateTicks = ticks,
        )
        val job = scope.launch { viewModel.uiState.collect {} }
        try {
            assertEquals(LocalDate.of(2026, 6, 1), viewModel.uiState.value.today)
            clock.instantValue = Instant.parse("2026-06-02T04:00:00Z")
            clock.zoneValue = ZoneId.of("America/New_York")
            ticks.tryEmit(Unit)
            assertEquals(LocalDate.of(2026, 6, 2), viewModel.uiState.value.today)
        } finally {
            job.cancel()
            scope.cancel()
        }
    }
}

private class AdjustableClock(
    @Volatile var instantValue: Instant,
    @Volatile var zoneValue: ZoneId,
) : Clock() {
    override fun getZone(): ZoneId = zoneValue
    override fun withZone(zone: ZoneId): Clock = AdjustableClock(instantValue, zone)
    override fun instant(): Instant = instantValue
}

private class EmptyShiftRepository : ShiftRepository {
    override fun observePatterns(): Flow<List<ShiftPattern>> = MutableStateFlow(emptyList())
    override fun observeActivePattern(): Flow<ShiftPattern?> = MutableStateFlow(null)
    override fun observeShiftTypes(): Flow<List<ShiftType>> = MutableStateFlow(emptyList())
    override fun observeOverrides(): Flow<List<DayOverride>> = MutableStateFlow(emptyList())
    override suspend fun upsertPattern(pattern: ShiftPattern) = Unit
    override suspend fun setActivePattern(patternId: String?) = Unit
    override suspend fun saveAndActivate(pattern: ShiftPattern) = Unit
    override suspend fun upsertOverride(override: DayOverride) = Unit
    override suspend fun deleteOverride(date: LocalDate) = Unit
}
