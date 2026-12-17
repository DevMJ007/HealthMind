package com.example.ui.components

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.*
import com.example.ui.DocumentReviewDraft
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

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

    val quickMetrics = listOf(
        HealthMetricType.BLOOD_PRESSURE,
        HealthMetricType.BLOOD_GLUCOSE,
        HealthMetricType.HEART_RATE,
        HealthMetricType.WEIGHT,
        HealthMetricType.SPO2,
        HealthMetricType.CALORIES,
        HealthMetricType.BODY_TEMP,
        HealthMetricType.HYDRATION
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(28.dp),
            color = WarmSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, WarmBorder),
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(PrimaryLight.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = PrimaryTerracotta)
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Log health data",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text("Add a measurement to your timeline", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))
                Text(
                    text = "Choose a measurement",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))

                quickMetrics.chunked(2).forEach { rowMetrics ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowMetrics.forEach { type ->
                            val selected = selectedType == type
                            Surface(
                                onClick = {
                                    selectedType = type
                                    primaryValueText = ""
                                    secondaryValueText = ""
                                    errorMessage = null
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 58.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) PrimaryLight.copy(alpha = 0.45f) else WarmBackground,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (selected) PrimaryTerracotta.copy(alpha = 0.65f) else WarmBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = type.displayName,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (selected) PrimaryTerracotta else TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "Selected",
                                            tint = PrimaryTerracotta,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Spacer(modifier = Modifier.height(12.dp))
                if (selectedType == HealthMetricType.BLOOD_PRESSURE) {
                    Text("Blood pressure", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = primaryValueText,
                            onValueChange = { primaryValueText = it; errorMessage = null },
                            label = { Text("Systolic") },
                            placeholder = { Text("120") },
                            suffix = { Text("mmHg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("input_systolic")
                        )
                        OutlinedTextField(
                            value = secondaryValueText,
                            onValueChange = { secondaryValueText = it; errorMessage = null },
                            label = { Text("Diastolic") },
                            placeholder = { Text("80") },
                            suffix = { Text("mmHg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("input_diastolic")
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = primaryValueText,
                        onValueChange = { primaryValueText = it; errorMessage = null },
                        label = { Text(selectedType.displayName) },
                        placeholder = { Text(selectedType.standardBaseline.toString()) },
                        suffix = { Text(selectedType.unit) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_metric_value")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note (optional)") },
                    placeholder = { Text("Fasting, after exercise, symptoms…") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("input_metric_note")
                )

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(errorMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = HealthDanger)
                }

                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        val primary = primaryValueText.toDoubleOrNull()
                        if (primary == null) {
                            errorMessage = "Enter a valid measurement."
                            return@Button
                        }
                        val secondary = if (selectedType == HealthMetricType.BLOOD_PRESSURE) {
                            secondaryValueText.toDoubleOrNull() ?: run {
                                errorMessage = "Enter both blood pressure numbers."
                                return@Button
                            }
                        } else null
                        onSave(selectedType, primary, secondary, noteText.ifBlank { null })
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(54.dp).testTag("save_manual_entry_button")
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save measurement", color = WarmSurface, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        }
    }
}

@Composable
fun DocumentUploadDialog(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    isUploading: Boolean,
    uploadProgress: Float,
    uploadError: String?,
    reviewDraft: DocumentReviewDraft?,
    isSavingReview: Boolean,
    onUploadAndExtract: (Uri, String, String, String) -> Unit,
    onCancelUpload: () -> Unit,
    onConfirmReview: () -> Unit
) {
    if (!isOpen) return

    val context = LocalContext.current
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var selectedFileSize by remember { mutableStateOf<String?>(null) }
    var selectedSizeBytes by remember { mutableLongStateOf(0L) }
    var selectedMimeType by remember { mutableStateOf("") }
    var selectedDocumentId by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val visibleDraft = reviewDraft?.takeIf { it.id == selectedDocumentId || selectedUri == null }

    LaunchedEffect(isOpen, reviewDraft?.id) {
        if (isOpen && reviewDraft != null && reviewDraft.id != selectedDocumentId) {
            selectedUri = null
            selectedDocumentId = reviewDraft.id
            selectedFileName = reviewDraft.fileName
            selectedMimeType = reviewDraft.mimeType
            selectedSizeBytes = reviewDraft.fileSizeBytes
            selectedFileSize = "${reviewDraft.fileSizeBytes / 1024} KB"
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            errorMessage = null
            var name = "Medical_Report"
            var sizeBytes = 0L
            try {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIndex != -1) name = cursor.getString(nameIndex) ?: name
                        if (sizeIndex != -1) sizeBytes = cursor.getLong(sizeIndex)
                    }
                }
            } catch (e: Exception) {
                Log.w("DocumentUpload", "Error reading file meta: ${e.message}")
            }

            val resolvedMimeType = context.contentResolver.getType(uri)
            val mimeType = resolvedMimeType?.takeUnless { it == "application/octet-stream" } ?: when {
                name.endsWith(".pdf", true) -> "application/pdf"
                name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> "image/jpeg"
                name.endsWith(".png", true) -> "image/png"
                name.endsWith(".docx", true) -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                name.endsWith(".doc", true) -> "application/msword"
                name.endsWith(".txt", true) -> "text/plain"
                else -> "application/octet-stream"
            }
            selectedUri = uri
            selectedFileName = name
            selectedDocumentId = UUID.randomUUID().toString()
            selectedMimeType = mimeType
            selectedSizeBytes = sizeBytes
            selectedFileSize = if (sizeBytes > 0) "${sizeBytes / 1024} KB" else "Unknown size"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Upload Medical Report",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    text = "Choose a report from Android Files. It stays in this app's private storage on this device; Firebase AI Logic analyzes the selected contents.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedButton(
                    onClick = {
                        filePickerLauncher.launch(
                            arrayOf(
                                "application/pdf",
                                "image/jpeg",
                                "image/png",
                                "application/msword",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "text/plain"
                            )
                        )
                    },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PrimaryTerracotta),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("browse_files_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(selectedFileName ?: "Browse Android Files", fontWeight = FontWeight.Bold)
                }

                if (selectedFileName != null || visibleDraft != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmBackground),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Selected: ${selectedFileName ?: visibleDraft?.fileName}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Type: ${selectedMimeType.ifBlank { visibleDraft?.mimeType ?: "Unknown" }} • Size: ${selectedFileSize ?: visibleDraft?.fileSizeBytes?.let { "${it / 1024} KB" } ?: "N/A"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                if (isUploading) {
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { uploadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = PrimaryTerracotta
                    )
                    Text("Saving and analyzing ${(uploadProgress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }

                if (visibleDraft != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(visibleDraft.analysis.summary, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Spacer(modifier = Modifier.height(8.dp))
                    if (visibleDraft.analysis.biomarkers.isEmpty()) {
                        Text("No structured values were extracted. You can save the report to history without adding health records.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    } else {
                        Text("Review extracted values", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                        visibleDraft.analysis.biomarkers.forEach { biomarker ->
                            Text(
                                text = buildString {
                                    append(biomarker.name)
                                    append(": ")
                                    append(biomarker.value)
                                    biomarker.secondaryValue?.let { append(" / $it") }
                                    append(" ${biomarker.unit}")
                                    biomarker.referenceRange?.let { append(" · reference: $it") }
                                    biomarker.collectionDate?.let { append(" · date: $it") }
                                    biomarker.confidence?.let { append(" · extraction confidence: ${(it * 100).toInt()}%") }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        Text("Values are saved to health records only after you confirm this review.", style = MaterialTheme.typography.labelSmall, color = TextTertiary, modifier = Modifier.padding(top = 8.dp))
                    }
                }

                val visibleError = uploadError ?: errorMessage
                if (visibleError != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = visibleError, color = HealthDanger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (visibleDraft != null) {
                        onConfirmReview()
                    } else if (selectedUri == null || selectedFileName == null) {
                        errorMessage = "Please select a file first using Browse Android Files."
                        return@Button
                    } else if (selectedMimeType !in setOf(
                            "application/pdf", "image/jpeg", "image/png", "application/msword",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain"
                        )) {
                        errorMessage = "Choose a PDF, JPG, PNG, DOC, DOCX or TXT report."
                        return@Button
                    }
                    else {
                        onUploadAndExtract(selectedUri!!, selectedDocumentId, selectedFileName!!, selectedMimeType)
                    }
                },
                enabled = visibleDraft != null && !isSavingReview || selectedUri != null && !isUploading && !isSavingReview,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                modifier = Modifier.testTag("extract_document_button")
            ) {
                if (isUploading || isSavingReview) {
                    CircularProgressIndicator(color = WarmSurface, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isUploading) "Analyzing…" else "Saving values…", color = WarmSurface, fontWeight = FontWeight.Bold)
                } else if (visibleDraft != null) {
                    Text(if (visibleDraft.analysis.biomarkers.isEmpty()) "Save Report to History" else "Confirm & Save Values", color = WarmSurface, fontWeight = FontWeight.Bold)
                } else {
                    Text("Save & Analyze Report", color = WarmSurface, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = if (isUploading) onCancelUpload else onDismiss) {
                Text(if (isUploading) "Cancel analysis" else "Close", color = TextSecondary)
            }
        }
    )
}

@Composable
fun HealthConnectSetupDialog(
    isOpen: Boolean,
    grantedCategories: Set<HealthMetricType>,
    includeHealthHistory: Boolean,
    onToggleCategory: (HealthMetricType) -> Unit,
    onToggleHistory: () -> Unit,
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState())
            ) {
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

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleHistory)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = includeHealthHistory,
                        onCheckedChange = { onToggleHistory() },
                        colors = CheckboxDefaults.colors(checkedColor = PrimaryTerracotta)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Include health records older than 30 days (optional)",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = TextPrimary
                    )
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
    alertDeliveryStatus: String?,
    onStopSosRequest: () -> Unit,
    onRetryAlert: () -> Unit
) {
    val hasLocation = session.currentLatitude.isFinite() && session.currentLongitude.isFinite() &&
        (session.currentLatitude != 0.0 || session.currentLongitude != 0.0)
    val mapsLink = if (hasLocation) {
        "https://maps.google.com/?q=${String.format(Locale.US, "%.5f,%.5f", session.currentLatitude, session.currentLongitude)}"
    } else ""
    val deliveryNeedsAction = alertDeliveryStatus?.let { status ->
        status.contains("failed", ignoreCase = true) ||
            status.contains("could not", ignoreCase = true) ||
            status.contains("no sms app", ignoreCase = true) ||
            status.contains("did not confirm", ignoreCase = true) ||
            status.contains("not sent yet", ignoreCase = true) ||
            status.contains("invalid", ignoreCase = true)
    } == true
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
            .verticalScroll(rememberScrollState())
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
                        text = alertDeliveryStatus ?: "Live GPS tracking is active",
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

        // Location URL shared in the SMS; a separate hosted live-tracking site is optional.
        Card(
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = if (session.trackingToken.isNotBlank()) "Live tracking link" else "Location link for your SOS message",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when {
                        session.trackingToken.isNotBlank() -> session.trackingToken
                        mapsLink.isNotBlank() -> mapsLink
                        else -> "Waiting for a GPS fix. The SOS message will say when location is unavailable."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (mapsLink.isNotBlank() || session.trackingToken.isNotBlank()) PrimaryTerracotta else TextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = alertDeliveryStatus
                        ?: "Selected contacts: ${session.contactsNotified.joinToString(", ").ifEmpty { "none — use Share to choose an app" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                if (deliveryNeedsAction) {
                    TextButton(
                        onClick = onRetryAlert,
                        contentPadding = PaddingValues(horizontal = 0.dp)
                    ) {
                        Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Messages to retry", color = PrimaryTerracotta)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Emergency Notice
        Text(
            text = "Emergency Disclaimer: HealthMind AI is an assistance feature, not an emergency service. For emergencies in India, call 112.",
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
