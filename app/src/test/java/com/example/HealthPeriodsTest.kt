package com.example

import com.example.domain.model.DataSource
import com.example.domain.model.HealthMetricType
import com.example.domain.model.HealthPeriod
import com.example.domain.model.HealthPeriods
import com.example.domain.model.HealthRecord
import com.example.domain.model.sumStepsInPeriod
import com.example.domain.model.formatGoalProgressLabel
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HealthPeriodsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 12, 11, 14, 30, 0, 0, zone)

    @Test
    fun periodsUseLocalCalendarBoundaries() {
        val day = HealthPeriods.current(HealthPeriod.DAY, now, firstDayOfWeek = 1)
        val week = HealthPeriods.current(HealthPeriod.WEEK, now, firstDayOfWeek = 1)
        val month = HealthPeriods.current(HealthPeriod.MONTH, now, firstDayOfWeek = 1)

        assertEquals("2026-12-11T00:00+05:30[Asia/Kolkata]", day.start.atZone(zone).toString())
        assertEquals("2026-12-07T00:00+05:30[Asia/Kolkata]", week.start.atZone(zone).toString())
        assertEquals("2026-12-01T00:00+05:30[Asia/Kolkata]", month.start.atZone(zone).toString())
        assertEquals(11L, month.elapsedDays)
        assertEquals(7L, week.periodDays)
        assertEquals(31L, month.periodDays)
        assertNotEquals(day.start, week.start)
        assertNotEquals(week.start, month.start)
    }

    @Test
    fun dailyStepSumExcludesRecordsOutsideSelectedLocalPeriod() {
        val day = HealthPeriods.current(HealthPeriod.DAY, now, firstDayOfWeek = 1)
        val records = listOf(
            step("before", day.start.minusSeconds(1).toEpochMilli(), 500.0),
            step("today-a", day.start.plusSeconds(60).toEpochMilli(), 1_200.0),
            step("today-b", day.start.plusSeconds(120).toEpochMilli(), 800.0),
            step("future", day.endExclusive.plusSeconds(1).toEpochMilli(), 900.0),
            step("invalid", day.start.plusSeconds(180).toEpochMilli(), Double.NaN)
        )

        assertEquals(2_000L, sumStepsInPeriod(records, day))
    }

    @Test
    fun healthConnectDailyAggregateWinsOverManualTotalForSameDay() {
        val day = HealthPeriods.current(HealthPeriod.DAY, now, firstDayOfWeek = 1)
        val records = listOf(
            step("manual-old", day.start.plusSeconds(60).toEpochMilli(), 9_500.0, DataSource.MANUAL_ENTRY),
            step("manual-new", day.start.plusSeconds(120).toEpochMilli(), 10_000.0, DataSource.MANUAL_ENTRY),
            step("health-connect", day.start.plusSeconds(180).toEpochMilli(), 3_200.0, DataSource.HEALTH_CONNECT)
        )

        assertEquals(3_200L, sumStepsInPeriod(records, day))
    }

    @Test
    fun weeklyAndMonthlyTotalsUseDifferentLocalCalendarRanges() {
        val week = HealthPeriods.current(HealthPeriod.WEEK, now, firstDayOfWeek = 1)
        val month = HealthPeriods.current(HealthPeriod.MONTH, now, firstDayOfWeek = 1)
        val records = listOf(
            step("week-start", week.start.plusSeconds(60).toEpochMilli(), 1_000.0),
            step("week-mid", week.start.plusSeconds(4 * 86_400L).toEpochMilli(), 2_000.0),
            step("month-before-week", month.start.plusSeconds(86_400L).toEpochMilli(), 3_000.0),
            step("future", week.endExclusive.plusSeconds(1).toEpochMilli(), 8_000.0)
        )

        assertEquals(3_000L, sumStepsInPeriod(records, week))
        assertEquals(6_000L, sumStepsInPeriod(records, month))
    }

    @Test
    fun goalProgressLabelKeepsPercentLiteralAndFormatsGoal() {
        assertEquals("45% of 10,000", formatGoalProgressLabel(0.45f, 10_000L, Locale.US))
    }

    private fun step(
        id: String,
        timestamp: Long,
        value: Double,
        source: DataSource = DataSource.HEALTH_CONNECT
    ) = HealthRecord(
        id = id,
        type = HealthMetricType.STEPS,
        value = value,
        unit = "steps",
        timestamp = timestamp,
        source = source
    )
}
