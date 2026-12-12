package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import com.example.domain.model.HealthMetricType
import com.example.healthconnect.HealthConnectAvailability
import com.example.healthconnect.HealthConnectBridge
import com.example.healthconnect.OnboardingStep
import com.example.healthconnect.PermissionStepStatus
import com.example.ui.HealthMindViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun WelcomeOnboardingScreen(
    onContinue: () -> Unit,
    onSkip: () -> Unit
) {
    OnboardingScaffold(
        title = "Welcome to HealthMind AI",
        stepLabel = "Step 1 of 4",
        body = "HealthMind AI can track activity and health records you authorize, show personalized insights, send reminders you configure, and use location only when you activate SOS or another location feature.",
        onPrimary = onContinue,
        primaryLabel = "Continue setup",
        onSecondary = onSkip,
        secondaryLabel = "Skip for now"
    )
}

@Composable
fun HealthConnectOnboardingStep(
    bridge: HealthConnectBridge,
    viewModel: HealthMindViewModel,
    onContinue: () -> Unit,
    onSkip: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<PermissionStepStatus?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val permissionContract = remember {
        PermissionController.createRequestPermissionResultContract()
    }
    val permissionLauncher = rememberLauncherForActivityResult(permissionContract) { granted ->
        scope.launch {
            val categories = bridge.onPermissionsResult(granted)
            status = if (categories.isNotEmpty()) PermissionStepStatus.GRANTED else PermissionStepStatus.NOT_GRANTED
            statusMessage = if (categories.isNotEmpty()) {
                "Granted ${categories.size} data type(s)."
            } else {
                "Permission not granted. You can retry or continue without Health Connect."
            }
            if (categories.isNotEmpty()) {
                viewModel.syncHealthConnectNow(showNotifications = false)
                onContinue()
            }
        }
    }

    val availability = bridge.checkAvailability()
    val requestedTypes = HealthConnectBridge.DEFAULT_SYNC_CATEGORIES

    OnboardingScaffold(
        title = "Health Connect",
        stepLabel = "Step 2 of 4",
        body = "Choose which health data types to share. HealthMind reads recent records by default; access to records older than 30 days is optional.",
        status = status,
        statusMessage = statusMessage,
        onPrimary = {
            when (availability) {
                HealthConnectAvailability.NOT_INSTALLED -> {
                    context.startActivity(bridge.createDownloadIntent())
                    status = PermissionStepStatus.UNAVAILABLE
                    statusMessage = "Install Health Connect from the Play Store, then return and tap Request permissions."
                }
                HealthConnectAvailability.NOT_SUPPORTED -> {
                    status = PermissionStepStatus.UNAVAILABLE
                    statusMessage = "Health Connect is not supported on this device."
                    onSkip()
                }
                HealthConnectAvailability.AVAILABLE -> {
                    scope.launch {
                        val missing = bridge.getMissingHealthPermissions(requestedTypes)
                        if (missing.isEmpty()) {
                            val categories = bridge.refreshGrantedPermissionsFromPlatform()
                            status = if (categories.isNotEmpty()) PermissionStepStatus.GRANTED else PermissionStepStatus.NOT_GRANTED
                            statusMessage = if (categories.isNotEmpty()) {
                                "Your existing Health Connect permissions are ready."
                            } else {
                                "No Health Connect categories are authorized yet."
                            }
                            if (categories.isNotEmpty()) {
                                viewModel.syncHealthConnectNow(showNotifications = false)
                                onContinue()
                            }
                        } else {
                            permissionLauncher.launch(missing)
                        }
                    }
                }
            }
        },
        primaryLabel = when (availability) {
            HealthConnectAvailability.NOT_INSTALLED -> "Install Health Connect"
            else -> "Request permissions"
        },
        onSecondary = onSkip,
        secondaryLabel = "Skip"
    )
}

@Composable
fun NotificationsOnboardingStep(
    onContinue: () -> Unit,
    onSkip: () -> Unit
) {
    var status by remember { mutableStateOf<PermissionStepStatus?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        status = if (granted) PermissionStepStatus.GRANTED else PermissionStepStatus.NOT_GRANTED
        statusMessage = if (granted) {
            "Notifications enabled."
        } else {
            "Notifications not granted. You can enable them later in Settings."
        }
        onContinue()
    }

    OnboardingScaffold(
        title = "Notifications",
        stepLabel = "Step 3 of 4",
        body = "Allow notifications for health summaries, goal reminders, and SOS status while an emergency session is active.",
        status = status,
        statusMessage = statusMessage,
        onPrimary = {
            if (Build.VERSION.SDK_INT >= 33) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                status = PermissionStepStatus.GRANTED
                statusMessage = "Not required on this Android version."
                onContinue()
            }
        },
        primaryLabel = "Allow notifications",
        onSecondary = onSkip,
        secondaryLabel = "Skip"
    )
}

@Composable
fun LocationOnboardingStep(
    onContinue: () -> Unit,
    onSkip: () -> Unit
) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<PermissionStepStatus?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fine = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        status = if (fine || coarse) PermissionStepStatus.GRANTED else PermissionStepStatus.NOT_GRANTED
        statusMessage = when {
            fine -> "Precise location granted for SOS."
            coarse -> "Approximate location granted for SOS."
            else -> "Location not granted. SOS will ask again when you use it."
        }
        onContinue()
    }

    OnboardingScaffold(
        title = "Location for SOS",
        stepLabel = "Step 4 of 4",
        body = "SOS uses foreground location only while you activate an emergency session. We do not track location in the background.",
        status = status,
        statusMessage = statusMessage,
        onPrimary = {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        },
        primaryLabel = "Allow location",
        onSecondary = {
            status = PermissionStepStatus.SKIPPED
            onSkip()
        },
        secondaryLabel = "Skip",
        extraContent = {
            TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }) {
                Text("Open location settings")
            }
        }
    )
}

@Composable
fun OnboardingFinishedScreen(onComplete: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = HealthSuccess, modifier = Modifier.size(72.dp))
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "Setup complete",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "You can change permissions anytime from Profile → Connected Apps or Android Settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onComplete,
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text("Go to dashboard", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OnboardingScaffold(
    title: String,
    stepLabel: String,
    body: String,
    status: PermissionStepStatus? = null,
    statusMessage: String? = null,
    onPrimary: () -> Unit,
    primaryLabel: String,
    onSecondary: () -> Unit,
    secondaryLabel: String,
    extraContent: @Composable (ColumnScope.() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(stepLabel, style = MaterialTheme.typography.labelMedium, color = TextTertiary)
            Spacer(modifier = Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
            Spacer(modifier = Modifier.height(12.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            if (status != null) {
                Spacer(modifier = Modifier.height(16.dp))
                StatusChip(status = status, message = statusMessage)
            }
            extraContent?.invoke(this)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPrimary,
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) { Text(primaryLabel, fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = onSecondary,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) { Text(secondaryLabel) }
        }
    }
}

@Composable
private fun StatusChip(status: PermissionStepStatus, message: String?) {
    val (label, color) = when (status) {
        PermissionStepStatus.GRANTED -> "Granted" to HealthSuccess
        PermissionStepStatus.NOT_GRANTED -> "Not granted" to HealthWarning
        PermissionStepStatus.UNAVAILABLE -> "Unavailable" to TextTertiary
        PermissionStepStatus.SKIPPED -> "Skipped" to TextSecondary
    }
    Column {
        Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = color
            )
        }
        message?.let {
            Spacer(modifier = Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}
