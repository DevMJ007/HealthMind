package com.example.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.text.NumberFormat
import java.util.Locale

enum class HealthPeriod(val label: String) {
    DAY("Day"),
    WEEK("Week"),
    MONTH("Month")
}

fun formatGoalProgressLabel(progressFraction: Float, goal: Long, locale: Locale = Locale.getDefault()): String {
    val percentage = (progressFraction.coerceIn(0f, 1f) * 100).toInt()
    return "$percentage% of ${NumberFormat.getIntegerInstance(locale).format(goal.coerceAtLeast(0L))}"
}

data class HealthPeriodRange(
    val period: HealthPeriod,
    val start: Instant,
    val endExclusive: Instant,
    val startDate: LocalDate,
    val currentDate: LocalDate,
    val zone: ZoneId
) {
    val elapsedDays: Long
        get() = ChronoUnit.DAYS.between(startDate, currentDate).coerceAtLeast(0L) + 1L

    /** Number of calendar days represented by the selected period, including future days. */
    val periodDays: Long
        get() = when (period) {
            HealthPeriod.DAY -> 1L
            HealthPeriod.WEEK -> 7L
            HealthPeriod.MONTH -> currentDate.lengthOfMonth().toLong()
        }

    fun contains(timestamp: Long): Boolean {
        val instant = Instant.ofEpochMilli(timestamp)
        return !instant.isBefore(start) && instant.isBefore(endExclusive)
    }

    fun displayLabel(locale: Locale = Locale.getDefault()): String {
        val formatter = DateTimeFormatter.ofPattern("MMM d", locale)
        val endLabel = currentDate.format(formatter)
        return when (period) {
            HealthPeriod.DAY -> "Today · $endLabel"
            HealthPeriod.WEEK -> if (startDate == currentDate) {
                "This week · $endLabel"
            } else {
                "This week · ${startDate.format(formatter)}–$endLabel"
            }
            HealthPeriod.MONTH -> "This month · ${startDate.format(formatter)}–$endLabel"
        }
    }
}

object HealthPeriods {
    fun current(
        period: HealthPeriod,
        now: ZonedDateTime = ZonedDateTime.now(),
        firstDayOfWeek: Int = WeekFields.ISO.firstDayOfWeek.value
    ): HealthPeriodRange {
        val zone = now.zone
        val today = now.toLocalDate()
        val startDate = when (period) {
            HealthPeriod.DAY -> today
            HealthPeriod.WEEK -> {
                val daysSinceWeekStart = (today.dayOfWeek.value - firstDayOfWeek + 7) % 7
                today.minusDays(daysSinceWeekStart.toLong())
            }
            HealthPeriod.MONTH -> today.withDayOfMonth(1)
        }
        return HealthPeriodRange(
            period = period,
            start = startDate.atStartOfDay(zone).toInstant(),
            endExclusive = now.toInstant(),
            startDate = startDate,
            currentDate = today,
            zone = zone
        )
    }
}

fun sumStepsInPeriod(records: List<HealthRecord>, range: HealthPeriodRange): Long =
    dailyStepTotalsByDate(records.filter { range.contains(it.timestamp) }, range.zone).values.sum()

fun dailyStepTotalsByDate(
    records: List<HealthRecord>,
    zone: ZoneId = ZoneId.systemDefault()
): Map<LocalDate, Long> = records.asSequence()
        .filter { it.type == HealthMetricType.STEPS }
        .filter { it.value.isFinite() && it.value >= 0.0 && it.source != DataSource.DOCUMENT_EXTRACTION }
        .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
        .mapValues { (_, dayRecords) ->
            val healthConnect = dayRecords.filter { it.source == DataSource.HEALTH_CONNECT }
            val authoritative = if (healthConnect.isNotEmpty()) healthConnect else dayRecords
                .filter { it.source == DataSource.MANUAL_ENTRY }
                .maxByOrNull { it.timestamp }
                ?.let(::listOf)
                .orEmpty()
            authoritative.sumOf { it.value.toLong() }
        }

/**
 * Active calories are daily totals, not additive log entries. A manual entry is the user's
 * corrected total for that date, so it takes precedence over synced or extracted totals.
 */
fun dailyActiveCaloriesByDate(
    records: List<HealthRecord>,
    zone: ZoneId = ZoneId.systemDefault()
): Map<LocalDate, Double> = records.asSequence()
    .filter { it.type == HealthMetricType.CALORIES }
    .filter { it.value.isFinite() && it.value >= 0.0 }
    .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
    .mapValues { (_, dayRecords) ->
        val manualEntry = dayRecords
            .filter { it.source == DataSource.MANUAL_ENTRY }
            .maxByOrNull { it.timestamp }
        if (manualEntry != null) {
            manualEntry.value
        } else {
            val healthConnect = dayRecords.filter { it.source == DataSource.HEALTH_CONNECT }
            if (healthConnect.isNotEmpty()) {
                healthConnect.sumOf { it.value }
            } else {
                dayRecords.maxByOrNull { it.timestamp }?.value ?: 0.0
            }
        }
    }

/** Keeps only the newest manual calorie total visible for each local calendar day. */
fun latestDailyManualCalories(
    records: List<HealthRecord>,
    zone: ZoneId = ZoneId.systemDefault()
): List<HealthRecord> {
    val latestIds = records.asSequence()
        .filter { it.type == HealthMetricType.CALORIES && it.source == DataSource.MANUAL_ENTRY }
        .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
        .values
        .mapNotNull { dayRecords -> dayRecords.maxWithOrNull(compareBy<HealthRecord> { it.timestamp }.thenBy { it.id })?.id }
        .toSet()

    return records.filter {
        it.type != HealthMetricType.CALORIES || it.source != DataSource.MANUAL_ENTRY || it.id in latestIds
    }
}
