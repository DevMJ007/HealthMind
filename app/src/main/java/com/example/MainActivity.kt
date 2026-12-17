package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.health.connect.client.PermissionController
import com.example.auth.AuthState
import com.example.domain.model.HealthMetricType
import com.example.sos.SosActivationState
import com.example.ui.HealthMindViewModel
import com.example.ui.components.*
import com.example.ui.screens.*
import com.example.ui.theme.*
import kotlinx.coroutines.delay

enum class AppScreen(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("Home", Icons.Default.Home, Icons.Outlined.Home),
    INSIGHTS("Insights", Icons.Default.BarChart, Icons.Outlined.BarChart),
    AI("AI Assistant", Icons.Default.AutoAwesome, Icons.Outlined.AutoAwesome),
    SOS("SOS", Icons.Default.Shield, Icons.Outlined.Shield),
    PROFILE("Profile", Icons.Default.Person, Icons.Outlined.Person)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appViewModel: HealthMindViewModel = viewModel()
            val themeMode by appViewModel.themeMode.collectAsState()
            HealthMindTheme(themeMode = themeMode) {
                HealthMindApp(viewModel = appViewModel)
            }
        }
    }
}

@Composable
fun HealthMindApp(
    viewModel: HealthMindViewModel
) {
    val uiState by viewModel.uiState.collectAsState()
    val authState by viewModel.authManager.authState.collectAsState()
    val healthConnectState by viewModel.healthConnectBridge.connectionState.collectAsState()
    val hasCompletedOnboarding by viewModel.healthConnectBridge.hasCompletedOnboardingFlow.collectAsState()
    val sosState by viewModel.sosManager.activationState.collectAsState()
    val countdownRemaining by viewModel.sosManager.countdownRemaining.collectAsState()
    val activeSession by viewModel.sosManager.currentSession.collectAsState()
    val sosAlertDeliveryStatus by viewModel.sosManager.alertDeliveryStatus.collectAsState()
    val context = LocalContext.current
    var isSplashShowing by remember { mutableStateOf(true) }
    var currentScreen by remember { mutableStateOf(AppScreen.HOME) }
    var activeCategoryDetail by remember { mutableStateOf<String?>(null) }
    var aiInitialPrompt by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        delay(750L)
        isSplashShowing = false
    }

    if (isSplashShowing) {
        SplashScreen()
        return
    }

    if (authState !is AuthState.Authenticated) {
        AuthScreen(viewModel = viewModel)
        return
    }

    if (!hasCompletedOnboarding) {
        HealthConnectOnboardingScreen(
            viewModel = viewModel,
            onComplete = {
                // Navigate to dashboard after onboarding is complete
                currentScreen = AppScreen.HOME
            }
        )
        return
    }

    val healthConnectPermissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) {
        viewModel.onHealthConnectPermissionsResult()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, authState) {
        if (authState !is AuthState.Authenticated) {
            return@DisposableEffect onDispose { }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.onAppForegrounded()
                Lifecycle.Event.ON_PAUSE -> viewModel.onAppBackgrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // This effect can be installed after Activity.onResume when auth/onboarding finishes.
        // Lifecycle observers do not replay the already-delivered ON_RESUME event.
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.onAppForegrounded()
        }
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel, context) {
        viewModel.sosManager.smsComposerRequests.collect { request ->
            val addressOptions = listOf(
                request.recipients.joinToString(";"),
                request.recipients.first()
            ).distinct()
            var openedRecipientCount = 0
            for (addresses in addressOptions) {
                val opened = runCatching {
                    val smsIntent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("smsto:$addresses")
                        putExtra("sms_body", request.message)
                        putExtra(Intent.EXTRA_TEXT, request.message)
                    }
                    context.startActivity(smsIntent)
                }.isSuccess
                if (opened) {
                    openedRecipientCount = if (addresses.contains(';')) request.recipients.size else 1
                    break
                }
            }

            if (openedRecipientCount == 0) {
                openedRecipientCount = runCatching {
                    val smsIntent = Intent(Intent.ACTION_VIEW).apply {
                        data = Uri.parse("sms:${request.recipients.first()}")
                        putExtra("sms_body", request.message)
                        putExtra(Intent.EXTRA_TEXT, request.message)
                    }
                    context.startActivity(smsIntent)
                    1
                }.getOrDefault(0)
            }

            if (openedRecipientCount == 0) {
                runCatching {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, request.message)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Send SOS alert"))
                }
            }
            viewModel.sosManager.onSmsComposerLaunchResult(request.id, openedRecipientCount)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    // Handle system back navigation smoothly
    BackHandler(enabled = activeCategoryDetail != null || currentScreen != AppScreen.HOME) {
        if (activeCategoryDetail != null) {
            activeCategoryDetail = null
        } else {
            currentScreen = AppScreen.HOME
        }
    }

    // Display snackbar notifications
    LaunchedEffect(uiState.notificationMessage) {
        uiState.notificationMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        snackbarHost = { HealthMindSnackbarHost(snackbarHostState) },
        bottomBar = { NavigationBar(
            containerColor = WarmSurface,
            tonalElevation = 4.dp,
            modifier = Modifier.testTag("main_navigation_bar")
        ) {
            AppScreen.values().forEach { screen ->
                val isSelected = currentScreen == screen
                NavigationBarItem(
                    selected = isSelected,
                    onClick = {
                        if (currentScreen != screen) {
                            activeCategoryDetail = null
                            currentScreen = screen
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = if (isSelected) screen.selectedIcon else screen.unselectedIcon,
                            contentDescription = screen.title
                        )
                    },
                    label = {
                        Text(
                            text = screen.title,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PrimaryTerracotta,
                        selectedTextColor = PrimaryTerracotta,
                        indicatorColor = PrimaryTerracotta.copy(alpha = 0.15f),
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary
                    ),
                    modifier = Modifier.testTag("nav_item_${screen.name.lowercase()}")
                )
            }
        }
        },
        contentWindowInsets = WindowInsets.safeDrawing,
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(WarmBackground)
        ) {
            if (activeCategoryDetail != null) {
                // Category Drilldown Screens matching the UI mockup
                when (activeCategoryDetail) {
                    "Activity" -> ActivityDetailScreen(
                        viewModel = viewModel,
                        onBack = { activeCategoryDetail = null }
                    )
                    "Sleep" -> SleepDetailScreen(
                        viewModel = viewModel,
                        onBack = { activeCategoryDetail = null }
                    )
                    "Heart" -> HeartHealthScreen(
                        viewModel = viewModel,
                        onBack = { activeCategoryDetail = null }
                    )
                    "MentalHealth" -> MentalHealthScreen(
                        viewModel = viewModel,
                        onBack = { activeCategoryDetail = null }
                    )
                    "Cycle" -> CycleTrackingScreen(
                        viewModel = viewModel,
                        onBack = { activeCategoryDetail = null }
                    )
                    "Nutrition", "Hydration", "Calories" -> NutritionHydrationScreen(
                        viewModel = viewModel,
                        onBack = { activeCategoryDetail = null },
                        initialTab = if (activeCategoryDetail == "Hydration") 1 else 0
                    )
                    "More" -> HealthScreen(
                        viewModel = viewModel,
                        onSosRequested = {
                            val userName = (authState as? AuthState.Authenticated)?.user?.displayName ?: "User"
                            val start = { viewModel.sosManager.startCountdown(uiState.contacts, userName) }
                            start()
                        }
                    )
                    else -> activeCategoryDetail = null
                }
            } else {
                when (currentScreen) {
                    AppScreen.HOME -> HomeScreen(
                        viewModel = viewModel,
                        onNavigateToCategory = { category ->
                            activeCategoryDetail = category
                        },
                        onNavigateToAiChat = { query ->
                            aiInitialPrompt = query
                            currentScreen = AppScreen.AI
                        },
                        onNavigateToInsights = { currentScreen = AppScreen.INSIGHTS },
                        onConnectHealthData = { viewModel.setHealthConnectSetupOpen(true) },
                        onSosRequested = { contacts, userName ->
                            val start = { viewModel.sosManager.startCountdown(contacts, userName) }
                            start()
                        }
                    )
                    AppScreen.INSIGHTS -> InsightsScreen(
                        viewModel = viewModel,
                        onSosRequested = {
                            val userName = (authState as? AuthState.Authenticated)?.user?.displayName ?: "User"
                            val start = { viewModel.sosManager.startCountdown(uiState.contacts, userName) }
                            start()
                        }
                    )
                    AppScreen.AI -> AiIntelligenceScreen(
                        viewModel = viewModel,
                        initialPrompt = aiInitialPrompt
                    )
                    AppScreen.SOS -> EmergencySosScreen(
                        viewModel = viewModel,
                        onBack = { currentScreen = AppScreen.HOME }
                    )
                    AppScreen.PROFILE -> ProfileScreen(
                        viewModel = viewModel,
                        onNavigateToSos = { currentScreen = AppScreen.SOS },
                        onConnectHealthData = { viewModel.setHealthConnectSetupOpen(true) }
                    )
                }
            }

            // Fullscreen Emergency SOS live map overlay if SOS is active
            if (sosState == SosActivationState.ACTIVE && activeSession != null) {
                ActiveSosLiveMapScreen(
                    session = activeSession!!,
                    alertDeliveryStatus = sosAlertDeliveryStatus,
                    onStopSosRequest = {
                        viewModel.setStopSosConfirmOpen(true)
                    },
                    onRetryAlert = { viewModel.sosManager.retrySosAlertInMessages() }
                )
            }

            // SOS Countdown Overlay (5, 4, 3, 2, 1)
            if (sosState == SosActivationState.COUNTDOWN) {
                SosCountdownOverlay(
                    secondsRemaining = countdownRemaining,
                    onCancel = { viewModel.sosManager.cancelCountdown() }
                )
            }
        }

        // Manual Data Entry Dialog
        ManualDataEntryDialog(
            isOpen = uiState.isManualEntryOpen,
            onDismiss = { viewModel.setManualEntryOpen(false) },
            onSave = { type, primary, secondary, note ->
                viewModel.addManualRecord(type, primary, secondary, note)
            }
        )

        // Document Upload & Lab Biomarker Extraction Dialog
        DocumentUploadDialog(
            isOpen = uiState.isDocumentUploadOpen,
            onDismiss = { viewModel.setDocumentUploadOpen(false) },
            isUploading = uiState.isDocumentUploading,
            uploadProgress = uiState.documentUploadProgress,
            uploadError = uiState.documentUploadError,
            reviewDraft = uiState.documentDraft,
            isSavingReview = uiState.isSavingDocumentReview,
            onUploadAndExtract = { uri, documentId, fileName, mimeType ->
                viewModel.uploadDocumentAndExtract(uri, documentId, fileName, mimeType)
            },
            onCancelUpload = { viewModel.cancelDocumentUpload() },
            onConfirmReview = { viewModel.confirmDocumentReview() }
        )

        // Health Connect Setup & Permission Authorization Dialog
        HealthConnectSetupDialog(
            isOpen = uiState.isHealthConnectSetupOpen,
            grantedCategories = uiState.syncState.grantedCategories,
            includeHealthHistory = uiState.includeHealthHistory,
            onToggleCategory = { viewModel.toggleHealthCategoryPermission(it) },
            onToggleHistory = { viewModel.toggleHealthHistoryPermission() },
            onConfirmConnect = {
                viewModel.setHealthConnectSetupOpen(false)
                viewModel.connectHealthData { missingPermissions ->
                    healthConnectPermissionLauncher.launch(missingPermissions)
                }
            },
            onDismiss = { viewModel.setHealthConnectSetupOpen(false) }
        )

        // Stop SOS Confirmation Dialog
        if (uiState.isStopSosConfirmOpen) {
            AlertDialog(
                onDismissRequest = { viewModel.setStopSosConfirmOpen(false) },
                title = { Text("Confirm Emergency Stop") },
                text = { Text("Are you sure you want to stop the active SOS emergency broadcast and location sharing?") },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.setStopSosConfirmOpen(false)
                            viewModel.sosManager.stopSos()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Stop SOS Now")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.setStopSosConfirmOpen(false) }) {
                        Text("Continue Broadcast")
                    }
                }
            )
        }
    }
}

@Composable
fun SplashScreen() {
    Box(
        modifier = Modifier.fillMaxSize().background(WarmBackground),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(96.dp).clip(androidx.compose.foundation.shape.CircleShape).background(SecondaryPeach),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Spa,
                    contentDescription = "HealthMind Emblem",
                    tint = PrimaryTerracotta,
                    modifier = Modifier.size(54.dp)
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "HealthMind AI",
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp
                ),
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Your Health Our Care",
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 16.sp
                ),
                color = TextSecondary
            )
        }
    }
}
