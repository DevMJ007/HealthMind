package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.HealthMetricType
import com.example.domain.model.HealthPeriod
import com.example.domain.model.HealthPeriods
import com.example.domain.model.MetricStatus
import com.example.domain.model.dailyStepTotalsByDate
import com.example.domain.model.formatGoalProgressLabel
import com.example.ui.HealthMindViewModel
import com.example.ui.rememberCurrentLocalDate
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.*

// -------------------------------------------------------------------------
// 1. Activity Detail Screen (Screen 5)
// -------------------------------------------------------------------------
@Composable
fun ActivityDetailScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val dailyStepTotal by viewModel.dailyStepTotal.collectAsState()
    val hourlyStepTotals by viewModel.hourlyStepTotals.collectAsState()
    val goals by viewModel.goals.collectAsState()
    val autoSyncEnabled by viewModel.autoSync.collectAsState()
    val currentDate = rememberCurrentLocalDate()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Day", "Week", "Month")
    val selectedPeriod = when (selectedTab) {
        1 -> HealthPeriod.WEEK
        2 -> HealthPeriod.MONTH
        else -> HealthPeriod.DAY
    }
    val range = HealthPeriods.current(
        selectedPeriod,
        now = ZonedDateTime.now(ZoneId.systemDefault()).with(currentDate)
    )
    val stepRecords = uiState.records.filter {
        it.type == HealthMetricType.STEPS && range.contains(it.timestamp) && it.value.isFinite() && it.value >= 0.0
    }
    val storedStepTotalsByDay = dailyStepTotalsByDate(stepRecords, range.zone)
    val stepsByDay = storedStepTotalsByDay.toMutableMap()
    if (dailyStepTotal > 0L) stepsByDay[range.currentDate] = dailyStepTotal
    // Show elapsed local dates only; future days are not zero-activity days.
    val chartDates = (0 until range.elapsedDays.toInt()).map { range.startDate.plusDays(it.toLong()) }
    // Use the same live total as the dashboard for today. The persisted aggregate can
    // lag Health Connect until the next full sync, so prefer the live query when present.
    val stepsValue = if (selectedPeriod == HealthPeriod.DAY && dailyStepTotal > 0L) {
        dailyStepTotal
    } else {
        chartDates.sumOf { stepsByDay[it] ?: 0L }
    }
    val hasStepData = stepsValue > 0L
    val goalForTab = (goals.dailySteps.toLong().coerceAtLeast(1L) * range.elapsedDays).coerceAtLeast(1L)
    val progressFraction = (stepsValue.toFloat() / goalForTab.toFloat()).coerceIn(0f, 1f)
    val latestCalories = uiState.records
        .filter { it.type == HealthMetricType.CALORIES && range.contains(it.timestamp) && it.value.isFinite() }
        .maxByOrNull { it.timestamp }
    val isHourlyChart = selectedPeriod == HealthPeriod.DAY
    val hourlyChartAvailable = hourlyStepTotals.isNotEmpty() && hourlyStepTotals.any { it > 0L }
    val chartValues = if (isHourlyChart) {
        hourlyStepTotals
    } else {
        chartDates.map { stepsByDay[it] ?: 0L }
    }
    val maxChartValue = chartValues.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val chartBars = chartValues.map { it.toFloat() / maxChartValue }
    val chartLabels = if (isHourlyChart) {
        listOf("12 AM", "6 AM", "12 PM", "6 PM", "Now")
    } else if (chartDates.size <= 1) {
        listOf("Today")
    } else {
        listOf(
            chartDates.first().format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())),
            chartDates[chartDates.size / 2].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())),
            chartDates.last().format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
        ).distinct()
    }
    val baseline = uiState.baselines[HealthMetricType.STEPS]
    val stepsBaseline = if (baseline != null && baseline.sampleCount >= 3) baseline else null

    LaunchedEffect(viewModel, autoSyncEnabled) {
        if (autoSyncEnabled) viewModel.syncHealthConnectNow(showNotifications = false)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        DetailHeader(title = "Activity", onBack = onBack)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { TimeTabSelector(tabs = tabs, selectedIndex = selectedTab, onSelect = { selectedTab = it }) }
            item { DateNavigator(dateText = range.displayLabel()) }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { viewModel.syncHealthConnectNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh")
                    }
                }
            }
            if (uiState.syncState.status in setOf(
                    com.example.data.repository.HealthConnectSyncStatus.SYNC_ERROR,
                    com.example.data.repository.HealthConnectSyncStatus.PERMISSION_REQUIRED,
                    com.example.data.repository.HealthConnectSyncStatus.UNAVAILABLE
                )
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmSurface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = uiState.syncState.message.ifBlank { "Health data is not available yet." },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    if (uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.PERMISSION_REQUIRED) {
                                        viewModel.setHealthConnectSetupOpen(true)
                                    } else {
                                        viewModel.syncHealthConnectNow()
                                    }
                                }
                            ) {
                                Text(if (uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.PERMISSION_REQUIRED) "Connect" else "Retry")
                            }
                        }
                    }
                }
            }

            // Circular Step Progress Ring (real data or empty state)
            item {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasStepData) {
                        CircularGoalProgress(
                            progress = progressFraction,
                            primaryText = "%,d".format(stepsValue),
                            secondaryText = when (selectedTab) {
                                0 -> "Today's Steps"
                                1 -> "Week to Date"
                                2 -> "Month to Date"
                                else -> "Steps"
                            },
                            subText = formatGoalProgressLabel(progressFraction, goalForTab),
                            progressColor = CategoryOrange,
                            trackColor = CategoryOrangeBg,
                            size = 190.dp
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularGoalProgress(
                                progress = 0f,
                                primaryText = "No data",
                                secondaryText = "Steps",
                                subText = "No step records available for this period",
                                progressColor = CategoryOrange,
                                trackColor = CategoryOrangeBg,
                                size = 190.dp
                            )
                            TextButton(onClick = { viewModel.syncHealthConnectNow() }) {
                                Text("Check Health Connect access")
                            }
                        }
                    }
                }
            }

            // Stat Cards Row (real values only)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatCard(
                        title = "Period total",
                        value = if (hasStepData) "%,d".format(stepsValue) else "No data",
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Calories",
                        value = latestCalories?.value?.toInt()?.let { "$it kcal" } ?: "No data",
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Days with data",
                        value = chartDates.count { (stepsByDay[it] ?: 0L) > 0L }.toString(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            if (isHourlyChart) "HOURLY STEPS" else "DAILY STEPS",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        if (isHourlyChart && !hourlyChartAvailable) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(100.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "Hourly breakdown is not available from the connected step source yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextTertiary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            HourlyBarChart(bars = chartBars, labels = chartLabels, barColor = CategoryOrange)
                        }
                        Text(
                            text = if (isHourlyChart) {
                                "${range.displayLabel()} · local clock hours"
                            } else {
                                "${range.displayLabel()} · local calendar dates"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }

            // Personal Baseline Card (real baseline)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "PERSONAL BASELINE",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (stepsBaseline != null) {
                            Text(
                                text = "Average: ${String.format(Locale.US, "%,.0f", stepsBaseline.averageValue)} steps/day (${stepsBaseline.sampleCount} days)",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            StatusBadge(status = stepsBaseline.status)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stepsBaseline.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        } else {
                            Text(
                                text = "Not enough data to establish your personal activity baseline. At least 3 recorded days are required.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 2. Sleep Detail Screen (Screen 6)
// -------------------------------------------------------------------------
@Composable
fun SleepDetailScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val goals by viewModel.goals.collectAsState()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Day", "Week", "Month")
    val selectedPeriod = when (selectedTab) {
        1 -> HealthPeriod.WEEK
        2 -> HealthPeriod.MONTH
        else -> HealthPeriod.DAY
    }
    val range = HealthPeriods.current(selectedPeriod)
    fun sessionEnd(record: com.example.domain.model.HealthRecord) =
        record.timestamp + (record.value * 3_600_000.0).toLong()
    val sleepRecords = uiState.records.filter {
        it.type == HealthMetricType.SLEEP && it.value.isFinite() && it.value > 0.0 &&
            range.contains(sessionEnd(it))
    }
    val totalSleepHours = sleepRecords.sumOf { it.value }
    val latestSleep = sleepRecords.maxByOrNull(::sessionEnd)
    val baseline = uiState.baselines[HealthMetricType.SLEEP]
    val sleepBaseline = if (baseline != null && baseline.sampleCount >= 3) baseline else null
    val goalForPeriod = (goals.sleepHours * range.elapsedDays).coerceAtLeast(1f)
    val sleepProgress = (totalSleepHours.toFloat() / goalForPeriod).coerceIn(0f, 1f)
    val sleepByDay = sleepRecords.groupBy {
        Instant.ofEpochMilli(sessionEnd(it)).atZone(range.zone).toLocalDate()
    }.mapValues { (_, records) -> records.sumOf { it.value } }
    val chartDates = (0 until range.elapsedDays.toInt()).map { range.startDate.plusDays(it.toLong()) }
    val maxSleepHours = chartDates.maxOfOrNull { sleepByDay[it] ?: 0.0 }?.coerceAtLeast(1.0) ?: 1.0
    val chartBars = chartDates.map { ((sleepByDay[it] ?: 0.0) / maxSleepHours).toFloat() }
    val chartLabels = if (chartDates.size <= 1) listOf("Today") else listOf(
        chartDates.first().format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())),
        chartDates[chartDates.size / 2].format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())),
        chartDates.last().format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    ).distinct()
    val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    val latestStart = latestSleep?.let { Instant.ofEpochMilli(it.timestamp).atZone(range.zone).format(timeFormat) }
    val latestEnd = latestSleep?.let { Instant.ofEpochMilli(sessionEnd(it)).atZone(range.zone).format(timeFormat) }
    val latestSource = latestSleep?.note?.let { Regex("(?:^|;)source=([^;]+)").find(it)?.groupValues?.getOrNull(1) }
    val sleepStages = latestSleep?.note.orEmpty().let { note ->
        Regex("stage_(\\d+)_minutes=(\\d+)").findAll(note).mapNotNull { match ->
            val stage = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val minutes = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            stage to minutes
        }.toList()
    }
    val sleepPermissionGranted = HealthMetricType.SLEEP in uiState.syncState.grantedCategories
    LaunchedEffect(viewModel) { viewModel.syncHealthConnectNow(showNotifications = false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        DetailHeader(title = "Sleep", onBack = onBack)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { TimeTabSelector(tabs = tabs, selectedIndex = selectedTab, onSelect = { selectedTab = it }) }
            item { DateNavigator(dateText = range.displayLabel()) }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = uiState.syncState.lastSyncTime?.let {
                            "Last updated ${SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(it))}"
                        } ?: "Not synced yet",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary
                    )
                    TextButton(onClick = { viewModel.syncHealthConnectNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh")
                    }
                }
            }

            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (sleepRecords.isNotEmpty()) {
                        val h = totalSleepHours.toInt()
                        val m = ((totalSleepHours % 1) * 60).toInt()
                        CircularGoalProgress(
                            progress = sleepProgress,
                            primaryText = "${h}h ${m}m",
                            secondaryText = "Period Sleep",
                            subText = "${sleepRecords.size} recorded session(s) · goal ${goalForPeriod.toInt()} h",
                            progressColor = CategoryPurple,
                            trackColor = CategoryPurpleBg,
                            size = 190.dp
                        )
                    } else {
                        val emptyMessage = when {
                            !sleepPermissionGranted -> "Sleep permission is not granted in Health Connect."
                            uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.SYNC_ERROR -> uiState.syncState.message
                            else -> "No sleep records were found for ${range.displayLabel().lowercase(Locale.getDefault())}. Missing records do not mean you did not sleep."
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularGoalProgress(
                                progress = 0f,
                                primaryText = "No data",
                                secondaryText = "Period Sleep",
                                subText = emptyMessage,
                                progressColor = CategoryPurple,
                                trackColor = CategoryPurpleBg,
                                size = 190.dp
                            )
                            if (!sleepPermissionGranted) {
                                TextButton(onClick = { viewModel.setHealthConnectSetupOpen(true) }) {
                                    Text("Review Health Connect access")
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatCard(
                        title = "Period sessions",
                        value = sleepRecords.size.toString(),
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Baseline avg",
                        value = sleepBaseline?.let {
                            "${it.averageValue.toInt()}h ${((it.averageValue % 1) * 60).toInt()}m"
                        } ?: "No data",
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Status",
                        value = sleepBaseline?.status?.name?.lowercase()?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Establishing",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("SLEEP HISTORY", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = TextSecondary)
                        Spacer(modifier = Modifier.height(12.dp))
                        HourlyBarChart(bars = chartBars, labels = chartLabels, barColor = CategoryPurple)
                        Text(range.displayLabel(), style = MaterialTheme.typography.labelSmall, color = TextTertiary, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }

            if (latestSleep != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmSurface),
                        shape = RoundedCornerShape(20.dp),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("LATEST SESSION", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = TextSecondary)
                            Text("${latestStart ?: "Start unavailable"} – ${latestEnd ?: "Wake time unavailable"}", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("Source: ${latestSource ?: "Not reported by the source"}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            Spacer(Modifier.height(4.dp))
                            Text("Sleep stages", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                            if (sleepStages.isEmpty()) {
                                Text("Stages were not included in this sleep record.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            } else {
                                sleepStages.forEach { (stage, minutes) ->
                                    val label = when (stage) {
                                        1, 7 -> "Awake"
                                        2 -> "Sleep (stage unspecified)"
                                        3 -> "Out of bed"
                                        4 -> "Light"
                                        5 -> "Deep"
                                        6 -> "REM"
                                        else -> "Unknown stage"
                                    }
                                    Text("$label · ${minutes / 60}h ${minutes % 60}m", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            // Baseline explanation
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "PERSONAL SLEEP BASELINE",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (sleepBaseline != null) {
                            StatusBadge(status = sleepBaseline.status)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = sleepBaseline.explanation,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        } else {
                            Text(
                                text = "Not enough sleep data yet to establish a personal baseline. At least 3 recorded sessions are required.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 3. Heart Health Detail Screen (Screen 7)
// -------------------------------------------------------------------------
@Composable
fun HeartHealthScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Day", "Week", "Month")
    val selectedPeriod = when (selectedTab) {
        1 -> HealthPeriod.WEEK
        2 -> HealthPeriod.MONTH
        else -> HealthPeriod.DAY
    }
    val range = HealthPeriods.current(selectedPeriod, ZonedDateTime.now(ZoneId.systemDefault()))
    val hrRecords = uiState.records.filter {
        it.type == HealthMetricType.HEART_RATE && range.contains(it.timestamp) && it.value.isFinite() && it.value > 0.0
    }
    val latestHr = hrRecords.maxByOrNull { it.timestamp }
    val baseline = uiState.baselines[HealthMetricType.HEART_RATE]
    val hrBaseline = if (baseline != null && baseline.sampleCount >= 3) baseline else null
    val hrValues = hrRecords.map { it.value }
    val rangeDurationMillis = (range.endExclusive.toEpochMilli() - range.start.toEpochMilli()).coerceAtLeast(1L)
    val heartRateChartPoints = if (selectedPeriod == HealthPeriod.DAY) {
        hrRecords.map { record ->
            ((record.timestamp - range.start.toEpochMilli()).toDouble() / rangeDurationMillis).toFloat() to record.value
        }
    } else {
        hrRecords.groupBy { Instant.ofEpochMilli(it.timestamp).atZone(range.zone).toLocalDate() }
            .map { (date, readings) ->
                val midpoint = date.atStartOfDay(range.zone).toInstant().toEpochMilli() + 12 * 60 * 60 * 1000L
                ((midpoint - range.start.toEpochMilli()).toDouble() / rangeDurationMillis).toFloat() to
                    readings.map { it.value }.average()
            }
    }
    val dateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
    val chartStartLabel = if (selectedPeriod == HealthPeriod.DAY) "12 AM" else range.startDate.format(dateFormatter)
    val chartEndLabel = if (selectedPeriod == HealthPeriod.DAY) "Now" else range.currentDate.format(dateFormatter)

    val hasData = latestHr != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        DetailHeader(title = "Heart Health", onBack = onBack)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { TimeTabSelector(tabs = tabs, selectedIndex = selectedTab, onSelect = { selectedTab = it }) }
            item { DateNavigator(dateText = range.displayLabel()) }

            // Big Heart BPM Display (real data or empty state)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(22.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(CategoryRedBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Favorite,
                                contentDescription = null,
                                tint = CategoryRed,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (hasData) {
                            Text(
                                text = "${latestHr.value.toInt()} bpm",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 32.sp
                                ),
                                color = TextPrimary
                            )
                            if (hrBaseline != null) {
                                StatusBadge(status = hrBaseline.status)
                            }
                        } else {
                            Text(
                                text = "No data",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 32.sp
                                ),
                                color = TextTertiary
                            )
                            Text(
                                text = "No heart-rate records available",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        if (hasData) {
                            HeartRatePeriodChart(
                                points = heartRateChartPoints,
                                startLabel = chartStartLabel,
                                endLabel = chartEndLabel
                            )
                        } else {
                            Text(
                                text = "Connect a compatible health source to see your heart-rate trend.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // Stat Row: min / max / average (computed from real records)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatCard(
                        title = "Min",
                        value = hrValues.minOrNull()?.let { "${it.toInt()} bpm" } ?: "No data",
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Max",
                        value = hrValues.maxOrNull()?.let { "${it.toInt()} bpm" } ?: "No data",
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Average",
                        value = hrValues.averageOrNull()?.let { "${it.toInt()} bpm" } ?: "No data",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Heart Rate Insights (baseline-based, only if real baseline exists)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Favorite, contentDescription = null, tint = CategoryRed, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Heart Rate Insights",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        if (hrBaseline != null) {
                            Text(
                                text = hrBaseline.explanation,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Based on ${hrBaseline.sampleCount} recorded measurements over the last 30 days.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary
                            )
                        } else {
                            Text(
                                text = "Not enough heart-rate data to provide personal insights. At least 3 recorded measurements are required to establish your baseline.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun List<Double>.averageOrNull(): Double? = if (isEmpty()) null else average()

// -------------------------------------------------------------------------
// 4. Mental Health Screen (Screen 9)
// -------------------------------------------------------------------------
@Composable
fun MentalHealthScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Mood", "Stress", "Journal")
    var selectedMoodIndex by remember { mutableStateOf(-1) } // no default selection
    var reflectionText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        DetailHeader(title = "Mental Health", onBack = onBack)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { TimeTabSelector(tabs = tabs, selectedIndex = selectedTab, onSelect = { selectedTab = it }) }
            item { DateNavigator(dateText = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.US).format(Date()) }) }

            // Mood Selector (user input, not fake data)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(22.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "How are you feeling today?",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        MoodSelectorRow(
                            selectedMoodIndex = selectedMoodIndex,
                            onSelectMood = { selectedMoodIndex = it }
                        )
                        if (selectedMoodIndex >= 0) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Surface(
                                color = WarmSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Mood logged for today. Thank you for checking in.",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                    ),
                                    color = PrimaryTerracotta,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Today's Reflection (user input)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Today's Reflection",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Icon(Icons.Default.Edit, contentDescription = null, tint = PrimaryTerracotta, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = reflectionText,
                            onValueChange = { reflectionText = it },
                            placeholder = { Text("Write about your day, gratitude, or thoughts...") },
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 5. Cycle Tracking Screen (Screen 10)
// -------------------------------------------------------------------------
@Composable
fun CycleTrackingScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Cycle", "Insights", "Reminders")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        DetailHeader(title = "Cycle Tracking", onBack = onBack)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { TimeTabSelector(tabs = tabs, selectedIndex = selectedTab, onSelect = { selectedTab = it }) }

            // Empty state - no cycle data is ever fabricated
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocalFlorist,
                            contentDescription = null,
                            tint = CategoryPink,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No cycle data recorded",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Cycle tracking data will appear here once you record entries or connect a compatible health source through Health Connect.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 6. Nutrition & Hydration Screen (Screen 11)
// -------------------------------------------------------------------------
@Composable
fun NutritionHydrationScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit,
    initialTab: Int = 0
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab.coerceIn(0, 1)) }
    val tabs = listOf("Calories", "Hydration")

    val calorieRecords = uiState.records.filter { it.type == HealthMetricType.CALORIES }
    val hydrationRecords = uiState.records.filter { it.type == HealthMetricType.HYDRATION }
    val localZone = ZoneId.systemDefault()
    val today = LocalDate.now(localZone)
    val todaysCalories = calorieRecords.asSequence()
        .filter { it.value.isFinite() && it.value >= 0.0 }
        .filter { Instant.ofEpochMilli(it.timestamp).atZone(localZone).toLocalDate() == today }
        .sumOf { it.value }
    val hasTodaysCalories = todaysCalories > 0.0
    val latestHydration = hydrationRecords.maxByOrNull { it.timestamp }

    val calorieGoal = HealthMetricType.CALORIES.standardBaseline
    val hydrationGoal = 2500.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        DetailHeader(title = "Active Calories & Hydration", onBack = onBack)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { TimeTabSelector(tabs = tabs, selectedIndex = selectedTab, onSelect = { selectedTab = it }) }
            item { DateNavigator(dateText = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.US).format(Date()) }) }

            // Calorie / Water Progress Ring (real data or empty state)
            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (selectedTab == 0) {
                        if (hasTodaysCalories) {
                            CircularGoalProgress(
                                progress = (todaysCalories / calorieGoal).coerceIn(0.0, 1.0).toFloat(),
                                primaryText = String.format(Locale.US, "%,.0f", todaysCalories),
                                secondaryText = "of ${String.format(Locale.US, "%,.0f", calorieGoal)} kcal",
                                subText = "Active calories today",
                                progressColor = CategoryGreen,
                                trackColor = CategoryGreenBg,
                                size = 190.dp
                            )
                        } else {
                            CircularGoalProgress(
                                progress = 0f,
                                primaryText = "No data",
                                secondaryText = "Calories",
                                subText = "Connect Health Connect or log manually",
                                progressColor = CategoryGreen,
                                trackColor = CategoryGreenBg,
                                size = 190.dp
                            )
                        }
                    } else {
                        val hyd = latestHydration?.value
                        if (hyd != null) {
                            CircularGoalProgress(
                                progress = (hyd / hydrationGoal).coerceIn(0.0, 1.0).toFloat(),
                                primaryText = "${hyd.toInt()} mL",
                                secondaryText = "of ${hydrationGoal.toInt()} mL",
                                subText = "Latest recorded intake",
                                progressColor = CategoryBlue,
                                trackColor = CategoryBlueBg,
                                size = 190.dp
                            )
                        } else {
                            CircularGoalProgress(
                                progress = 0f,
                                primaryText = "No data",
                                secondaryText = "Hydration",
                                subText = "Connect Health Connect or log manually",
                                progressColor = CategoryBlue,
                                trackColor = CategoryBlueBg,
                                size = 190.dp
                            )
                        }
                    }
                }
            }

            // Record counts
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatCard(
                        title = if (selectedTab == 0) "Calorie records today" else "Hydration records",
                        value = (if (selectedTab == 0) calorieRecords.count {
                            Instant.ofEpochMilli(it.timestamp).atZone(localZone).toLocalDate() == today
                        } else hydrationRecords.size).toString(),
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Status",
                        value = "Manual or Health Connect",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Empty state guidance
            if ((selectedTab == 0 && !hasTodaysCalories) || (selectedTab == 1 && latestHydration == null)) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmSurface),
                        shape = RoundedCornerShape(16.dp),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (selectedTab == 0) "No active-calorie records available today." else "No hydration records available.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Connect Health Connect or use 'Log Data' on the dashboard to record entries manually.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// Helper Components
// -------------------------------------------------------------------------
@Composable
fun DetailHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
        }
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary
        )
    }
}

@Composable
fun TimeTabSelector(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(WarmSurface)
            .border(1.dp, WarmBorder, RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        tabs.forEachIndexed { index, title ->
            val isSelected = selectedIndex == index
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) PrimaryTerracotta else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (isSelected) WarmSurface else TextSecondary
                )
            }
        }
    }
}

@Composable
fun DateNavigator(dateText: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = dateText,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = TextPrimary,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
    }
}

@Composable
fun MiniStatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        shape = RoundedCornerShape(16.dp),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(text = title, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
        }
    }
}

@Composable
fun StagePill(label: String, time: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = color)
            Text(text = time, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
        }
    }
}

@Composable
fun LegendItem(dotColor: Color, title: String, sub: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Spacer(modifier = Modifier.width(6.dp))
        Column {
            Text(text = title, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
            Text(text = sub, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextSecondary)
        }
    }
}
