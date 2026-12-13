package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.auth.AuthState
import com.example.healthconnect.HealthConnectConnectionState
import com.example.ui.HealthMindViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ProfileSubScreen {
    NONE, PERSONAL_INFO, CONNECTED_APPS, HEALTH_GOALS, EMERGENCY_CONTACTS,
    NOTIFICATIONS, PRIVACY_SECURITY, HELP_SUPPORT, APP_CHECK_DEBUG
}

@Composable
fun ProfileScreen(
    viewModel: HealthMindViewModel,
    onNavigateToSos: () -> Unit,
    onConnectHealthData: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val authState by viewModel.authManager.authState.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val hcState by viewModel.healthConnectBridge.connectionState.collectAsState()
    val user = (authState as? AuthState.Authenticated)?.user
    val displayName = user?.displayName?.ifEmpty { "Health User" } ?: "Health User"
    val email = user?.email ?: ""
    val initial = displayName.take(1).uppercase()

    var subScreen by remember { mutableStateOf(ProfileSubScreen.NONE) }
    var showSettings by remember { mutableStateOf(false) }

    when {
        subScreen == ProfileSubScreen.PERSONAL_INFO -> PersonalInfoScreen(viewModel) { subScreen = ProfileSubScreen.NONE }
        subScreen == ProfileSubScreen.CONNECTED_APPS -> ConnectedAppsScreen(viewModel) { subScreen = ProfileSubScreen.NONE }
        subScreen == ProfileSubScreen.HEALTH_GOALS -> HealthGoalsScreen(viewModel) { subScreen = ProfileSubScreen.NONE }
        subScreen == ProfileSubScreen.EMERGENCY_CONTACTS -> EmergencyContactsScreen(viewModel) { subScreen = ProfileSubScreen.NONE }
        subScreen == ProfileSubScreen.NOTIFICATIONS -> NotificationsScreen(viewModel) { subScreen = ProfileSubScreen.NONE }
        subScreen == ProfileSubScreen.PRIVACY_SECURITY -> PrivacySecurityScreen(viewModel) { subScreen = ProfileSubScreen.NONE }
        subScreen == ProfileSubScreen.HELP_SUPPORT -> HelpSupportScreen { subScreen = ProfileSubScreen.NONE }
        subScreen == ProfileSubScreen.APP_CHECK_DEBUG -> AppCheckDebugTokenScreen { subScreen = ProfileSubScreen.NONE }
        showSettings -> SettingsSubScreen(viewModel, onBack = { showSettings = false })
        else -> ProfileMainContent(
            viewModel = viewModel,
            displayName = displayName,
            email = email,
            initial = initial,
            user = user,
            hcState = hcState,
            lastSyncTime = uiState.syncState.lastSyncTime,
            contactCount = uiState.contacts.size,
            onOpen = { subScreen = it },
            onOpenSettings = { showSettings = true },
            onOpenEmergencyContacts = { subScreen = ProfileSubScreen.EMERGENCY_CONTACTS }
        )
    }
}

@Composable
private fun ProfileMainContent(
    viewModel: HealthMindViewModel,
    displayName: String,
    email: String,
    initial: String,
    user: com.example.auth.UserProfile?,
    hcState: HealthConnectConnectionState,
    lastSyncTime: Long?,
    contactCount: Int,
    onOpen: (ProfileSubScreen) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenEmergencyContacts: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Profile",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextPrimary)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(22.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(78.dp)
                                .clip(CircleShape)
                                .background(PrimaryLight.copy(alpha = 0.35f))
                                .border(2.dp, PrimaryTerracotta, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = initial,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = PrimaryTerracotta
                                )
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
                            color = TextPrimary
                        )
                        if (email.isNotBlank()) {
                            Text(text = email, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Text(
                            text = "Signed in with ${user?.provider ?: "account"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(22.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        ProfileMenuItem(
                            icon = Icons.Default.PersonOutline,
                            title = "Personal Information",
                            subtitle = "View and edit your profile",
                            onClick = { onOpen(ProfileSubScreen.PERSONAL_INFO) }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        ProfileMenuItem(
                            icon = Icons.Default.Sync,
                            title = "Connected Apps",
                            subtitle = if (hcState == HealthConnectConnectionState.CONNECTED) "Health Connect connected" else "Health Connect not connected",
                            onClick = { onOpen(ProfileSubScreen.CONNECTED_APPS) }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        ProfileMenuItem(
                            icon = Icons.Default.TrackChanges,
                            title = "Health Goals",
                            subtitle = "Steps, sleep and hydration targets",
                            onClick = { onOpen(ProfileSubScreen.HEALTH_GOALS) }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        ProfileMenuItem(
                            icon = Icons.Default.ContactPhone,
                            title = "Emergency Contacts",
                            subtitle = if (contactCount > 0) "$contactCount saved" else "None added yet",
                            onClick = onOpenEmergencyContacts
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        ProfileMenuItem(
                            icon = Icons.Default.NotificationsNone,
                            title = "Notifications",
                            subtitle = "Manage alerts and reminders",
                            onClick = { onOpen(ProfileSubScreen.NOTIFICATIONS) }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        ProfileMenuItem(
                            icon = Icons.Default.Shield,
                            title = "Privacy & Security",
                            onClick = { onOpen(ProfileSubScreen.PRIVACY_SECURITY) }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))
                        ProfileMenuItem(
                            icon = Icons.AutoMirrored.Filled.HelpOutline,
                            title = "Help & Support",
                            onClick = { onOpen(ProfileSubScreen.HELP_SUPPORT) }
                        )
                        if (BuildConfig.DEBUG) {
                            HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))
                            ProfileMenuItem(
                                icon = Icons.Default.Key,
                                title = "App Check debug token",
                                subtitle = "Copy the token for Firebase Console",
                                onClick = { onOpen(ProfileSubScreen.APP_CHECK_DEBUG) }
                            )
                        }
                    }
                }
            }

            item {
                if (lastSyncTime != null) {
                    Text(
                        text = "Last Health Connect sync: " +
                                SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(lastSyncTime)),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsSubScreen(
    viewModel: HealthMindViewModel,
    onBack: () -> Unit
) {
    val themeMode by viewModel.themeMode.collectAsState()
    val units by viewModel.units.collectAsState()
    val autoSync by viewModel.autoSync.collectAsState()
    var showThemeSelector by remember { mutableStateOf(false) }
    var showUnitsDialog by remember { mutableStateOf(false) }

    if (showThemeSelector) {
        ThemeSelectorScreen(viewModel) { showThemeSelector = false }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
    ) {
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
                text = "Settings",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = WarmSurface),
                    shape = RoundedCornerShape(22.dp),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.linearGradient(listOf(WarmBorder, WarmBorder))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        // A. APP THEME — functional
                        SettingsRow(
                            icon = Icons.Default.Palette,
                            title = "App Theme",
                            value = themeMode.displayName,
                            onClick = { showThemeSelector = true }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))

                        // B. LANGUAGE — English only, honestly labeled
                        SettingsRow(
                            icon = Icons.Default.Language,
                            title = "Language",
                            value = "English",
                            subtitle = "Additional languages are not supported in this build",
                            onClick = { }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))

                        // C. UNITS — functional metric/imperial
                        SettingsRow(
                            icon = Icons.Default.Straighten,
                            title = "Units",
                            value = if (units == "metric") "Metric (kg, mL)" else "Imperial (lb, fl oz)",
                            onClick = { showUnitsDialog = true }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))

                        // D. AUTO-SYNC — persisted preference
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Sync, contentDescription = null, tint = PrimaryTerracotta, modifier = Modifier.size(22.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Data Sync", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
                                    Text(
                                        "Sync Health Connect when the app opens",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            Switch(
                                checked = autoSync,
                                onCheckedChange = { viewModel.setAutoSync(it) }
                            )
                        }
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))

                        // E. ABOUT — real version
                        SettingsRow(
                            icon = Icons.Default.Info,
                            title = "About",
                            value = "Version ${com.example.BuildConfig.VERSION_NAME}",
                            onClick = { }
                        )
                        HorizontalDivider(color = WarmBorder, modifier = Modifier.padding(horizontal = 16.dp))

                        // F. LOGOUT — real sign-out
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.signOut() }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .testTag("logout_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = HealthDanger, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Logout", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = HealthDanger)
                        }
                    }
                }
            }
        }
    }

    if (showUnitsDialog) {
        AlertDialog(
            onDismissRequest = { showUnitsDialog = false },
            title = { Text("Measurement units") },
            text = {
                Column {
                    Text(
                        "Metric shows weight in kilograms and hydration in millilitres. Imperial shows pounds and fluid ounces. Raw records are never altered.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    listOf("metric" to "Metric (kg, mL)", "imperial" to "Imperial (lb, fl oz)").forEach { (id, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setUnits(id)
                                    showUnitsDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = units == id, onClick = null)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showUnitsDialog = false }) { Text("Done") }
            }
        )
    }
}

@Composable
fun ProfileMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(imageVector = icon, contentDescription = title, tint = PrimaryTerracotta, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
                if (subtitle != null) {
                    Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
        }
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(16.dp))
    }
}

@Composable
fun SettingsRow(
    icon: ImageVector,
    title: String,
    value: String,
    subtitle: String? = null,
    onClick: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(imageVector = icon, contentDescription = title, tint = PrimaryTerracotta, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = TextPrimary)
                if (subtitle != null) {
                    Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = value, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Spacer(modifier = Modifier.width(6.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(14.dp))
        }
    }
}
