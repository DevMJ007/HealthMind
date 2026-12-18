package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.*
import com.example.healthconnect.HealthConnectConnectionState
import com.example.ui.HealthMindViewModel
import com.example.ui.rememberCurrentLocalDate
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.*

private fun HealthCategory.displayLabel(): String = when (this) {
    HealthCategory.ACTIVITY -> "Activity"
    HealthCategory.VITALS -> "Vitals"
    HealthCategory.SLEEP -> "Sleep"
    HealthCategory.BODY -> "Body"
    HealthCategory.LIFESTYLE -> "Lifestyle"
}

@Composable
fun HealthScreen(
    viewModel: HealthMindViewModel,
    onSosRequested: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    var activeMetric by remember {
        mutableStateOf(uiState.selectedMetricForDetail ?: HealthMetricType.STEPS)
    }
    var selectedCategory by remember { mutableStateOf(activeMetric.category) }

    // Keep active metric in sync if opened from HomeScreen
    LaunchedEffect(uiState.selectedMetricForDetail) {
        uiState.selectedMetricForDetail?.let {
            activeMetric = it
            selectedCategory = it.category
        }
    }

    var selectedTimeframeDays by remember { mutableStateOf(7) }
    var chartPoints by remember { mutableStateOf<List<Pair<Long, Double>>>(emptyList()) }
    var hasHealthHistoryAccess by remember { mutableStateOf(false) }
    val syncState = uiState.syncState
    val today = rememberCurrentLocalDate()
    val localZone = ZoneId.systemDefault()

    LaunchedEffect(activeMetric, selectedTimeframeDays, uiState.records, today) {
        chartPoints = viewModel.repository.getHistoricalDataForChart(activeMetric, selectedTimeframeDays)
    }
    LaunchedEffect(viewModel, syncState.lastSyncTime, syncState.status) {
        hasHealthHistoryAccess = viewModel.healthConnectBridge.hasHealthHistoryPermission()
    }

    val baseline = uiState.baselines[activeMetric]
    val recordsForActive = remember(uiState.records, activeMetric) {
        uiState.records.filter {
            it.type == activeMetric &&
                it.value.isFinite() && it.value >= 0.0
        }
    }
    val dailyMetricValues = remember(recordsForActive, activeMetric, localZone) {
        when (activeMetric) {
            HealthMetricType.STEPS -> dailyStepTotalsByDate(recordsForActive, localZone).mapValues { it.value.toDouble() }
            HealthMetricType.CALORIES -> dailyActiveCaloriesByDate(recordsForActive, localZone)
            else ->
            recordsForActive.groupBy {
                Instant.ofEpochMilli(it.timestamp).atZone(localZone).toLocalDate()
            }.mapValues { (_, sameDay) ->
                when (activeMetric) {
                    HealthMetricType.SLEEP,
                    HealthMetricType.HYDRATION -> sameDay.sumOf { it.value }
                    else -> sameDay.map { it.value }.average()
                }
            }
        }
    }
    val latestDataEntry = dailyMetricValues.entries.maxByOrNull { it.key }
    val latestRecord = recordsForActive.maxByOrNull { it.timestamp }
    val dailyValue = dailyMetricValues[today]
    val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val monthStart = today.withDayOfMonth(1)
    val weeklyAverage = dailyMetricValues.filterKeys {
        !it.isBefore(weekStart) && !it.isAfter(today)
    }.values.takeIf { it.isNotEmpty() }?.average()
    val monthlyAverage = dailyMetricValues.filterKeys {
        !it.isBefore(monthStart) && !it.isAfter(today)
    }.values.takeIf { it.isNotEmpty() }?.average()
    val establishedBaseline = baseline?.takeIf { it.sampleCount >= 3 }

    fun formatMetricValue(value: Double?): String = value?.let {
        if (it % 1.0 == 0.0) String.format(Locale.US, "%,.0f", it)
        else String.format(Locale.US, "%.1f", it)
    } ?: "—"

    Box(modifier = modifier.fillMaxSize().background(WarmBackground)) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Health Metrics",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Longitudinal biometrics & personal baseline analytics",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2
                        )
                    }

                    FilledTonalButton(
                        onClick = { viewModel.setManualEntryOpen(true) },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = PrimaryLight.copy(alpha = 0.25f),
                            contentColor = PrimaryTerracotta
                        ),
                        modifier = Modifier.testTag("health_add_entry_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Log")
                    }
                }
            }

            // Health Connect status and sync action
            item {
                SmartwatchConnectionCard(viewModel = viewModel)
            }

            // Let users narrow the metric list by category, then horizontally browse that group.
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(18.dp),
                    border = CardDefaults.outlinedCardBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
                            Text(
                                text = "Browse metrics",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Text(
                                text = "Choose a category, then select a metric",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            HealthCategory.values().forEach { category ->
                                val selected = selectedCategory == category
                                Surface(
                                    onClick = {
                                        selectedCategory = category
                                        HealthMetricType.values().firstOrNull { it.category == category }?.let {
                                            activeMetric = it
                                        }
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                    shape = RoundedCornerShape(11.dp),
                                    color = if (selected) PrimaryTerracotta else WarmSurfaceVariant,
                                    border = androidx.compose.foundation.BorderStroke(
                                        1.dp,
                                        if (selected) PrimaryTerracotta else WarmBorder
                                    )
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = category.displayLabel(),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.sp
                                            ),
                                            color = if (selected) WarmSurface else TextSecondary,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            color = WarmBorder
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(HealthMetricType.values().filter { it.category == selectedCategory }) { type ->
                                FilterChip(
                                    selected = activeMetric == type,
                                    onClick = { activeMetric = type },
                                    label = { Text(type.displayName) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = PrimaryLight.copy(alpha = 0.5f),
                                        selectedLabelColor = PrimaryTerracotta,
                                        containerColor = WarmSurface,
                                        labelColor = TextPrimary
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Active Metric Overview Card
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
                            Column {
                                Text(
                                    text = activeMetric.displayName,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                if (latestDataEntry != null) {
                                    val dateFmt = java.time.format.DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
                                    val isDailyStepAggregate = activeMetric == HealthMetricType.STEPS &&
                                        latestRecord?.source == DataSource.HEALTH_CONNECT &&
                                        latestRecord.note?.contains("daily aggregate", ignoreCase = true) == true
                                    val stepSyncTime = if (isDailyStepAggregate && latestDataEntry.key == today) {
                                        uiState.syncState.lastSyncTime?.let {
                                            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it))
                                        }
                                    } else null
                                    Text(
                                        text = when {
                                            stepSyncTime != null -> "Latest data · ${latestDataEntry.key.format(dateFmt)} · synced $stepSyncTime"
                                            isDailyStepAggregate -> "Daily total · ${latestDataEntry.key.format(dateFmt)}"
                                            else -> "Latest data · ${latestDataEntry.key.format(dateFmt)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    if (latestRecord?.source == DataSource.DOCUMENT_EXTRACTION &&
                                        latestRecord.note?.contains("report date not provided") == true
                                    ) {
                                        Text(
                                            text = "Report date missing · shown by saved date",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextTertiary
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "No dated readings in this history",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            if (establishedBaseline != null) {
                                StatusBadge(status = establishedBaseline.status)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Current Value Big Text
                        Row(verticalAlignment = Alignment.Bottom) {
                            val currValStr = if (latestRecord != null && latestDataEntry != null) {
                                if (activeMetric.hasSecondaryValue && latestRecord.secondaryValue != null) {
                                    "${latestRecord.value.toInt()}/${latestRecord.secondaryValue.toInt()}"
                                } else {
                                    formatMetricValue(latestDataEntry.value)
                                }
                            } else {
                                "--"
                            }

                            Text(
                                text = currValStr,
                                style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = activeMetric.unit,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextSecondary,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )

                            Spacer(modifier = Modifier.weight(1f))

                            if (latestRecord != null && latestDataEntry != null) {
                                DataSourceBadge(source = latestRecord.source)
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Week and month use local calendar boundaries; longer windows are rolling.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(WarmSurfaceVariant)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            listOf(1 to "1D", 7 to "Week", 30 to "Month", 90 to "3M", 365 to "1Y").forEach { (days, label) ->
                                val isSelected = selectedTimeframeDays == days
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) PrimaryTerracotta else Color.Transparent)
                                        .clickable { selectedTimeframeDays = days }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSelected) WarmSurface else TextSecondary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Interactive Chart with Baseline
                        InteractiveTrendChart(
                            points = chartPoints,
                            baselineValue = baseline?.averageValue,
                            unit = activeMetric.unit,
                            windowDays = selectedTimeframeDays
                        )

                        if (selectedTimeframeDays > 30 && !hasHealthHistoryAccess) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                color = WarmSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        "Health Connect shares only recent records until you grant optional history access.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                    TextButton(
                                        onClick = { viewModel.setHealthConnectSetupOpen(true) },
                                        contentPadding = PaddingValues(0.dp)
                                    ) { Text("Enable history access") }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Baseline explanation & transparent metrics
                        if (baseline != null) {
                            Surface(
                                color = WarmSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = null,
                                            tint = PrimaryTerracotta,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Personal Physiological Baseline",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = TextPrimary
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = baseline.explanation,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Multi-tier Averages Grid: Daily, Weekly, Monthly, Personal Baseline
            item {
                Text(
                    text = "STATISTICAL SUMMARY",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    ),
                    color = TextSecondary
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatSummaryCard(
                        title = "Today",
                        valueStr = "${formatMetricValue(dailyValue)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                    StatSummaryCard(
                        title = "This week avg",
                        valueStr = "${formatMetricValue(weeklyAverage)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatSummaryCard(
                        title = "This month avg",
                        valueStr = "${formatMetricValue(monthlyAverage)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                    StatSummaryCard(
                        title = "Personal Baseline",
                        valueStr = "${formatMetricValue(establishedBaseline?.averageValue)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Text(
                    "Averages use days with recorded readings.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
        }

        // Floating SOS trigger
        FloatingSosTriggerButton(
            onHoldComplete = { onSosRequested?.invoke() ?: viewModel.sosManager.startCountdown(uiState.contacts) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 24.dp)
        )
    }
}

@Composable
private fun StatSummaryCard(
    title: String,
    valueStr: String,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        shape = RoundedCornerShape(14.dp),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = valueStr,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary,
                maxLines = 2
            )
        }
    }
}

@Composable
fun SmartwatchConnectionCard(
    viewModel: HealthMindViewModel
) {
    val connectionState by viewModel.healthConnectBridge.connectionState.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val isSyncing = uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.SYNCING
    val availableMetrics = HealthMetricType.values()
        .filter { it in uiState.syncState.grantedCategories }
        .joinToString(" · ") { it.displayName }
    val lastSyncLabel = uiState.syncState.lastSyncTime?.let {
        "Last successful sync · ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it))}"
    } ?: "No successful sync yet"

    Card(
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        shape = RoundedCornerShape(20.dp),
        border = CardDefaults.outlinedCardBorder(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(PrimaryTerracotta.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Watch,
                            contentDescription = null,
                            tint = PrimaryTerracotta
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Health Connect",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Reads data shared by your wearable and health apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = WarmBorder)
            Spacer(modifier = Modifier.height(12.dp))

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val statusLabel = when (connectionState) {
                    HealthConnectConnectionState.CONNECTED -> "Connected"
                    HealthConnectConnectionState.CONNECTING -> "Connecting"
                    HealthConnectConnectionState.PERMISSIONS_DENIED -> "Permission needed"
                    else -> "Not connected"
                }
                val statusColor = when (connectionState) {
                    HealthConnectConnectionState.CONNECTED -> HealthSuccess
                    HealthConnectConnectionState.CONNECTING -> HealthWarning
                    else -> HealthDanger
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(statusLabel, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }
                Text(
                    lastSyncLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(start = 17.dp),
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("Available health data", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            Text(
                text = availableMetrics.ifBlank { "Choose data categories when you connect Health Connect." },
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { viewModel.syncHealthConnectNow() },
                enabled = !isSyncing,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta)
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = WarmSurface
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(if (isSyncing) "Syncing health data…" else "Sync health data")
            }
            if (uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.SYNC_ERROR ||
                uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.PERMISSION_REQUIRED
            ) {
                Text(
                    uiState.syncState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

