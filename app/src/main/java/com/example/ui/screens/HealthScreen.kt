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
import com.example.ui.components.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun HealthScreen(
    viewModel: HealthMindViewModel,
    onSosRequested: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()

    var activeMetric by remember {
        mutableStateOf(uiState.selectedMetricForDetail ?: HealthMetricType.STEPS)
    }

    // Keep active metric in sync if opened from HomeScreen
    LaunchedEffect(uiState.selectedMetricForDetail) {
        uiState.selectedMetricForDetail?.let {
            activeMetric = it
        }
    }

    var selectedTimeframeDays by remember { mutableStateOf(7) }
    var chartPoints by remember { mutableStateOf<List<Pair<Long, Double>>>(emptyList()) }

    LaunchedEffect(activeMetric, selectedTimeframeDays, uiState.records) {
        chartPoints = viewModel.repository.getHistoricalDataForChart(activeMetric, selectedTimeframeDays)
    }

    val baseline = uiState.baselines[activeMetric]
    val recordsForActive = remember(uiState.records, activeMetric) {
        uiState.records.filter { it.type == activeMetric }
    }
    val latestRecord = recordsForActive.firstOrNull()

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
                    Column {
                        Text(
                            text = "Health Metrics",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Longitudinal biometrics & personal baseline analytics",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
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

            // Smartwatch Connection (Ambrane Wise Spirit via Da Fit & Health Connect)
            item {
                SmartwatchConnectionCard(viewModel = viewModel)
            }

            // Metric Selector Horizontal Chips
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(HealthMetricType.values()) { type ->
                        FilterChip(
                            selected = activeMetric == type,
                            onClick = { activeMetric = type },
                            label = { Text(type.displayName) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PrimaryTerracotta,
                                selectedLabelColor = WarmSurface
                            )
                        )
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
                                if (latestRecord != null) {
                                    val timeFmt = SimpleDateFormat("MMM d, h:mm a", Locale.US)
                                    Text(
                                        text = "Last synced: ${timeFmt.format(Date(latestRecord.timestamp))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            if (baseline != null) {
                                StatusBadge(status = baseline.status)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Current Value Big Text
                        Row(verticalAlignment = Alignment.Bottom) {
                            val currValStr = if (latestRecord != null) {
                                if (activeMetric.hasSecondaryValue && latestRecord.secondaryValue != null) {
                                    "${latestRecord.value.toInt()}/${latestRecord.secondaryValue.toInt()}"
                                } else if (latestRecord.value % 1.0 == 0.0) {
                                    latestRecord.value.toInt().toString()
                                } else {
                                    String.format(Locale.US, "%.1f", latestRecord.value)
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

                            if (latestRecord != null) {
                                DataSourceBadge(source = latestRecord.source)
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Timeframe Segmented Control (1D, 7D, 30D, 3M, 1Y)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(WarmSurfaceVariant)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            listOf(1 to "1D", 7 to "7D", 30 to "30D", 90 to "3M", 365 to "1Y").forEach { (days, label) ->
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
                            unit = activeMetric.unit
                        )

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
                    val dailyAvg = recordsForActive.take(3).map { it.value }.takeIf { it.isNotEmpty() }?.average() ?: activeMetric.standardBaseline
                    val weeklyAvg = recordsForActive.take(7).map { it.value }.takeIf { it.isNotEmpty() }?.average() ?: activeMetric.standardBaseline

                    StatSummaryCard(
                        title = "Daily Avg",
                        valueStr = "${String.format(Locale.US, "%.1f", dailyAvg)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                    StatSummaryCard(
                        title = "Weekly Avg",
                        valueStr = "${String.format(Locale.US, "%.1f", weeklyAvg)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val monthlyAvg = recordsForActive.map { it.value }.takeIf { it.isNotEmpty() }?.average() ?: activeMetric.standardBaseline
                    val baselineVal = baseline?.averageValue ?: activeMetric.standardBaseline

                    StatSummaryCard(
                        title = "Monthly Avg",
                        valueStr = "${String.format(Locale.US, "%.1f", monthlyAvg)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                    StatSummaryCard(
                        title = "Personal Baseline",
                        valueStr = "${String.format(Locale.US, "%.1f", baselineVal)} ${activeMetric.unit}",
                        modifier = Modifier.weight(1f)
                    )
                }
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
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        }
    }
}

@Composable
fun SmartwatchConnectionCard(
    viewModel: HealthMindViewModel
) {
    val connectionState by viewModel.healthConnectBridge.connectionState.collectAsState()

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
                            text = "Ambrane Wise Spirit",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Connected via Da Fit & Health Connect",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                Badge(
                    containerColor = when (connectionState) {
                        HealthConnectConnectionState.CONNECTED -> Color(0xFF4CAF50)
                        HealthConnectConnectionState.CONNECTING -> Color(0xFFFFC107)
                        else -> Color(0xFFE57373)
                    }
                ) {
                    Text(
                        text = when (connectionState) {
                            HealthConnectConnectionState.CONNECTED -> "Connected"
                            HealthConnectConnectionState.CONNECTING -> "Syncing"
                            else -> "Disconnected"
                        },
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = WarmBorder)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Available Metrics",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Text(
                        text = "Steps, Heart Rate, Sleep, Calories, Distance",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = TextPrimary
                    )
                }
                TextButton(
                    onClick = { viewModel.syncHealthConnectNow() }
                ) {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sync Now")
                }
            }
        }
    }
}

