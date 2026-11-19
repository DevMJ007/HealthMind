package com.example.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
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
import androidx.compose.ui.window.Dialog
import com.example.auth.AuthState
import com.example.data.settings.HealthGoals
import com.example.data.settings.NotificationPrefs
import com.example.domain.model.EmergencyContact
import com.example.ui.HealthMindViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// Shared scaffold for all sub-screens
// ---------------------------------------------------------------------------
@Composable
fun SubScreenScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            content = content
        )
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun SubCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = WarmSurface),
        shape = RoundedCornerShape(20.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

// ---------------------------------------------------------------------------
// A. PERSONAL INFORMATION
// ---------------------------------------------------------------------------
@Composable
fun PersonalInfoScreen(viewModel: HealthMindViewModel, onBack: () -> Unit) {
    val authState by viewModel.authManager.authState.collectAsState()
    val user = (authState as? AuthState.Authenticated)?.user

    var isEditing by remember { mutableStateOf(false) }
    var nameInput by remember(user?.displayName) { mutableStateOf(user?.displayName ?: "") }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    SubScreenScaffold(title = "Personal Information", onBack = onBack) {
        SubCard {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(PrimaryLight.copy(alpha = 0.35f))
                        .border(2.dp, PrimaryTerracotta, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = (user?.displayName ?: "H").take(1).uppercase(),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontWeight = FontWeight.Bold, color = PrimaryTerracotta
                        )
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                InfoRow(label = "Display name", value = user?.displayName?.ifEmpty { "Not set" } ?: "Not set")
                InfoRow(
                    label = "Email",
                    value = user?.email?.ifEmpty { "Not available (phone-only account)" } ?: "Not available"
                )
                InfoRow(label = "Phone", value = user?.uid?.takeIf { false } ?: "Not available")
                InfoRow(label = "Sign-in provider", value = user?.provider ?: "Unknown")
                InfoRow(label = "Account ID (UID)", value = user?.uid ?: "Not signed in")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (!isEditing) {
            Button(
                onClick = { isEditing = true; message = null },
                colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("edit_name_button")
            ) { Text("Edit Display Name", fontWeight = FontWeight.Bold) }
        } else {
            SubCard {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    supportingText = {
                        if (nameInput.isBlank()) Text("Name cannot be empty", color = HealthDanger)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            isEditing = false
                            nameInput = user?.displayName ?: ""
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Cancel") }
                    Button(
                        onClick = {
                            saving = true
                            viewModel.updateDisplayName(nameInput) { ok, msg ->
                                saving = false
                                message = msg
                                if (ok) isEditing = false
                            }
                        },
                        enabled = nameInput.isNotBlank() && !saving,
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (saving) CircularProgressIndicator(color = WarmSurface, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        else Text("Save", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        message?.let {
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f).padding(start = 16.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// B. CONNECTED APPS (Health Connect)
// ---------------------------------------------------------------------------
@Composable
fun ConnectedAppsScreen(viewModel: HealthMindViewModel, onBack: () -> Unit) {
    val uiState by viewModel.uiState.collectAsState()
    val hcState by viewModel.healthConnectBridge.connectionState.collectAsState()
    val availability = viewModel.healthConnectBridge.getAvailabilityState()
    val lastSync = uiState.syncState.lastSyncTime

    SubScreenScaffold(title = "Connected Apps", onBack = onBack) {
        SubCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Favorite, contentDescription = null, tint = CategoryRed, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Google Health Connect", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                    Text(
                        text = when {
                            availability == "Not supported" -> "Not supported on this device"
                            availability == "Not installed" -> "Not installed"
                            hcState == com.example.healthconnect.HealthConnectConnectionState.CONNECTED -> "Connected"
                            else -> "Not connected"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hcState == com.example.healthconnect.HealthConnectConnectionState.CONNECTED) HealthSuccess else TextSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = when (availability) {
                    "Not supported" -> "This Android version does not support Health Connect. Health data cannot be read on this device."
                    "Not installed" -> "Health Connect is not installed. Install it from the Play Store, then return here to connect."
                    else -> "Health Connect is available. Grant the requested permissions to read your health records."
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { viewModel.setHealthConnectSetupOpen(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                    modifier = Modifier.weight(1f)
                ) { Text(if (hcState == com.example.healthconnect.HealthConnectConnectionState.CONNECTED) "Manage permissions" else "Connect", fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    onClick = { viewModel.syncHealthConnectNow() },
                    enabled = hcState == com.example.healthconnect.HealthConnectConnectionState.CONNECTED,
                    modifier = Modifier.weight(1f)
                ) { Text("Sync Now") }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Last successful sync: " + (lastSync?.let {
                    SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(it))
                } ?: "Never"),
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
            if (uiState.syncState.message.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = uiState.syncState.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// C. HEALTH GOALS
// ---------------------------------------------------------------------------
@Composable
fun HealthGoalsScreen(viewModel: HealthMindViewModel, onBack: () -> Unit) {
    val goals by viewModel.goals.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val units by viewModel.units.collectAsState()

    var stepsText by remember(goals.dailySteps) { mutableStateOf(goals.dailySteps.toInt().toString()) }
    var sleepText by remember(goals.sleepHours) { mutableStateOf(goals.sleepHours.toString()) }
    var hydrationText by remember(goals.hydrationMl) { mutableStateOf(goals.hydrationMl.toInt().toString()) }
    var savedMsg by remember { mutableStateOf<String?>(null) }

    val latestSteps = uiState.records.filter { it.type == com.example.domain.model.HealthMetricType.STEPS }.maxByOrNull { it.timestamp }?.value ?: 0.0
    val latestSleep = uiState.records.filter { it.type == com.example.domain.model.HealthMetricType.SLEEP }.maxByOrNull { it.timestamp }?.value ?: 0.0
    val latestHydration = uiState.records.filter { it.type == com.example.domain.model.HealthMetricType.HYDRATION }.maxByOrNull { it.timestamp }?.value ?: 0.0

    SubScreenScaffold(title = "Health Goals", onBack = onBack) {
        SubCard {
            GoalField(
                label = "Daily steps",
                value = stepsText,
                unit = "steps",
                progress = if (goals.dailySteps > 0) (latestSteps / goals.dailySteps).toFloat() else 0f,
                progressText = if (latestSteps > 0) "${"%,.0f".format(latestSteps)} of ${"%,.0f".format(goals.dailySteps)}" else "No step records yet",
                onChange = { stepsText = it.filter { c -> c.isDigit() }.take(6) }
            )
            Spacer(modifier = Modifier.height(14.dp))
            GoalField(
                label = "Sleep duration",
                value = sleepText,
                unit = "hours",
                progress = if (goals.sleepHours > 0) (latestSleep / goals.sleepHours).toFloat() else 0f,
                progressText = if (latestSleep > 0) "${"%.1f".format(latestSleep)} of ${"%.1f".format(goals.sleepHours)} h" else "No sleep records yet",
                onChange = { sleepText = it.filter { c -> c.isDigit() || c == '.' }.take(4) }
            )
            Spacer(modifier = Modifier.height(14.dp))
            GoalField(
                label = "Hydration",
                value = hydrationText,
                unit = if (units == "imperial") "mL (logged manually)" else "mL (logged manually)",
                progress = if (goals.hydrationMl > 0) (latestHydration / goals.hydrationMl).toFloat() else 0f,
                progressText = if (latestHydration > 0) "${"%,.0f".format(latestHydration)} of ${"%,.0f".format(goals.hydrationMl)} mL" else "No hydration records yet (manual logging)",
                onChange = { hydrationText = it.filter { c -> c.isDigit() }.take(5) }
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        stepsText = goals.dailySteps.toInt().toString()
                        sleepText = goals.sleepHours.toString()
                        hydrationText = goals.hydrationMl.toInt().toString()
                        savedMsg = null
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Cancel") }
                Button(
                    onClick = {
                        val steps = stepsText.toFloatOrNull()
                        val sleep = sleepText.toFloatOrNull()
                        val hydration = hydrationText.toFloatOrNull()
                        if (steps == null || steps < 1000) { savedMsg = "Daily steps must be at least 1,000."; return@Button }
                        if (sleep == null || sleep < 3f || sleep > 14f) { savedMsg = "Sleep goal must be between 3 and 14 hours."; return@Button }
                        if (hydration == null || hydration < 500) { savedMsg = "Hydration goal must be at least 500 mL."; return@Button }
                        viewModel.saveGoals(
                            HealthGoals(dailySteps = steps, sleepHours = sleep, hydrationMl = hydration)
                        )
                        savedMsg = "Goals saved."
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                    modifier = Modifier.weight(1f)
                ) { Text("Save Goals", fontWeight = FontWeight.Bold) }
            }
            savedMsg?.let {
                Spacer(modifier = Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.labelMedium, color = TextSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Progress is calculated from your real records only. Hydration is currently manual-entry unless an authorized source writes it to Health Connect.",
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary
        )
    }
}

@Composable
private fun GoalField(
    label: String,
    value: String,
    unit: String,
    progress: Float,
    progressText: String,
    onChange: (String) -> Unit
) {
    Text(text = label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
    Spacer(modifier = Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            suffix = { Text(unit, style = MaterialTheme.typography.labelSmall, color = TextTertiary) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(modifier = Modifier.height(6.dp))
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        color = PrimaryTerracotta,
        trackColor = WarmSurfaceVariant,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(progressText, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
}

// ---------------------------------------------------------------------------
// D. EMERGENCY CONTACTS
// ---------------------------------------------------------------------------
@Composable
fun EmergencyContactsScreen(viewModel: HealthMindViewModel, onBack: () -> Unit) {
    val contacts by viewModel.uiState.collectAsState()
    val contactList = contacts.contacts

    var editingContact by remember { mutableStateOf<EmergencyContact?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var deletingContact by remember { mutableStateOf<EmergencyContact?>(null) }

    SubScreenScaffold(title = "Emergency Contacts", onBack = onBack) {
        if (contactList.isEmpty()) {
            SubCard {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp)
                ) {
                    Icon(Icons.Default.ContactPhone, contentDescription = null, tint = PrimaryTerracotta, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("No emergency contacts yet", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Add at least one contact so the SOS alert can reach someone. Contacts are stored on this device under your account only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        } else {
            contactList.forEach { contact ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(16.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(42.dp).clip(CircleShape).background(PrimaryLight.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(contact.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = PrimaryTerracotta))
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(contact.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                                if (contact.isPrimary) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(color = HealthSuccess.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp)) {
                                        Text("PRIMARY", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold), color = HealthSuccess, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                                    }
                                }
                            }
                            Text(contact.phone, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            if (contact.relationship.isNotBlank()) {
                                Text(contact.relationship, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                            }
                        }
                        IconButton(onClick = { editingContact = contact }) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit", tint = PrimaryTerracotta, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { deletingContact = contact }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = HealthDanger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        Button(
            onClick = { showAddDialog = true },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("add_contact_button")
        ) {
            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Add Emergency Contact", fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Contacts are entered manually. They are stored locally under your account. SOS alerts are sent from your own messaging app — you confirm the send.",
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary
        )
    }

    // Add / Edit dialog
    if (showAddDialog || editingContact != null) {
        ContactEditorDialog(
            existing = editingContact,
            contacts = contactList,
            onDismiss = { showAddDialog = false; editingContact = null },
            onSave = { name, phone, relationship, isPrimary ->
                val editing = editingContact
                if (editing != null) {
                    viewModel.updateEmergencyContact(editing.id, name, phone, relationship, isPrimary)
                } else {
                    viewModel.addEmergencyContact(name, phone, relationship, isPrimary)
                }
                showAddDialog = false
                editingContact = null
            }
        )
    }

    // Delete confirmation
    deletingContact?.let { contact ->
        AlertDialog(
            onDismissRequest = { deletingContact = null },
            title = { Text("Delete contact") },
            text = { Text("Remove ${contact.name} from your emergency contacts?") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteEmergencyContact(contact.id)
                    deletingContact = null
                }) { Text("Delete", color = HealthDanger) }
            },
            dismissButton = {
                TextButton(onClick = { deletingContact = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ContactEditorDialog(
    existing: EmergencyContact?,
    contacts: List<EmergencyContact>,
    onDismiss: () -> Unit,
    onSave: (name: String, phone: String, relationship: String, isPrimary: Boolean) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var relationship by remember { mutableStateOf(existing?.relationship ?: "") }
    var isPrimary by remember { mutableStateOf(existing?.isPrimary ?: contacts.isEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = WarmSurface),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = if (existing == null) "Add Emergency Contact" else "Edit Emergency Contact",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Contact name") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' }.take(15) },
                    label = { Text("Phone number (with country code, e.g. +91…)") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone
                    ),
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = relationship, onValueChange = { relationship = it },
                    label = { Text("Relationship (optional)") }, singleLine = true,
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { isPrimary = !isPrimary },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = isPrimary, onCheckedChange = { isPrimary = it })
                    Text("Set as primary emergency contact", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                error?.let {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = HealthDanger)
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(
                        onClick = {
                            val cleanPhone = phone.trim()
                            when {
                                name.isBlank() -> error = "Enter a contact name."
                                cleanPhone.filter { ch -> ch.isDigit() }.length !in 7..15 ->
                                    error = "Enter a valid phone number (7-15 digits, including country code)."
                                contacts.any { it.phone == cleanPhone && it.id != existing?.id } ->
                                    error = "This phone number is already saved."
                                else -> onSave(name.trim(), cleanPhone, relationship.trim(), isPrimary)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryTerracotta),
                        modifier = Modifier.weight(1f)
                    ) { Text("Save", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// E. NOTIFICATIONS
// ---------------------------------------------------------------------------
@Composable
fun NotificationsScreen(viewModel: HealthMindViewModel, onBack: () -> Unit) {
    val prefs by viewModel.notificationPrefs.collectAsState()
    var permissionMessage by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionMessage = if (granted) "Notification permission granted."
        else "Notification permission denied. Reminders will not appear; you can enable it in Android Settings."
    }

    fun update(transform: (NotificationPrefs) -> NotificationPrefs) {
        viewModel.saveNotificationPrefs(transform(prefs))
    }

    SubScreenScaffold(title = "Notifications", onBack = onBack) {
        if (Build.VERSION.SDK_INT >= 33) {
            SubCard {
                Text(
                    text = "Android notification permission",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Android 13+ requires explicit permission before this app can show any notification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(onClick = { permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text("Grant notification permission")
                }
                permissionMessage?.let {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        SubCard {
            NotifRow("Health summaries", "Periodic in-app summaries of your recorded data", prefs.healthSummaries) { v -> update { it.copy(healthSummaries = v) } }
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            NotifRow("Health reminders", "In-app nudges when data has not been synced recently", prefs.healthReminders) { v -> update { it.copy(healthReminders = v) } }
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            NotifRow("Goal reminders", "In-app reminders toward your saved goals", prefs.goalReminders) { v -> update { it.copy(goalReminders = v) } }
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            NotifRow("SOS status updates", "In-app status while an SOS session is active", prefs.sosStatus) { v -> update { it.copy(sosStatus = v) } }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "These preferences are stored on this device. Emergency SOS alerts are sent through your own messaging app and are not affected by these switches.",
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary
        )
    }
}

@Composable
private fun NotifRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
            Text(description, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ---------------------------------------------------------------------------
// F. PRIVACY & SECURITY
// ---------------------------------------------------------------------------
@Composable
fun PrivacySecurityScreen(viewModel: HealthMindViewModel, onBack: () -> Unit) {
    SubScreenScaffold(title = "Privacy & Security", onBack = onBack) {
        SubCard {
            PrivacyItem("Health data access",
                "Health records are read only after you grant Health Connect permissions. The app never invents readings; cards without data show an honest empty state.")
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            PrivacyItem("Health Connect permissions",
                "You can review or revoke Health Connect permissions anytime via the Connected Apps screen or Android Settings → Health Connect.")
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            PrivacyItem("Firebase-stored information",
                "Your profile and SOS session metadata are stored in the project's Firebase backend under your authenticated account ID.")
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            PrivacyItem("Emergency contacts",
                "Contacts you add are stored locally on this device under your account and are used only when you trigger an SOS.")
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            PrivacyItem("Location sharing",
                "SOS uses your device's real GPS position. If no tracking domain is configured, no public tracking link is generated — the alert SMS includes your raw coordinates instead.")
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            PrivacyItem("Data deletion",
                "Signing out clears locally cached session data. Records stored on the device can be removed by clearing the app's storage in Android Settings.")
            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(vertical = 8.dp))
            PrivacyItem("Privacy policy",
                "A published privacy policy URL is not configured for this build yet. This in-app disclosure reflects the current data handling.")
        }
    }
}

@Composable
private fun PrivacyItem(title: String, body: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
    }
}

// ---------------------------------------------------------------------------
// G. HELP & SUPPORT
// ---------------------------------------------------------------------------
@Composable
fun HelpSupportScreen(onBack: () -> Unit) {
    var openFaq by remember { mutableStateOf<Int?>(null) }

    val faqs = listOf(
        "Health Connect shows no data" to
                "Make sure Health Connect is installed, permissions are granted in Connected Apps, and another app (e.g. a fitness tracker) actually writes data into Health Connect. Then tap Sync Now. The dashboard only shows real records.",
        "Google Sign-In fails" to
                "Confirm you are signed into a Google account on the device. If setup changed, the app's SHA-1 fingerprint must be registered in the Firebase Console for this package.",
        "I did not receive the OTP" to
                "Check the phone number and signal. Firebase limits how often codes can be sent — wait for the countdown and tap Resend. Firebase test numbers can be used during development.",
        "SOS is not sending messages" to
                "SOS prepares a pre-filled SMS through your messaging app; you confirm the send. Ensure at least one emergency contact with a valid number exists. Live tracking links require a configured domain."
    )

    SubScreenScaffold(title = "Help & Support", onBack = onBack) {
        SubCard {
            Text("Frequently asked questions", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
            Spacer(modifier = Modifier.height(8.dp))
            faqs.forEachIndexed { index, (question, answer) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openFaq = if (openFaq == index) null else index }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(question, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary, modifier = Modifier.weight(1f))
                    Icon(
                        if (openFaq == index) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null, tint = TextTertiary
                    )
                }
                if (openFaq == index) {
                    Text(answer, style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (index < faqs.lastIndex) HorizontalDivider(color = WarmBorder)
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        SubCard {
            Text("Contact support", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "No support email or website is configured for this build yet. Configure one in the app settings to enable direct contact.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "App version: ${com.example.BuildConfig.VERSION_NAME} (build ${com.example.BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }
    }
}

// ---------------------------------------------------------------------------
// H. THEME SELECTOR
// ---------------------------------------------------------------------------
@Composable
fun ThemeSelectorScreen(viewModel: HealthMindViewModel, onBack: () -> Unit) {
    val current by viewModel.themeMode.collectAsState()

    val themes = listOf(
        AppThemeMode.PEACH to listOf(Color(0xFFFFF7F2), Color(0xFFE07A5F), Color(0xFFFBECE3)),
        AppThemeMode.LIGHT to listOf(Color(0xFFFAFAFA), Color(0xFFE07A5F), Color(0xFFF1F1F1)),
        AppThemeMode.CREAM to listOf(Color(0xFFFBF6EC), Color(0xFFC08A3E), Color(0xFFF5EDDC)),
        AppThemeMode.GREEN_NATURE to listOf(Color(0xFFF4FAF4), Color(0xFF3E8E5A), Color(0xFFE6F2E6)),
        AppThemeMode.ROSE to listOf(Color(0xFFFDF5F6), Color(0xFFC25B6A), Color(0xFFF8E9EB)),
        AppThemeMode.DARK to listOf(Color(0xFF1C1917), Color(0xFFE88B71), Color(0xFF292524)),
        AppThemeMode.AMOLED_DARK to listOf(Color(0xFF000000), Color(0xFFE88B71), Color(0xFF0A0A0A)),
        AppThemeMode.SYSTEM to listOf(Color(0xFFFAFAFA), Color(0xFF1C1917), Color(0xFFE07A5F))
    )

    SubScreenScaffold(title = "App Theme", onBack = onBack) {
        Text(
            text = "Themes apply instantly across the whole app and are remembered after restart.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(modifier = Modifier.height(14.dp))
        themes.forEach { (mode, swatches) ->
            val selected = current == mode
            Card(
                colors = CardDefaults.cardColors(containerColor = WarmSurface),
                shape = RoundedCornerShape(16.dp),
                border = CardDefaults.outlinedCardBorder().copy(
                    brush = Brush.linearGradient(
                        if (selected) listOf(PrimaryTerracotta, PrimaryTerracotta) else listOf(WarmBorder, WarmBorder)
                    )
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clickable { viewModel.setThemeMode(mode) }
                    .testTag("theme_${mode.name.lowercase()}")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row {
                        swatches.forEachIndexed { i, c ->
                            Box(
                                modifier = Modifier
                                    .size(if (i == 1) 30.dp else 24.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(1.dp, WarmBorder, CircleShape)
                            )
                            if (i < swatches.lastIndex) Spacer(modifier = Modifier.width(4.dp))
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = mode.displayName,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = PrimaryTerracotta)
                    }
                }
            }
        }
    }
}