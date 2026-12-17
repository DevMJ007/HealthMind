package com.example.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.*
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.*

@Composable
fun HealthMindSnackbarHost(hostState: SnackbarHostState) {
    SnackbarHost(hostState = hostState) { snackbarData ->
        val isError = snackbarData.visuals.message.contains(
            Regex("failed|error|denied|could not|unable|unavailable|timed out|timeout", RegexOption.IGNORE_CASE)
        )
        val container = if (isError) HealthDanger.copy(alpha = 0.10f) else WarmSurface
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            color = container,
            contentColor = TextPrimary,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isError) HealthDanger.copy(alpha = 0.35f) else WarmBorder
            ),
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isError) Icons.Default.Warning else Icons.Default.Info,
                    contentDescription = null,
                    tint = if (isError) HealthDanger else PrimaryTerracotta,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = snackbarData.visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                snackbarData.visuals.actionLabel?.let { actionLabel ->
                    TextButton(
                        onClick = snackbarData::performAction,
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(actionLabel, color = PrimaryTerracotta)
                    }
                }
                if (snackbarData.visuals.withDismissAction) {
                    IconButton(onClick = snackbarData::dismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun DashboardOverviewCard(
    title: String,
    valueText: String,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    modifier: Modifier = Modifier,
    subtitleText: String? = null,
    statusPillText: String? = null,
    statusPillColor: Color = HealthSuccess,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        shape = RoundedCornerShape(20.dp),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = modifier
            .height(124.dp)
            .clickable(onClick = onClick)
            .testTag("dashboard_card_${title.lowercase().replace(" ", "_")}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Row: Icon + Label with guaranteed alignment
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(iconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    ),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Middle: Prominent Metric Value
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp
                ),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Bottom Row: Status pill or subtitle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (statusPillText != null) {
                    Surface(
                        color = statusPillColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = statusPillText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            color = statusPillColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                } else if (subtitleText != null) {
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Spacer(modifier = Modifier.height(18.dp))
                }
            }
        }
    }
}

@Composable
fun CategoryIconItem(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag("category_btn_${title.lowercase().replace(" ", "_")}")
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                lineHeight = 13.sp
            ),
            color = TextPrimary,
            textAlign = TextAlign.Center,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun CircularGoalProgress(
    progress: Float,
    primaryText: String,
    secondaryText: String,
    subText: String,
    progressColor: Color,
    trackColor: Color = progressColor.copy(alpha = 0.15f),
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 12.dp,
    size: Dp = 180.dp
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(strokePx / 2, strokePx / 2)

            // Draw Background Track Ring
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Draw Progress Arc
            drawArc(
                color = progressColor,
                startAngle = -90f,
                sweepAngle = progress.coerceIn(0f, 1f) * 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = primaryText,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 28.sp
                ),
                color = TextPrimary
            )
            Text(
                text = secondaryText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = TextTertiary
            )
        }
    }
}

@Composable
fun HourlyBarChart(
    bars: List<Float>,
    modifier: Modifier = Modifier,
    barColor: Color = CategoryOrange,
    labels: List<String> = listOf("12 AM", "6 AM", "12 PM", "6 PM", "12 AM")
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().height(112.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val gridColor = TextTertiary.copy(alpha = 0.16f)
                for (line in 0..3) {
                    val y = size.height * line / 3f
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                bars.forEach { fraction ->
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.56f)
                                .fillMaxHeight(fraction.coerceIn(0f, 1f))
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(barColor.copy(alpha = 0.68f), barColor)
                                    )
                                )
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            labels.forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = TextTertiary
                )
            }
        }
    }
}

@Composable
fun HeartRatePeriodChart(
    points: List<Pair<Float, Double>>,
    startLabel: String,
    endLabel: String,
    modifier: Modifier = Modifier,
    color: Color = CategoryRed
) {
    val validPoints = points
        .filter { it.first.isFinite() && it.second.isFinite() && it.second > 0.0 }
        .sortedBy { it.first }
    if (validPoints.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth().height(120.dp)
                .background(WarmSurfaceVariant, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("No heart-rate readings in this period", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    val minValue = (validPoints.minOf { it.second } - 5.0).coerceAtLeast(0.0)
    val maxValue = validPoints.maxOf { it.second } + 5.0
    val valueRange = (maxValue - minValue).coerceAtLeast(1.0)
    Column(
        modifier = modifier.fillMaxWidth()
            .background(WarmSurface, RoundedCornerShape(16.dp))
            .border(1.dp, WarmBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
            val gridColor = TextTertiary.copy(alpha = 0.2f)
            for (line in 1..3) {
                val y = size.height * line / 4f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            val path = Path()
            validPoints.forEachIndexed { index, (fraction, value) ->
                val x = fraction.coerceIn(0f, 1f) * size.width
                val y = size.height - (((value - minValue) / valueRange) * size.height).toFloat()
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            if (validPoints.size > 1) {
                drawPath(path, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
            }
            validPoints.forEach { (fraction, value) ->
                val x = fraction.coerceIn(0f, 1f) * size.width
                val y = size.height - (((value - minValue) / valueRange) * size.height).toFloat()
                drawCircle(color = color, radius = 3.5.dp.toPx(), center = Offset(x, y))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(startLabel, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
            Text(endLabel, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        }
    }
}

@Composable
fun StatusBadge(
    status: MetricStatus,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor, label) = when (status) {
        MetricStatus.STABLE -> Triple(HealthSuccess.copy(alpha = 0.15f), HealthSuccess, "Stable")
        MetricStatus.IMPROVING -> Triple(PrimaryTerracotta.copy(alpha = 0.15f), PrimaryTerracotta, "Improving")
        MetricStatus.CHANGING -> Triple(HealthWarning.copy(alpha = 0.15f), HealthWarning, "Changing")
        MetricStatus.NEEDS_ATTENTION -> Triple(HealthDanger.copy(alpha = 0.15f), HealthDanger, "Needs Attention")
        MetricStatus.INSUFFICIENT_DATA -> Triple(TextTertiary.copy(alpha = 0.15f), TextSecondary, "Establishing")
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(textColor)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = textColor
            )
        }
    }
}

@Composable
fun DataSourceBadge(
    source: DataSource,
    modifier: Modifier = Modifier
) {
    val (label, icon, color) = when (source) {
        DataSource.HEALTH_CONNECT -> Triple("Health Connect", Icons.Default.Sync, PrimaryTerracotta)
        DataSource.MANUAL_ENTRY -> Triple("Manual Entry", Icons.Default.Edit, HealthInfo)
        DataSource.DOCUMENT_EXTRACTION -> Triple("Clinical Document", Icons.Default.Description, AccentTerracotta)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.1f))
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(12.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = color
        )
    }
}

@Composable
fun InteractiveTrendChart(
    points: List<Pair<Long, Double>>,
    baselineValue: Double?,
    unit: String,
    windowDays: Int = 7,
    modifier: Modifier = Modifier
) {
    val days = windowDays.coerceIn(1, 365)
    val zone = remember { ZoneId.systemDefault() }
    val today = LocalDate.now(zone)
    val firstDate = when (days) {
        7 -> today.minusDays((today.dayOfWeek.value - 1).toLong())
        30 -> today.withDayOfMonth(1)
        else -> today.minusDays((days - 1).toLong())
    }
    val chartDayCount = when (days) {
        7 -> 7
        30 -> today.dayOfMonth
        else -> days
    }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()) }

    if (points.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(150.dp)
                .background(WarmSurfaceVariant, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "No dated readings in this period. Sync or log health data to see a trend.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        return
    }

    val validPoints = points.filter { it.second.isFinite() && it.second >= 0.0 }
    if (validPoints.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth().height(150.dp)
                .background(WarmSurfaceVariant, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("No valid readings in this period", color = TextSecondary)
        }
        return
    }
    val minVal = (validPoints.minOf { it.second } * 0.9).coerceAtLeast(0.0)
    val maxVal = (validPoints.maxOf { it.second } * 1.1).coerceAtLeast(minVal + 1.0)
    val valRange = (maxVal - minVal).coerceAtLeast(1.0)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(WarmSurface, RoundedCornerShape(16.dp))
            .border(1.dp, WarmBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(128.dp)) {
            val w = size.width
            val h = size.height
            val gridColor = TextTertiary.copy(alpha = 0.18f)
            for (line in 1..3) {
                val y = h * line / 4f
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
            }

            baselineValue?.takeIf { it.isFinite() && it in minVal..maxVal }?.let { baseline ->
                val y = h - (((baseline - minVal) / valRange) * h).toFloat()
                drawLine(
                    color = HealthSuccess.copy(alpha = 0.7f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))
                )
            }

            val pixelsPerDay = w / chartDayCount
            val barWidth = (pixelsPerDay * 0.62f).coerceAtLeast(2.dp.toPx()).coerceAtMost(22.dp.toPx())
            validPoints.sortedBy { it.first }.forEach { (timestamp, value) ->
                val date = java.time.Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
                val dayIndex = ChronoUnit.DAYS.between(firstDate, date)
                    .toFloat().coerceIn(0f, (chartDayCount - 1).toFloat())
                val centerX = pixelsPerDay * (dayIndex + 0.5f)
                val barHeight = (((value - minVal) / valRange) * h).toFloat().coerceAtLeast(2.dp.toPx())
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(PrimaryLight.copy(alpha = 0.55f), PrimaryTerracotta)
                    ),
                    topLeft = Offset(centerX - barWidth / 2f, h - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (days == 1) "Today" else firstDate.format(dateFormatter),
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
            Text(
                when (days) {
                    1 -> "Today · $unit"
                    7 -> "This week · $unit"
                    30 -> "This month · $unit"
                    else -> "$days days · $unit"
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text("Today", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
        }
    }
}

@Composable
fun MoodSelectorRow(
    selectedMoodIndex: Int,
    onSelectMood: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val moods = listOf(
        "Very Low" to "😞",
        "Low" to "🙁",
        "Neutral" to "😐",
        "Good" to "🙂",
        "Great" to "😄"
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        moods.forEachIndexed { index, (label, emoji) ->
            val isSelected = selectedMoodIndex == index
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectMood(index) }
                    .padding(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) PrimaryTerracotta.copy(alpha = 0.2f) else WarmSurfaceVariant)
                        .border(
                            width = if (isSelected) 2.dp else 0.dp,
                            color = if (isSelected) PrimaryTerracotta else Color.Transparent,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = emoji, fontSize = 22.sp)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 10.sp
                    ),
                    color = if (isSelected) PrimaryTerracotta else TextSecondary
                )
            }
        }
    }
}

@Composable
fun FloatingSosTriggerButton(
    onHoldComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    var isHolding by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = EaseInOutQuad),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Box(
        modifier = modifier
            .scale(if (isHolding) 1.1f else pulseScale)
            .size(64.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(HealthDanger, AccentTerracotta)
                )
            )
            .border(1.dp, HealthDanger.copy(alpha = 0.22f), CircleShape)
            .testTag("floating_sos_button")
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isHolding = true
                        val job = coroutineScope.launch {
                            progress.snapTo(0f)
                            progress.animateTo(1f, animationSpec = tween(2000, easing = LinearEasing))
                            if (isHolding) {
                                onHoldComplete()
                            }
                        }
                        tryAwaitRelease()
                        isHolding = false
                        job.cancel()
                        progress.snapTo(0f)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (isHolding) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawArc(
                    color = WarmSurface,
                    startAngle = -90f,
                    sweepAngle = progress.value * 360f,
                    useCenter = false,
                    style = Stroke(width = 4.dp.toPx())
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Sos,
                contentDescription = "Hold SOS for 2 seconds",
                tint = WarmSurface,
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = if (isHolding) "${((1f - progress.value) * 2).toInt() + 1}s" else "HOLD",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = WarmSurface
            )
        }
    }
}
