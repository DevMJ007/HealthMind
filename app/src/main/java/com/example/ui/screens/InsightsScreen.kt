package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.*
import com.example.ui.HealthMindViewModel
import com.example.ui.components.FloatingSosTriggerButton
import com.example.ui.theme.*
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun InsightsScreen(
    viewModel: HealthMindViewModel,
    onSosRequested: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    var selectedReportType by remember { mutableStateOf("Weekly") }
    var feedbackSubmitted by remember { mutableStateOf(false) }
    var documentToDelete by remember { mutableStateOf<UploadedDocument?>(null) }
    var deletingDocumentId by remember { mutableStateOf<String?>(null) }
    var pendingDownloadDocument by remember { mutableStateOf<UploadedDocument?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadDestinationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destination: Uri? ->
        val document = pendingDownloadDocument
        if (destination != null && document != null) {
            viewModel.downloadMedicalDocument(document) { source, error ->
                if (source == null) {
                    Toast.makeText(context, error ?: "Could not download report.", Toast.LENGTH_LONG).show()
                } else {
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val input = context.contentResolver.openInputStream(source)
                                    ?: throw IllegalStateException("Could not read the downloaded report.")
                                val output = context.contentResolver.openOutputStream(destination, "w")
                                    ?: throw IllegalStateException("Could not write the selected download location.")
                                input.use { sourceStream -> output.use { targetStream -> sourceStream.copyTo(targetStream) } }
                            }
                        }
                        Toast.makeText(
                            context,
                            if (result.isSuccess) "Report downloaded." else result.exceptionOrNull()?.message ?: "Report download failed.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                pendingDownloadDocument = null
            }
        } else {
            pendingDownloadDocument = null
        }
    }

    Column(modifier = modifier.fillMaxSize().background(WarmBackground)) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "AI Health Reports",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "Evidence-grounded insights and medical report analysis",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setDocumentUploadOpen(true) }
                        .testTag("upload_report_button"),
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(18.dp),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(PrimaryLight.copy(alpha = 0.3f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.UploadFile,
                                contentDescription = null,
                                tint = PrimaryTerracotta,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Upload Medical Report",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = "PDF, image or document · extract health values",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Icon(
                            Icons.Default.ArrowForward,
                            contentDescription = "Choose a report",
                            tint = PrimaryTerracotta,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Report Generation Controls
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(20.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "GENERATE AI HEALTH REPORT",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(WarmSurfaceVariant)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            listOf("Daily", "Weekly", "Monthly").forEach { type ->
                                val isSelected = selectedReportType == type
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) PrimaryTerracotta else Color.Transparent)
                                        .clickable(enabled = !uiState.isGeneratingReport) { selectedReportType = type }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "$type Report",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSelected) WarmSurface else TextSecondary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Button(
                            onClick = {
                                feedbackSubmitted = false
                                viewModel.generateReport(selectedReportType)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                            enabled = !uiState.isGeneratingReport,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("generate_report_button")
                        ) {
                            if (uiState.isGeneratingReport) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = WarmSurface,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (uiState.isGeneratingReport) "Generating AI report…" else "Generate $selectedReportType Report",
                                color = WarmSurface
                            )
                        }
                    }
                }
            }

            // Generated Report Display Card
            val report = uiState.generatedReport
            if (report != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = WarmSurface),
                        shape = RoundedCornerShape(20.dp),
                        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "${report.type} AI Health Report",
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = report.dateRange,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                                Surface(
                                    color = WarmSurfaceVariant,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = report.confidenceLevel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextSecondary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // 1. Overview
                            Text(
                                text = "1. Summary & Overview",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = report.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )

                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Data reviewed",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = report.supportingData,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            // 2. Positive Changes
                            Text(
                                text = "2. Positive Progress",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = HealthSuccess
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            report.positiveChanges.forEach { p ->
                                Text(
                                    text = "• $p",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // 3. Changes to Monitor
                            Text(
                                text = "3. Changes to Monitor",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = HealthWarning
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            report.changesToMonitor.forEach { m ->
                                Text(
                                    text = "• $m",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // 4. Action Steps
                            Text(
                                text = "4. Suggested Next Steps",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            report.actionSteps.forEach { a ->
                                Text(
                                    text = "→ $a",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // 5. Medical Citations & Limitations
                            Surface(
                                color = WarmSurfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                    text = "Evidence and limitations",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    if (report.evidenceSources.isEmpty()) {
                                        Text(
                                            text = "No external medical sources were used for this summary.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                    } else {
                                        report.evidenceSources.forEach { src ->
                                            Text(text = "• $src", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Limitations: ${report.limitations}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = TextTertiary
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // User Feedback section
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (feedbackSubmitted) "Thank you for your feedback!" else "Was this report useful?",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )

                                if (!feedbackSubmitted) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { feedbackSubmitted = true },
                                            modifier = Modifier.height(32.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp)
                                        ) {
                                            Text("YES", fontSize = 11.sp)
                                        }
                                        OutlinedButton(
                                            onClick = { feedbackSubmitted = true },
                                            modifier = Modifier.height(32.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp)
                                        ) {
                                            Text("NOT USEFUL", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Uploaded Documents Section
            item {
                Text(
                    text = "EXTRACTED HEALTH DOCUMENTS",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    ),
                    color = TextSecondary
                )
            }

            if (uiState.documents.isEmpty()) {
                item {
                    Text(
                        text = "No medical reports uploaded yet. Tap 'Upload' to select a report from Android Files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else {
                items(uiState.documents) { doc ->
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
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).clickable {
                                    viewModel.downloadMedicalDocument(doc) { uri, error ->
                                        if (uri == null) {
                                            Toast.makeText(context, error ?: "Could not open report.", Toast.LENGTH_LONG).show()
                                        } else {
                                            val intent = Intent(Intent.ACTION_VIEW)
                                                .setDataAndType(uri, doc.fileType)
                                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            runCatching { context.startActivity(intent) }
                                                .onFailure { Toast.makeText(context, "No app can preview this file type.", Toast.LENGTH_LONG).show() }
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    text = doc.fileName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = doc.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Text(
                                    text = when (doc.reviewStatus) {
                                        "verified" -> "Reviewed values"
                                        "analyzing" -> "AI analysis in progress"
                                        "analysis_failed" -> "Analysis incomplete · saved on device"
                                        else -> "Review pending"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (doc.reviewStatus) {
                                        "verified" -> HealthSuccess
                                        "analysis_failed" -> PrimaryTerracotta
                                        else -> TextTertiary
                                    }
                                )
                                if (doc.reviewStatus == "pending_review") {
                                    TextButton(
                                        onClick = { viewModel.reviewSavedDocument(doc.id) },
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                                    ) {
                                        Text("Review & add values", color = PrimaryTerracotta)
                                    }
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(onClick = {
                                    viewModel.downloadMedicalDocument(doc) { uri, error ->
                                        if (uri == null) {
                                            Toast.makeText(context, error ?: "Could not open report.", Toast.LENGTH_LONG).show()
                                        } else {
                                            val intent = Intent(Intent.ACTION_VIEW)
                                                .setDataAndType(uri, doc.fileType)
                                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            runCatching { context.startActivity(intent) }
                                                .onFailure { Toast.makeText(context, "No app can preview this file type.", Toast.LENGTH_LONG).show() }
                                        }
                                    }
                                }) {
                                    Icon(Icons.Default.OpenInNew, contentDescription = "Open ${doc.fileName}", tint = PrimaryTerracotta)
                                }
                                IconButton(onClick = {
                                    pendingDownloadDocument = doc
                                    downloadDestinationLauncher.launch(doc.fileName)
                                }) {
                                    Icon(Icons.Default.FileDownload, contentDescription = "Download ${doc.fileName}", tint = PrimaryTerracotta)
                                }
                                IconButton(onClick = { documentToDelete = doc }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete ${doc.fileName}", tint = HealthDanger)
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.generatedReport == null && uiState.documents.isEmpty()) {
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
                            Text(
                                text = "No reports or documents yet.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Generate a report from your recorded health data, or upload a lab document to extract biomarkers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        documentToDelete?.let { document ->
            AlertDialog(
                onDismissRequest = { if (deletingDocumentId == null) documentToDelete = null },
                title = { Text("Delete medical report?") },
                text = { Text("${document.fileName} and its reviewed extracted values will be removed from your account.") },
                confirmButton = {
                    TextButton(
                        enabled = deletingDocumentId == null,
                        onClick = {
                            deletingDocumentId = document.id
                            viewModel.deleteMedicalDocument(document) { success, message ->
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                deletingDocumentId = null
                                if (success) documentToDelete = null
                            }
                        }
                    ) {
                        if (deletingDocumentId == document.id) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("Delete", color = HealthDanger)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { documentToDelete = null }, enabled = deletingDocumentId == null) { Text("Cancel") }
                }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End
        ) {
            FloatingSosTriggerButton(
                onHoldComplete = { onSosRequested?.invoke() ?: viewModel.sosManager.startCountdown(uiState.contacts) }
            )
        }
    }
}
