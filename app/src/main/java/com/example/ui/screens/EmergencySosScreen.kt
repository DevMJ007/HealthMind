package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.auth.AuthState
import com.example.domain.model.EmergencyContact
import com.example.sos.SosActivationState
import com.example.ui.HealthMindViewModel
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun EmergencySosScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val sosState by viewModel.sosManager.activationState.collectAsState()
    val currentSession by viewModel.sosManager.currentSession.collectAsState()
    val locationHistory by viewModel.sosManager.locationHistory.collectAsState()
    val locationStatus by viewModel.sosManager.locationStatusMessage.collectAsState()
    val alertDeliveryStatus by viewModel.sosManager.alertDeliveryStatus.collectAsState()

    var elapsedSeconds by remember { mutableStateOf(0) }
    var pendingSosContacts by remember { mutableStateOf<List<EmergencyContact>>(emptyList()) }
    var pendingSosUserName by remember { mutableStateOf("User") }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            viewModel.sosManager.activateSos(pendingSosContacts, pendingSosUserName)
        } else {
            viewModel.sosManager.notifyLocationPermissionRequired()
        }
    }

    LaunchedEffect(sosState, currentSession) {
        if (sosState == SosActivationState.ACTIVE) {
            val startedAt = currentSession?.startTime ?: System.currentTimeMillis()
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startedAt) / 1000L).toInt().coerceAtLeast(0)
                delay(1000L)
            }
        } else {
            elapsedSeconds = 0
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        // Header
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
                text = "Emergency SOS",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        }

        if (sosState == SosActivationState.ACTIVE) {
            ActiveSosView(
                elapsedSeconds = elapsedSeconds,
                contactCount = currentSession?.contactsNotified?.size ?: uiState.contacts.size,
                alertDeliveryStatus = alertDeliveryStatus,
                latitude = currentSession?.currentLatitude,
                longitude = currentSession?.currentLongitude,
                accuracyMeters = locationHistory.lastOrNull()?.accuracy,
                locationUpdates = locationHistory.size,
                onStop = { viewModel.setStopSosConfirmOpen(true) }
            )
        } else {
            SosReadyView(
                contacts = uiState.contacts,
                locationStatus = locationStatus,
                latitude = locationHistory.lastOrNull()?.latitude,
                longitude = locationHistory.lastOrNull()?.longitude,
                accuracyMeters = locationHistory.lastOrNull()?.accuracy,
                onSendSos = { selectedContacts ->
                    val userName = (viewModel.authManager.authState.value as? AuthState.Authenticated)?.user?.displayName ?: "User"
                    if (viewModel.sosManager.hasLocationPermission()) {
                        viewModel.sosManager.activateSos(selectedContacts, userName)
                    } else {
                        pendingSosContacts = selectedContacts
                        pendingSosUserName = userName
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun SosReadyView(
    contacts: List<EmergencyContact>,
    locationStatus: String?,
    latitude: Double?,
    longitude: Double?,
    accuracyMeters: Float?,
    onSendSos: (List<EmergencyContact>) -> Unit
) {
    var selectedContactIds by remember(contacts) {
        mutableStateOf(contacts.map { it.id }.toSet())
    }
    val hasFix = latitude != null && longitude != null
    val selectedCount = selectedContactIds.intersect(contacts.map { it.id }.toSet()).size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4F1)),
            shape = RoundedCornerShape(22.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, HealthDanger.copy(alpha = 0.12f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(HealthDanger.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (hasFix) Icons.Default.LocationOn else Icons.Default.LocationSearching,
                        contentDescription = null,
                        tint = HealthDanger,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (hasFix) "Location ready" else "Finding your location",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (hasFix) HealthSuccess.copy(alpha = 0.14f) else HealthWarning.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (hasFix) "GPS READY" else "SEARCHING",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hasFix) HealthSuccess else HealthWarning,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Text(
                        text = if (hasFix) {
                            String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
                        } else {
                            locationStatus ?: "Waiting for a GPS fix. You can still prepare an SOS message."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (hasFix) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = accuracyMeters?.let { "Accuracy ±${it.toInt()} m · included in your map link" }
                                ?: "GPS fix acquired · included in your map link",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Who should receive it?", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                Text("Choose contacts for your SOS message", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Surface(shape = RoundedCornerShape(50), color = WarmSurfaceVariant) {
                Text(
                    "$selectedCount selected",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                )
            }
        }

        if (contacts.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, WarmBorder),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.ContactEmergency, contentDescription = null, tint = HealthDanger, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "No emergency contacts saved",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "You can still continue and choose an app to share your alert and location link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
            ) {
                items(contacts) { contact ->
                    val isChecked = selectedContactIds.contains(contact.id)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedContactIds = if (isChecked) {
                                    selectedContactIds - contact.id
                                } else {
                                    selectedContactIds + contact.id
                                }
                            },
                        shape = RoundedCornerShape(18.dp),
                        color = if (isChecked) HealthDanger.copy(alpha = 0.06f) else WarmSurface,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (isChecked) HealthDanger.copy(alpha = 0.45f) else WarmBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(PrimaryLight.copy(alpha = 0.35f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = contact.name.take(1),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = PrimaryTerracotta
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = contact.phone,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    selectedContactIds = if (checked) selectedContactIds + contact.id else selectedContactIds - contact.id
                                },
                                colors = CheckboxDefaults.colors(checkedColor = HealthDanger),
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                }
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = WarmSurface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, WarmBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, tint = HealthDanger, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Message preview", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
                                Text("Your alert and map link will be filled in. Review and send from Messages.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Info, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                "Your messaging app opens with the SOS and map location ready. Tap Send to alert your selected contacts.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        Button(
            onClick = {
                val selected = contacts.filter { selectedContactIds.contains(it.id) }
                onSendSos(selected)
            },
            colors = ButtonDefaults.buttonColors(containerColor = HealthDanger),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .testTag("send_sos_action_btn")
        ) {
            Icon(Icons.Default.Sos, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Start SOS & send alert",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
        }
    }
}

@Composable
private fun ActiveSosView(
    elapsedSeconds: Int,
    contactCount: Int,
    alertDeliveryStatus: String?,
    latitude: Double?,
    longitude: Double?,
    accuracyMeters: Float?,
    locationUpdates: Int,
    onStop: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = EaseInOutQuad),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val hours = elapsedSeconds / 3600
    val minutes = (elapsedSeconds % 3600) / 60
    val seconds = elapsedSeconds % 60
    val timerStr = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "SOS Active",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = HealthDanger
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Live GPS tracking is active on this device",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }

        // Pulsating Center SOS Circle
        Box(
            modifier = Modifier
                .size(200.dp)
                .scale(pulseScale)
                .clip(CircleShape)
                .background(HealthDanger.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(130.dp)
                    .clip(CircleShape)
                    .background(HealthDanger),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "SOS",
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = timerStr,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp
                ),
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = alertDeliveryStatus ?: if (contactCount > 0)
                    "SOS alert started for $contactCount saved contact(s)"
                else
                    "No contacts selected — add emergency contacts in Profile",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Real GPS telemetry (honest "acquiring" state when no fix yet)
            Surface(
                color = WarmSurfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (latitude != null && longitude != null) {
                        Text(
                            text = String.format(Locale.US, "%.5f, %.5f", latitude, longitude),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = buildString {
                                append(accuracyMeters?.let { "±${it.toInt()} m" } ?: "GPS fix pending")
                                append(" • $locationUpdates updates")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    } else {
                        Text(
                            text = "Acquiring GPS location…",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = HealthWarning
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(30.dp))

            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = WarmSurfaceVariant),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, WarmBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("stop_sharing_btn")
            ) {
                Text(
                    text = "Stop Sharing",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryTerracotta
                )
            }
        }
    }
}
