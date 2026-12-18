package com.example.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.Image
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.auth.AuthState
import com.example.domain.model.*
import com.example.healthconnect.HealthConnectConnectionState
import com.example.ui.HealthMindViewModel
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

@Composable
fun HomeScreen(
    viewModel: HealthMindViewModel,
    onNavigateToCategory: (String) -> Unit,
    onNavigateToAiChat: (String) -> Unit,
    onNavigateToInsights: () -> Unit,
    onConnectHealthData: () -> Unit,
    onSosRequested: ((List<EmergencyContact>, String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val authState by viewModel.authManager.authState.collectAsState()
    val healthConnectState by viewModel.healthConnectBridge.connectionState.collectAsState()
    // Step tracking from reconciled source (Health Connect sensor fallback)
    val dailyStepTotal by viewModel.dailyStepTotal.collectAsState()
    val stepDataSource by viewModel.stepDataSource.collectAsState()
    val stepLastUpdate by viewModel.stepLastUpdateTime.collectAsState()
    val goals by viewModel.goals.collectAsState()
    val currentUserName = (authState as? AuthState.Authenticated)?.user?.displayName ?: "there"
    val isConnected = healthConnectState == HealthConnectConnectionState.CONNECTED

    // Get real latest user-recorded biometrics (strictly null if no data)
    val latestSteps = uiState.records
        .filter { it.type == HealthMetricType.STEPS && it.source != DataSource.DOCUMENT_EXTRACTION }
        .maxByOrNull { it.timestamp }
    val latestHeartRate = uiState.records.filter { it.type == HealthMetricType.HEART_RATE }.maxByOrNull { it.timestamp }
    val latestWeight = uiState.records.filter { it.type == HealthMetricType.WEIGHT }.maxByOrNull { it.timestamp }
    val localZone = ZoneId.systemDefault()
    val today = LocalDate.now(localZone)
    val todaysActiveCalories = dailyActiveCaloriesByDate(uiState.records, localZone)[today] ?: 0.0

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header: Greeting with real authenticated user name
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                        val greetingTime = when (currentHour) {
                            in 5..11 -> "Good Morning"
                            in 12..16 -> "Good Afternoon"
                            else -> "Good Evening"
                        }
                        Text(
                            text = greetingTime,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$currentUserName 👋",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            ),
                            color = TextPrimary
                        )
                    }

                    // Profile Avatar (uses real first letter)
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(WarmSurface)
                            .border(1.5.dp, PrimaryLight, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(PrimaryLight.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = currentUserName.take(1).uppercase(),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryTerracotta
                            )
                        }
                    }
                }
            }

            // Connection Callout if Health Connect is not connected
            if (!isConnected) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SecondaryPeach),
                        shape = RoundedCornerShape(22.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onConnectHealthData)
                            .testTag("connect_health_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Connect Health Data",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp
                                    ),
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Securely import real activity, sleep, and vitals from Health Connect.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Button(
                                onClick = onConnectHealthData,
                                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text("Connect", color = WarmSurface, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Today's Overview Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Today's Overview",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        ),
                        color = TextPrimary
                    )

                    TextButton(
                        onClick = { viewModel.setManualEntryOpen(true) },
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Log Data",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = PrimaryTerracotta
                        )
                    }
                }
            }

            // 2x2 Grid: real records only, honest empty states, baseline-derived status
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    fun statusPill(type: HealthMetricType): Pair<String, Color>? {
                        val bl = uiState.baselines[type] ?: return null
                        if (bl.sampleCount < 3) return null
                        return when (bl.status) {
                            MetricStatus.STABLE -> "Stable" to HealthSuccess
                            MetricStatus.IMPROVING -> "Improving" to HealthSuccess
                            MetricStatus.CHANGING -> "Changing" to CategoryBlue
                            MetricStatus.NEEDS_ATTENTION -> "Check" to HealthWarning
                            MetricStatus.INSUFFICIENT_DATA -> null
                        }
                    }

                    // Row 1: Steps & Active Calories
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Steps Card
                        val stepsVal = when {
                            dailyStepTotal > 0 -> "%,d".format(dailyStepTotal)
                            latestSteps != null -> "%,d".format(latestSteps.value.toInt())
                            else -> "No data"
                        }
                        val stepGoal = goals.dailySteps.toInt().coerceAtLeast(1)
                        val stepSourceLabel = when (stepDataSource) {
                            com.example.healthconnect.StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT -> "Health Connect"
                            com.example.healthconnect.StepCounterSensorBridge.StepDataSource.DEVICE_SENSOR -> "Device sensor"
                            else -> if (latestSteps != null) "Synced records" else "No tracker active"
                        }
                        val stepSubtitle = when {
                            dailyStepTotal > 0 || latestSteps != null ->
                                "/ ${"%,d".format(stepGoal)} · $stepSourceLabel"
                            else -> "Connect Health Connect or use a device with a step sensor"
                        }
                        val stepsPill = statusPill(HealthMetricType.STEPS)
                        DashboardOverviewCard(
                            title = "Steps",
                            valueText = stepsVal,
                            icon = Icons.AutoMirrored.Filled.DirectionsWalk,
                            iconTint = CategoryOrange,
                            iconBg = CategoryOrangeBg,
                            subtitleText = stepSubtitle,
                            statusPillText = stepsPill?.first,
                            statusPillColor = stepsPill?.second ?: HealthSuccess,
                            onClick = { onNavigateToCategory("Activity") },
                            modifier = Modifier.weight(1f)
                        )

                        val caloriesVal = if (todaysActiveCalories > 0.0) {
                            "${String.format(Locale.getDefault(), "%,.0f", todaysActiveCalories)} Cal"
                        } else "No data"
                        val caloriesPill = statusPill(HealthMetricType.CALORIES)
                        DashboardOverviewCard(
                            title = "Calories",
                            valueText = caloriesVal,
                            icon = Icons.Default.LocalFireDepartment,
                            iconTint = CategoryOrange,
                            iconBg = CategoryOrangeBg,
                            subtitleText = when {
                                todaysActiveCalories > 0.0 -> "Active calories today"
                                else -> "From Health Connect"
                            },
                            statusPillText = caloriesPill?.first,
                            statusPillColor = caloriesPill?.second ?: HealthSuccess,
                            onClick = { onNavigateToCategory("Calories") },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Row 2: Heart Rate & Hydration
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Heart Rate Card
                        val hrVal = latestHeartRate?.value?.toInt()?.let { "$it bpm" } ?: "No data"
                        val hrPill = statusPill(HealthMetricType.HEART_RATE)
                        DashboardOverviewCard(
                            title = "Heart Rate",
                            valueText = hrVal,
                            icon = Icons.Default.Favorite,
                            iconTint = CategoryRed,
                            iconBg = CategoryRedBg,
                            subtitleText = if (latestHeartRate == null) "No pulse recorded" else null,
                            statusPillText = hrPill?.first,
                            statusPillColor = hrPill?.second ?: CategoryBlue,
                            onClick = { onNavigateToCategory("Heart") },
                            modifier = Modifier.weight(1f)
                        )

                        // Hydration Card (real records only, no invented stress readings)
                        val latestHydration = uiState.records
                            .filter { it.type == HealthMetricType.HYDRATION }
                            .maxByOrNull { it.timestamp }
                        val hydrationVal = latestHydration?.value?.toInt()?.let { "$it mL" } ?: "No data"
                        val hydrationPill = statusPill(HealthMetricType.HYDRATION)
                        DashboardOverviewCard(
                            title = "Hydration",
                            valueText = hydrationVal,
                            icon = Icons.Default.WaterDrop,
                            iconTint = CategoryBlue,
                            iconBg = CategoryBlueBg,
                            subtitleText = if (latestHydration == null) "No intake recorded" else "/ 2,500 mL",
                            statusPillText = hydrationPill?.first,
                            statusPillColor = hydrationPill?.second ?: CategoryBlue,
                            onClick = { onNavigateToCategory("Hydration") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Report upload follows today's metrics so the dashboard data stays visible near the top.
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(22.dp),
                    border = CardDefaults.outlinedCardBorder(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = { viewModel.setDocumentUploadOpen(true) })
                        .testTag("home_upload_report_card")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(44.dp).clip(CircleShape)
                                    .background(PrimaryTerracotta.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, tint = PrimaryTerracotta)
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text("Upload Medical Report", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                                Text("PDF, JPG, PNG, DOC — AI Biomarker Extraction", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = PrimaryTerracotta)
                    }
                }
            }

            if (isConnected) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = SecondaryPeach),
                        shape = RoundedCornerShape(22.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        modifier = Modifier.fillMaxWidth().height(84.dp).testTag("hero_banner")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("A healthier you", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 17.sp), color = TextPrimary)
                                Text("brighter tomorrows", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp), color = PrimaryTerracotta)
                            }
                            Box(
                                modifier = Modifier.size(46.dp).clip(CircleShape).background(WarmSurface.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Spa, contentDescription = null, tint = CategoryGreen, modifier = Modifier.size(26.dp))
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Explore health areas",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    CategoryShortcutsGrid(onNavigateToCategory = onNavigateToCategory)
                }
            }

            // Sync Status Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(18.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when (uiState.syncState.status) {
                                            com.example.data.repository.HealthConnectSyncStatus.SYNCING -> CategoryBlue
                                            com.example.data.repository.HealthConnectSyncStatus.SYNC_ERROR -> HealthDanger
                                            else -> if (isConnected) HealthSuccess else HealthWarning
                                        }
                                    )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.SYNCING -> "Refreshing · saved data stays visible"
                                        isConnected -> uiState.syncState.message
                                        else -> "Health Connect not connected"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = TextPrimary,
                                    maxLines = 2
                                )
                                uiState.syncState.lastSyncTime?.let { syncedAt ->
                                    Text(
                                        text = "Last successful sync · ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(syncedAt))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextTertiary
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                if (isConnected) {
                                    viewModel.syncHealthConnectNow()
                                } else {
                                    onConnectHealthData()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            if (uiState.syncState.status == com.example.data.repository.HealthConnectSyncStatus.SYNCING) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = WarmSurface, strokeWidth = 2.dp)
                            } else {
                                Text(
                                    text = if (isConnected) "Sync Now" else "Connect",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = WarmSurface
                                )
                            }
                        }
                    }
                }
            }

            // Recent Timeline Section (Strictly displays real entries)
            item {
                Text(
                    text = "Recent Health Timeline",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = TextPrimary
                )
            }

            if (uiState.records.isEmpty()) {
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
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timeline,
                                contentDescription = null,
                                tint = TextTertiary,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "No health records available yet.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Connect Google Health Connect or tap 'Log Data' above to start recording your timeline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                val timelineList = uiState.records.take(6)
                items(timelineList.size) { index ->
                    val rec = timelineList[index]
                    val timeFormat = SimpleDateFormat("h:mm a • MMM d", Locale.US)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmSurface),
                        shape = RoundedCornerShape(14.dp),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = rec.type.displayName,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextPrimary
                                )
                                val recordDate = Instant.ofEpochMilli(rec.timestamp).atZone(localZone).toLocalDate()
                                val isDailyStepAggregate = rec.type == HealthMetricType.STEPS &&
                                    rec.source == DataSource.HEALTH_CONNECT &&
                                    rec.note?.contains("daily aggregate", ignoreCase = true) == true
                                val timestampLabel = when {
                                    isDailyStepAggregate && recordDate == today && uiState.syncState.lastSyncTime != null -> {
                                        val syncedAt = SimpleDateFormat("h:mm a", Locale.getDefault())
                                            .format(Date(uiState.syncState.lastSyncTime!!))
                                        "Daily total · synced $syncedAt · ${SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(rec.timestamp))}"
                                    }
                                    isDailyStepAggregate -> "Daily total · ${SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(rec.timestamp))}"
                                    else -> timeFormat.format(Date(rec.timestamp))
                                }
                                Text(
                                    text = timestampLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                val displayUnit = if (rec.type == HealthMetricType.CALORIES) "Cal" else rec.unit
                                val valueStr = if (rec.type.hasSecondaryValue && rec.secondaryValue != null) {
                                    "${rec.value.toInt()}/${rec.secondaryValue.toInt()} $displayUnit"
                                } else {
                                    "${if (rec.value % 1.0 == 0.0) rec.value.toInt() else String.format(Locale.US, "%.1f", rec.value)} $displayUnit"
                                }
                                Text(
                                    text = valueStr,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                DataSourceBadge(source = rec.source)
                            }
                        }
                    }
                }
            }
        }

        FloatingSosTriggerButton(
            onHoldComplete = {
                onSosRequested?.invoke(uiState.contacts, currentUserName)
                    ?: viewModel.sosManager.startCountdown(uiState.contacts, currentUserName)
            },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 18.dp)
        )
    }
}

@Composable
private fun CategoryShortcutsGrid(onNavigateToCategory: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CategoryIconItem(
                title = "Activity",
                icon = Icons.AutoMirrored.Filled.DirectionsWalk,
                iconTint = CategoryOrange,
                iconBg = CategoryOrangeBg,
                onClick = { onNavigateToCategory("Activity") },
                modifier = Modifier.weight(1f)
            )
            CategoryIconItem(
                title = "Sleep",
                icon = Icons.Default.Bedtime,
                iconTint = CategoryPurple,
                iconBg = CategoryPurpleBg,
                onClick = { onNavigateToCategory("Sleep") },
                modifier = Modifier.weight(1f)
            )
            CategoryIconItem(
                title = "Heart",
                icon = Icons.Default.Favorite,
                iconTint = CategoryRed,
                iconBg = CategoryRedBg,
                onClick = { onNavigateToCategory("Heart") },
                modifier = Modifier.weight(1f)
            )
            CategoryIconItem(
                title = "Nutrition",
                icon = Icons.Default.Restaurant,
                iconTint = CategoryGreen,
                iconBg = CategoryGreenBg,
                onClick = { onNavigateToCategory("Nutrition") },
                modifier = Modifier.weight(1f)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CategoryIconItem(
                title = "Mental Health",
                icon = Icons.Default.Psychology,
                iconTint = CategoryTeal,
                iconBg = CategoryTealBg,
                onClick = { onNavigateToCategory("MentalHealth") },
                modifier = Modifier.weight(1f)
            )
            CategoryIconItem(
                title = "Cycle",
                icon = Icons.Default.LocalFlorist,
                iconTint = CategoryPink,
                iconBg = CategoryPinkBg,
                onClick = { onNavigateToCategory("Cycle") },
                modifier = Modifier.weight(1f)
            )
            CategoryIconItem(
                title = "Hydration",
                icon = Icons.Default.WaterDrop,
                iconTint = CategoryBlue,
                iconBg = CategoryBlueBg,
                onClick = { onNavigateToCategory("Hydration") },
                modifier = Modifier.weight(1f)
            )
            CategoryIconItem(
                title = "More",
                icon = Icons.Default.MoreHoriz,
                iconTint = CategoryGrey,
                iconBg = CategoryGreyBg,
                onClick = { onNavigateToCategory("More") },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
