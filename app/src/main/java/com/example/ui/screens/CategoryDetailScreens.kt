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
import com.example.domain.model.MetricStatus
import com.example.ui.HealthMindViewModel
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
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
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Day", "Week", "Month")

    val now = System.currentTimeMillis()
    val calendar = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val startOfDay = calendar.timeInMillis
    val sevenDaysAgo = now - 7L * 24 * 3600 * 1000L
    val thirtyDaysAgo = now - 30L * 24 * 3600 * 1000L

    val todaySteps = uiState.records
        .filter { it.type == HealthMetricType.STEPS && it.timestamp >= startOfDay && !it.value.isNaN() && !it.value.isInfinite() && it.value >= 0.0 }
        .sumOf { it.value.toLong() }
    val weekSteps = uiState.records
        .filter { it.type == HealthMetricType.STEPS && it.timestamp >= sevenDaysAgo && !it.value.isNaN() && !it.value.isInfinite() && it.value >= 0.0 }
        .sumOf { it.value.toLong() }
    val monthSteps = uiState.records
        .filter { it.type == HealthMetricType.STEPS && it.timestamp >= thirtyDaysAgo && !it.value.isNaN() && !it.value.isInfinite() && it.value >= 0.0 }
        .sumOf { it.value.toLong() }

    val stepsValue: Long = when (selectedTab) {
        0 -> if (todaySteps > 0) todaySteps else uiState.records.filter { it.type == HealthMetricType.STEPS && !it.value.isNaN() && !it.value.isInfinite() && it.value >= 0.0 }.sumOf { it.value.toLong() }
        1 -> if (weekSteps > 0) weekSteps else (todaySteps * 7L)
        2 -> if (monthSteps > 0) monthSteps else (todaySteps * 30L)
        else -> todaySteps
    }

    val goalForTab = when (selectedTab) {
        0 -> 10000L
        1 -> 70000L
        2 -> 300000L
        else -> 10000L
    }

    val progressFraction = (stepsValue.toFloat() / goalForTab.toFloat()).coerceIn(0f, 1f)
    val latestCalories = uiState.records.filter { it.type == HealthMetricType.CALORIES }.maxByOrNull { it.timestamp }
    val baseline = uiState.baselines[HealthMetricType.STEPS]
    val stepsBaseline = if (baseline != null && baseline.sampleCount >= 3) baseline else null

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
            item { DateNavigator(dateText = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.US).format(Date()) }) }

            // Circular Step Progress Ring (real data or empty state)
            item {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (stepsValue >= 0) {
                        CircularGoalProgress(
                            progress = progressFraction,
                            primaryText = "%,d".format(stepsValue),
                            secondaryText = when (selectedTab) {
                                0 -> "Today's Steps"
                                1 -> "Weekly Total"
                                2 -> "Monthly Total"
                                else -> "Steps"
                            },
                            subText = "${(progressFraction * 100).toInt()}% of %,d".format(goalForTab),
                            progressColor = CategoryOrange,
                            trackColor = CategoryOrangeBg,
                            size = 190.dp
                        )
                    } else {
                        CircularGoalProgress(
                            progress = 0f,
                            primaryText = "No data",
                            secondaryText = "Steps",
                            subText = "Connect Health Connect",
                            progressColor = CategoryOrange,
                            trackColor = CategoryOrangeBg,
                            size = 190.dp
                        )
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
                        title = "Latest steps",
                        value = stepsValue?.let { "%,d".format(it) } ?: "No data",
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Calories",
                        value = latestCalories?.value?.toInt()?.let { "$it kcal" } ?: "No data",
                        modifier = Modifier.weight(1f)
                    )
                    MiniStatCard(
                        title = "Records",
                        value = uiState.records.count { it.type == HealthMetricType.STEPS }.toString(),
                        modifier = Modifier.weight(1f)
                    )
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
                                text = "Average: ${String.format(Locale.US, "%,.0f", stepsBaseline.averageValue)} steps/day (${stepsBaseline.sampleCount} records)",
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
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Day", "Week", "Month")

    val sleepRecords = uiState.records.filter { it.type == HealthMetricType.SLEEP }
    val latestSleep = sleepRecords.maxByOrNull { it.timestamp }
    val baseline = uiState.baselines[HealthMetricType.SLEEP]
    val sleepBaseline = if (baseline != null && baseline.sampleCount >= 3) baseline else null

    val latestSleepHours = latestSleep?.value
    val sleepProgress = if (latestSleepHours != null) (latestSleepHours / 8.0).coerceIn(0.0, 1.0).toFloat() else 0f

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
            item { DateNavigator(dateText = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.US).format(Date()) }) }

            // Sleep total ring (real data or empty state)
            item {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (latestSleepHours != null) {
                        val h = latestSleepHours.toInt()
                        val m = ((latestSleepHours % 1) * 60).toInt()
                        CircularGoalProgress(
                            progress = sleepProgress,
                            primaryText = "${h}h ${m}m",
                            secondaryText = "Total Sleep",
                            subText = "Latest recorded session",
                            progressColor = CategoryPurple,
                            trackColor = CategoryPurpleBg,
                            size = 190.dp
                        )
                    } else {
                        CircularGoalProgress(
                            progress = 0f,
                            primaryText = "No data",
                            secondaryText = "Total Sleep",
                            subText = "Connect Health Connect",
                            progressColor = CategoryPurple,
                            trackColor = CategoryPurpleBg,
                            size = 190.dp
                        )
                    }
                }
            }

            // Sleep session count
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MiniStatCard(
                        title = "Sleep sessions",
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

    val hrRecords = uiState.records.filter { it.type == HealthMetricType.HEART_RATE }
    val latestHr = hrRecords.maxByOrNull { it.timestamp }
    val baseline = uiState.baselines[HealthMetricType.HEART_RATE]
    val hrBaseline = if (baseline != null && baseline.sampleCount >= 3) baseline else null
    val hrValues = hrRecords.map { it.value }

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
            item { DateNavigator(dateText = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.US).format(Date()) }) }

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
                            HeartRateWaveChart()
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
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Nutrition", "Hydration")

    val calorieRecords = uiState.records.filter { it.type == HealthMetricType.CALORIES }
    val hydrationRecords = uiState.records.filter { it.type == HealthMetricType.HYDRATION }
    val latestCalories = calorieRecords.maxByOrNull { it.timestamp }
    val latestHydration = hydrationRecords.maxByOrNull { it.timestamp }

    val calorieGoal = 2000.0
    val hydrationGoal = 2500.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        DetailHeader(title = "Nutrition & Hydration", onBack = onBack)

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
                        val cal = latestCalories?.value
                        if (cal != null) {
                            CircularGoalProgress(
                                progress = (cal / calorieGoal).coerceIn(0.0, 1.0).toFloat(),
                                primaryText = String.format(Locale.US, "%,.0f", cal),
                                secondaryText = "of ${String.format(Locale.US, "%,.0f", calorieGoal)} kcal",
                                subText = "Latest recorded intake",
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
                        title = if (selectedTab == 0) "Calorie records" else "Hydration records",
                        value = (if (selectedTab == 0) calorieRecords else hydrationRecords).size.toString(),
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
            if ((selectedTab == 0 && latestCalories == null) || (selectedTab == 1 && latestHydration == null)) {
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
                                text = if (selectedTab == 0) "No calorie records available." else "No hydration records available.",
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
            .statusBarsPadding()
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