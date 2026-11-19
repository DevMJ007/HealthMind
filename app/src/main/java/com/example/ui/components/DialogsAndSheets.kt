package com.example.ui.components

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualDataEntryDialog(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    onSave: (HealthMetricType, Double, Double?, String?) -> Unit
) {
    if (!isOpen) return

    var selectedType by remember { mutableStateOf(HealthMetricType.BLOOD_PRESSURE) }
    var primaryValueText by remember { mutableStateOf("") }
    var secondaryValueText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Manual Health Entry",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = "Select Biometric Category",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))

                // Metric Selector Dropdown / Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val quickMetrics = listOf(
                        HealthMetricType.BLOOD_PRESSURE,
                        HealthMetricType.BLOOD_GLUCOSE,
                        HealthMetricType.HEART_RATE,
                        HealthMetricType.WEIGHT
                    )
                    quickMetrics.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = {
                                selectedType = type
                                primaryValueText = ""
                                secondaryValueText = ""
                            },
                            label = { Text(type.displayName.split(" ").first()) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = PrimaryTerracotta,
                                selectedLabelColor = WarmSurface
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (selectedType == HealthMetricType.BLOOD_PRESSURE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = primaryValueText,
                            onValueChange = { primaryValueText = it },
                            label = { Text("Systolic") },
                            placeholder = { Text("120") },
                            suffix = { Text("mmHg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("input_systolic")
                        )
                        OutlinedTextField(
                            value = secondaryValueText,
                            onValueChange = { secondaryValueText = it },
                            label = { Text("Diastolic") },
                            placeholder = { Text("80") },
                            suffix = { Text("mmHg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("input_diastolic")
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = primaryValueText,
                        onValueChange = { primaryValueText = it },
                        label = { Text("${selectedType.displayName} Value") },
                        placeholder = { Text(selectedType.standardBaseline.toString()) },
                        suffix = { Text(selectedType.unit) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_metric_value")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Clinical Note / Symptoms (Optional)") },
                    placeholder = { Text("e.g. Fasting, post-workout, mild headache") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_metric_note")
                )

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = HealthDanger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pVal = primaryValueText.toDoubleOrNull()
                    if (pVal == null) {
                        errorMessage = "Please enter a valid numeric value"
                        return@Button
                    }
                    val sVal = if (selectedType == HealthMetricType.BLOOD_PRESSURE) {
                        val s = secondaryValueText.toDoubleOrNull()
                        if (s == null) {
                            errorMessage = "Please enter both systolic and diastolic numbers"
                            return@Button
                        }
                        s
                    } else null

                    onSave(selectedType, pVal, sVal, noteText.ifBlank { null })
                },
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                modifier = Modifier.testTag("save_manual_entry_button")
            ) {
                Text("Save to Timeline", color = WarmSurface)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
fun DocumentUploadDialog(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    onUploadAndExtract: (String, String, String) -> Unit
) {
    if (!isOpen) return

    var fileName by remember { mutableStateOf("Lab_Results_Panel.txt") }
    var documentContent by remember {
        mutableStateOf(
            "COMPREHENSIVE METABOLIC PANEL\n" +
            "Collection Date: Oct 2026\n" +
            "Fasting Blood Glucose: 98 mg/dL (Normal: 70-99)\n" +
            "Resting Blood Pressure: 122/79 mmHg\n" +
            "Resting Heart Rate: 68 BPM\n" +
            "Body Weight: 67.8 kg\n" +
            "Notes: Patient reports consistent sleep schedule and mild afternoon fatigue."
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Clinical Document & Lab Extraction",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Paste or review medical report text. HealthMind AI's structured entity extractor will parse biomarkers and append them to your verified timeline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("File Name / Source") },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = documentContent,
                    onValueChange = { documentContent = it },
                    label = { Text("Clinical Text / Lab Content") },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("document_content_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onUploadAndExtract(fileName, "TXT", documentContent)
                },
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                modifier = Modifier.testTag("extract_document_button")
            ) {
                Text("Extract Biomarkers", color = WarmSurface)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}

@Composable
fun HealthConnectSetupDialog(
    isOpen: Boolean,
    grantedCategories: Set<HealthMetricType>,
    onToggleCategory: (HealthMetricType) -> Unit,
    onConfirmConnect: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!isOpen) return

    val selectableMetrics = listOf(
        HealthMetricType.STEPS,
        HealthMetricType.HEART_RATE,
        HealthMetricType.SLEEP,
        HealthMetricType.SPO2,
        HealthMetricType.BLOOD_PRESSURE,
        HealthMetricType.BLOOD_GLUCOSE,
        HealthMetricType.WEIGHT,
        HealthMetricType.CALORIES
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Sync,
                    contentDescription = null,
                    tint = PrimaryTerracotta,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Connect Health Data",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "HealthMind AI integrates with Android Health Connect using a local-first privacy architecture. Select only the categories you wish to authorize:",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))

                selectableMetrics.forEach { type ->
                    val isChecked = grantedCategories.contains(type)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleCategory(type) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = isChecked,
                            onCheckedChange = { onToggleCategory(type) },
                            colors = CheckboxDefaults.colors(checkedColor = PrimaryTerracotta)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = type.displayName,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = TextPrimary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmConnect,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                modifier = Modifier.testTag("confirm_health_connect_button")
            ) {
                Text("Connect Selected Data", color = WarmSurface)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Manage Later", color = TextSecondary)
            }
        }
    )
}

@Composable
fun SosCountdownOverlay(
    secondsRemaining: Int,
    onCancel: () -> Unit
) {
    Dialog(
        onDismissRequest = { /* Cannot dismiss without clicking cancel */ },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xE6200A0A))
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(100.dp)
                        .clip(CircleShape)
                        .background(HealthDanger.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Emergency Alert",
                        tint = HealthDanger,
                        modifier = Modifier.size(56.dp)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "EMERGENCY SOS ACTIVATED",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    ),
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Broadcasting live GPS coordinates and telemetry to emergency contacts in:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFDDDDDD),
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(30.dp))

                // Large Countdown Number
                Text(
                    text = secondsRemaining.toString(),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = 80.sp
                    ),
                    color = HealthDanger
                )

                Spacer(modifier = Modifier.height(40.dp))

                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(52.dp)
                        .testTag("cancel_sos_button")
                ) {
                    Text(
                        text = "CANCEL ALERT",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = HealthDanger
                    )
                }
            }
        }
    }
}

@Composable
fun ActiveSosLiveMapScreen(
    session: SosSession,
    onStopSosRequest: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
            .padding(16.dp)
    ) {
        // Emergency Banner
        Surface(
            color = HealthDanger.copy(alpha = 0.15f),
            shape = RoundedCornerShape(16.dp),
            border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(HealthDanger, HealthDanger))),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(HealthDanger)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "LOCATION SHARING ACTIVE",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = HealthDanger
                    )
                    Text(
                        text = "Real-time GPS sharing session is active",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Live Simulated Map Area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1E2833))
                .border(1.dp, Color(0xFF2C3E50), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = null,
                    tint = HealthDanger,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "GPS Coordinates Streaming",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                Text(
                    text = "${String.format(Locale.US, "%.5f", session.currentLatitude)}, ${String.format(Locale.US, "%.5f", session.currentLongitude)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFA0B2C6)
                )
                Text(
                    text = "Live device GPS position",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF6B8299)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Telemetry Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = null, tint = HealthSuccess, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Battery", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    Text("${session.batteryLevel}%", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                }
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CellTower, contentDescription = null, tint = HealthInfo, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Network", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    Text(
                        text = session.networkStatus.ifBlank { "Network status unknown" },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Public Web Tracking URL info
        Card(
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = if (session.trackingToken.isNotBlank()) "Tracking link (configured domain)" else "Live tracking links are not configured yet.",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (session.trackingToken.isNotBlank()) session.trackingToken else "The emergency SMS includes your raw GPS coordinates instead.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PrimaryLight
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Emergency SMS prepared for: ${session.contactsNotified.joinToString(", ").ifEmpty { "no contacts selected" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Emergency Notice
        Text(
            text = "Emergency Disclaimer: HealthMind AI is an assistance feature and not an emergency service. In acute life-threatening situations, dial 911 or local emergency services directly.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(14.dp))

        Button(
            onClick = onStopSosRequest,
            colors = ButtonDefaults.buttonColors(containerColor = HealthDanger),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("stop_sos_button")
        ) {
            Text(
                text = "STOP SOS EMERGENCY",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
        }
    }
}
