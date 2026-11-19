package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ChatMessage
import com.example.ai.HealthIntelligenceEngine
import com.example.ai.MessageSender
import com.example.auth.AuthManager
import com.example.auth.AuthState
import com.example.auth.UserProfile
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.HealthDocumentEntity
import com.example.data.repository.HealthConnectSyncStatus
import com.example.data.repository.HealthRepository
import com.example.data.repository.SyncEngineState
import com.example.data.settings.HealthGoals
import com.example.data.settings.NotificationPrefs
import com.example.data.settings.SettingsRepository
import com.example.domain.model.*
import com.example.healthconnect.HealthConnectBridge
import com.example.healthconnect.HealthConnectConnectionState
import com.example.healthconnect.HealthSyncOutcome
import com.example.healthconnect.StepCounterSensorBridge
import com.example.sos.SosActivationState
import com.example.sos.SosManager
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

data class HealthDimension(
    val title: String,
    val status: MetricStatus,
    val description: String
)

data class UiState(
    val isLoading: Boolean = false,
    val records: List<HealthRecord> = emptyList(),
    val baselines: Map<HealthMetricType, PersonalBaseline> = emptyMap(),
    val whatChanged: List<MetricTrend> = emptyList(),
    val dimensions: List<HealthDimension> = emptyList(),
    val syncState: SyncEngineState = SyncEngineState(),
    val contacts: List<EmergencyContact> = emptyList(),
    val documents: List<UploadedDocument> = emptyList(),
    val chatMessages: List<ChatMessage> = emptyList(),
    val isChatLoading: Boolean = false,
    val generatedReport: HealthReport? = null,
    val selectedMetricForDetail: HealthMetricType? = null,
    val isManualEntryOpen: Boolean = false,
    val isDocumentUploadOpen: Boolean = false,
    val isHealthConnectSetupOpen: Boolean = false,
    val isStopSosConfirmOpen: Boolean = false,
    val notificationMessage: String? = null
)

class HealthMindViewModel(application: Application) : AndroidViewModel(application) {

    val repository = HealthRepository(application)
    val authManager = AuthManager(application)
    val healthConnectBridge = HealthConnectBridge(application)
    val sosManager = SosManager(application, repository, viewModelScope)
    private val aiEngine = HealthIntelligenceEngine()
    val settingsRepository = SettingsRepository(application)
    // Step tracking bridge - native sensor fallback
    private val stepCounterBridge = StepCounterSensorBridge(application)

    // ---- Global preferences (persisted in DataStore) ----
    val themeMode: StateFlow<AppThemeMode> = settingsRepository.themeMode
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, AppThemeMode.PEACH)

    val units: StateFlow<String> = settingsRepository.units
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, "metric")

    val autoSync: StateFlow<Boolean> = settingsRepository.autoSync
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, true)

    val goals: StateFlow<HealthGoals> = settingsRepository.goals
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, HealthGoals())

    val notificationPrefs: StateFlow<NotificationPrefs> = settingsRepository.notificationPrefs
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, NotificationPrefs())

    val sensorStepCount: StateFlow<Long> = stepCounterBridge.dailyStepsFlow
    val stepDataSource: StateFlow<StepCounterSensorBridge.StepDataSource> = stepCounterBridge.activeSource
    val stepLastUpdateTime: StateFlow<Long> = stepCounterBridge.lastUpdateTime
    val stepTrackingAvailable: StateFlow<Boolean> = stepCounterBridge.trackingAvailable

    private val _dailyStepTotal = MutableStateFlow(0L)
    val dailyStepTotal: StateFlow<Long> = _dailyStepTotal.asStateFlow()

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setUnits(units: String) {
        viewModelScope.launch { settingsRepository.setUnits(units) }
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoSync(enabled) }
    }

    fun saveGoals(goals: HealthGoals) {
        viewModelScope.launch { settingsRepository.setGoals(goals) }
    }

    fun saveNotificationPrefs(prefs: NotificationPrefs) {
        viewModelScope.launch { settingsRepository.setNotificationPrefs(prefs) }
    }

    /** Runs a Health Connect sync on app start if auto-sync is enabled. */
    fun maybeAutoSyncOnLaunch() {
        viewModelScope.launch {
            if (autoSync.value) {
                syncHealthConnectNow(showNotifications = false)
            }
        }
    }

    fun onAppForegrounded() {
        stepCounterBridge.startTracking()
        viewModelScope.launch {
            refreshDailyStepTotal()
            if (autoSync.value) {
                syncHealthConnectNow(showNotifications = false)
            }
        }
    }

    fun onAppBackgrounded() {
        stepCounterBridge.stopTracking()
    }

    /**
     * Authoritative daily steps: Health Connect totals when present; otherwise device sensor.
     * Never sums both sources.
     */
    suspend fun refreshDailyStepTotal() {
        val hcToday = repository.getTodayStepsTotalFromRecords()
        if (hcToday > 0) {
            stepCounterBridge.publishAuthoritativeDailySteps(
                hcToday,
                StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT
            )
            _dailyStepTotal.value = hcToday
            return
        }
        val liveHc = healthConnectBridge.fetchTodayStepsFromHealthConnect()
        if (liveHc > 0) {
            stepCounterBridge.publishAuthoritativeDailySteps(
                liveHc,
                StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT
            )
            _dailyStepTotal.value = liveHc
            return
        }
        stepCounterBridge.clearAuthoritativeOverride()
        _dailyStepTotal.value = stepCounterBridge.currentDailySteps()
    }

    // ---- Phone authentication pass-throughs ----
    fun startPhoneVerification(activity: android.app.Activity, phoneNumberE164: String) {
        authManager.startPhoneVerification(activity, phoneNumberE164)
    }

    fun resendPhoneVerification(activity: android.app.Activity) {
        authManager.resendPhoneVerification(activity)
    }

    fun verifyPhoneOtp(code: String) {
        authManager.verifyPhoneOtp(code)
    }

    fun resetPhoneAuthState() {
        authManager.resetPhoneAuthState()
    }

    // ---- Profile editing ----
    fun updateDisplayName(name: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = authManager.updateDisplayName(name)
            onResult(
                result.isSuccess,
                result.getOrNull()?.displayName ?: result.exceptionOrNull()?.message ?: "Could not update name."
            )
        }
    }

    fun updateEmergencyContact(id: String, name: String, phone: String, relationship: String, isPrimary: Boolean) {
        viewModelScope.launch {
            repository.deleteContact(id)
            repository.addContact(
                EmergencyContact(
                    id = id,
                    name = name.trim(),
                    phone = phone.trim(),
                    relationship = relationship.trim(),
                    isPrimary = isPrimary
                )
            )
        }
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.initializeSeedDataIfNeeded()
            loadAllData()
            _uiState.update { it.copy(isLoading = false) }
        }

        // Observe contacts
        viewModelScope.launch {
            repository.contactsFlow.collect { list ->
                _uiState.update { it.copy(contacts = list) }
            }
        }

        // Observe documents
        viewModelScope.launch {
            repository.documentsFlow.collect { list ->
                _uiState.update { it.copy(documents = list) }
            }
        }

        // Observe records
        viewModelScope.launch {
            repository.recordsFlow.collect { list ->
                _uiState.update { it.copy(records = list) }
                recalculateBaselinesAndTrends()
            }
        }

        viewModelScope.launch {
            stepCounterBridge.startTracking()
            refreshDailyStepTotal()
        }

        viewModelScope.launch {
            stepCounterBridge.dailyStepsFlow.collect { steps ->
                if (stepCounterBridge.activeSource.value != StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT) {
                    _dailyStepTotal.value = steps
                }
            }
        }

        viewModelScope.launch {
            repository.recordsFlow.collect {
                refreshDailyStepTotal()
            }
        }

        initChatMessages()
    }

    private fun initChatMessages() {
        val welcomeMsg = ChatMessage(
            sender = MessageSender.AI_ASSISTANT,
            text = "Hello! I am HealthMind AI. When you connect Google Health Connect or record your daily biometrics, I analyze your personal baselines and provide evidence-grounded health intelligence. How can I assist you with your health questions today?",
            sources = emptyList(),
            shapAttributions = emptyList()
        )
        _uiState.update { it.copy(chatMessages = listOf(welcomeMsg)) }
    }

    private suspend fun loadAllData() {
        recalculateBaselinesAndTrends()
    }

    private suspend fun recalculateBaselinesAndTrends() {
        val baselinesMap = mutableMapOf<HealthMetricType, PersonalBaseline>()
        HealthMetricType.values().forEach { type ->
            baselinesMap[type] = repository.calculatePersonalBaseline(type)
        }

        val trends = repository.getWhatChangedMetrics()

        val dimensions = listOf(
            HealthDimension("Activity", baselinesMap[HealthMetricType.STEPS]?.status ?: MetricStatus.INSUFFICIENT_DATA, "Step volume & active calories"),
            HealthDimension("Sleep", baselinesMap[HealthMetricType.SLEEP]?.status ?: MetricStatus.INSUFFICIENT_DATA, "Rest duration and nocturnal consistency"),
            HealthDimension("Vitals", baselinesMap[HealthMetricType.HEART_RATE]?.status ?: MetricStatus.INSUFFICIENT_DATA, "Resting heart rate, blood pressure, and SpO2"),
            HealthDimension("Body Metrics", baselinesMap[HealthMetricType.WEIGHT]?.status ?: MetricStatus.INSUFFICIENT_DATA, "Weight trajectory and body measurements"),
            HealthDimension("Data Consistency", if (healthConnectBridge.connectionState.value == HealthConnectConnectionState.CONNECTED) MetricStatus.STABLE else MetricStatus.INSUFFICIENT_DATA, "Synchronization status")
        )

        _uiState.update {
            it.copy(
                baselines = baselinesMap,
                whatChanged = trends,
                dimensions = dimensions
            )
        }
    }

    fun signInWithGoogle(activity: android.app.Activity) {
        viewModelScope.launch {
            val result = authManager.signInWithGoogle(activity)
            if (result.isSuccess) {
                val profile = result.getOrNull()
                _uiState.update {
                    it.copy(notificationMessage = "Signed in as ${profile?.displayName ?: "your account"}")
                }
                // Complete onboarding automatically after successful Google Sign-In
                // This allows the user to bypass the manual onboarding flow
                healthConnectBridge.completeOnboarding()
                
                // Navigate to dashboard after successful Google Sign-In
                // This bypasses the manual onboarding flow for convenience
                currentScreen = AppScreen.HOME
            } else {
                _uiState.update {
                    it.copy(notificationMessage = result.exceptionOrNull()?.message ?: "Sign in failed")
                }
            }
        }
    }

    fun signInWithEmail(email: String, name: String, password: String) {
        viewModelScope.launch {
            val result = authManager.signInWithEmailPassword(email, password)
            if (result.isSuccess) {
                val profile = result.getOrNull()
                _uiState.update { it.copy(notificationMessage = "Welcome, ${profile?.displayName}!") }
                // Complete onboarding automatically after successful Email Sign-In
                healthConnectBridge.completeOnboarding()
                
                // Navigate to dashboard after successful Email Sign-In
                // This bypasses the manual onboarding flow for convenience
                currentScreen = AppScreen.HOME
            }
        }
    }

    fun signOut() {
        authManager.signOut()
        _uiState.update { it.copy(notificationMessage = "Signed out successfully.") }
    }

    fun syncHealthConnectNow(showNotifications: Boolean = true) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    syncState = it.syncState.copy(
                        status = HealthConnectSyncStatus.SYNCING,
                        message = "Checking health-data access…"
                    )
                )
            }

            val result = healthConnectBridge.synchronizeHealthRecords()
            if (result.records.isNotEmpty()) {
                repository.addRecords(result.records)
            }
            healthConnectBridge.recordSyncCompleted(result.records.size)
            refreshDailyStepTotal()

            val granted = healthConnectBridge.grantedPermissions.value
            val syncStatus = when (result.outcome) {
                HealthSyncOutcome.SUCCESS -> HealthConnectSyncStatus.CONNECTED
                HealthSyncOutcome.NO_RECORDS -> HealthConnectSyncStatus.CONNECTED
                HealthSyncOutcome.PERMISSION_REQUIRED -> HealthConnectSyncStatus.PERMISSION_REQUIRED
                HealthSyncOutcome.UNAVAILABLE -> HealthConnectSyncStatus.UNAVAILABLE
                HealthSyncOutcome.FAILED -> HealthConnectSyncStatus.SYNC_ERROR
                HealthSyncOutcome.SYNCING, HealthSyncOutcome.CHECKING -> HealthConnectSyncStatus.SYNCING
            }

            val displayMessage = when (result.outcome) {
                HealthSyncOutcome.SUCCESS -> {
                    val timeStr = result.lastSuccessfulSyncTime?.let {
                        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it))
                    } ?: "just now"
                    "Synced successfully at $timeStr"
                }
                HealthSyncOutcome.NO_RECORDS -> "No records available yet"
                HealthSyncOutcome.PERMISSION_REQUIRED -> "Permission required for Health Connect"
                HealthSyncOutcome.UNAVAILABLE -> result.message
                HealthSyncOutcome.FAILED -> "Sync failed — tap Sync Now to retry"
                else -> result.message
            }

            _uiState.update {
                it.copy(
                    syncState = it.syncState.copy(
                        status = syncStatus,
                        lastSyncTime = result.lastSuccessfulSyncTime ?: it.syncState.lastSyncTime,
                        newRecordsCount = result.records.size,
                        grantedCategories = granted,
                        message = displayMessage
                    ),
                    notificationMessage = if (showNotifications) {
                        when (result.outcome) {
                            HealthSyncOutcome.SUCCESS ->
                                "Imported ${result.records.size} record(s) from Health Connect."
                            HealthSyncOutcome.NO_RECORDS -> result.message
                            HealthSyncOutcome.PERMISSION_REQUIRED -> result.message
                            HealthSyncOutcome.UNAVAILABLE -> result.message
                            HealthSyncOutcome.FAILED -> result.message
                            else -> null
                        }
                    } else {
                        it.notificationMessage
                    }
                )
            }
        }
    }

    fun toggleHealthCategoryPermission(type: HealthMetricType) {
        val current = _uiState.value.syncState.grantedCategories
        val updated = if (current.contains(type)) current - type else current + type
        _uiState.update {
            it.copy(syncState = it.syncState.copy(grantedCategories = updated))
        }
    }

    // Manual Data Entry
    fun addManualRecord(
        type: HealthMetricType,
        value: Double,
        secondaryValue: Double? = null,
        note: String? = null
    ) {
        viewModelScope.launch {
            repository.addRecord(
                HealthRecord(
                    id = UUID.randomUUID().toString(),
                    type = type,
                    value = value,
                    secondaryValue = secondaryValue,
                    unit = type.unit,
                    timestamp = System.currentTimeMillis(),
                    source = DataSource.MANUAL_ENTRY,
                    note = note
                )
            )
            _uiState.update {
                it.copy(
                    isManualEntryOpen = false,
                    notificationMessage = "Saved manual ${type.displayName} entry."
                )
            }
        }
    }

    // AI Chat
    fun sendChatMessage(query: String) {
        if (query.isBlank()) return
        val userMsg = ChatMessage(sender = MessageSender.USER, text = query)
        val currentList = _uiState.value.chatMessages + userMsg
        _uiState.update { it.copy(chatMessages = currentList, isChatLoading = true) }

        viewModelScope.launch {
            val baselinesList = _uiState.value.baselines.values.toList()
            val recent = _uiState.value.records.take(20)

            // If user has zero records and asks about personal data:
            if (recent.isEmpty() && (query.contains("my ", ignoreCase = true) || query.contains("trend", ignoreCase = true))) {
                val noDataMsg = ChatMessage(
                    sender = MessageSender.AI_ASSISTANT,
                    text = "I don't have enough recorded health information to provide a personalized trend analysis yet. Connect Google Health Connect or log your biometrics manually to begin receiving personal health insights.",
                    sources = emptyList()
                )
                _uiState.update {
                    it.copy(
                        chatMessages = it.chatMessages + noDataMsg,
                        isChatLoading = false
                    )
                }
                return@launch
            }

            val aiMsg = aiEngine.answerHealthQuery(query, baselinesList, recent)
            _uiState.update {
                it.copy(
                    chatMessages = it.chatMessages + aiMsg,
                    isChatLoading = false
                )
            }
        }
    }

    // Generate Health Report
    fun generateReport(type: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            delay(600L)

            val records = _uiState.value.records
            if (records.size < 3) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        notificationMessage = "Insufficient data for a reliable $type report. Please connect Health Connect or record your daily biometrics."
                    )
                }
                return@launch
            }

            val baselinesList = _uiState.value.baselines.values.toList()
            val trends = _uiState.value.whatChanged
            val report = aiEngine.generateHealthReport(type, baselinesList, trends)
            _uiState.update {
                it.copy(
                    generatedReport = report,
                    isLoading = false,
                    notificationMessage = "Generated $type Health Intelligence Report."
                )
            }
        }
    }

    // Document Upload & Biomarker Extraction
    fun uploadDocumentAndExtract(fileName: String, fileType: String, content: String) {
        viewModelScope.launch {
            val (extractedRecords, summary) = aiEngine.parseDocumentContent(fileName, content)

            repository.addDocument(
                HealthDocumentEntity(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    fileType = fileType,
                    uploadTimestamp = System.currentTimeMillis(),
                    extractedCount = extractedRecords.size,
                    rawContent = content
                )
            )

            extractedRecords.forEach { record ->
                repository.addRecord(record)
            }

            _uiState.update {
                it.copy(
                    isDocumentUploadOpen = false,
                    notificationMessage = summary
                )
            }
        }
    }

    // Emergency Contacts
    fun addEmergencyContact(name: String, phone: String, relationship: String, isPrimary: Boolean) {
        viewModelScope.launch {
            repository.addContact(
                EmergencyContact(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    phone = phone,
                    relationship = relationship,
                    isPrimary = isPrimary
                )
            )
            _uiState.update { it.copy(notificationMessage = "Added emergency contact $name.") }
        }
    }

    fun deleteEmergencyContact(id: String) {
        viewModelScope.launch {
            repository.deleteContact(id)
            _uiState.update { it.copy(notificationMessage = "Removed emergency contact.") }
        }
    }

    fun selectMetricDetail(type: HealthMetricType?) {
        _uiState.update { it.copy(selectedMetricForDetail = type) }
    }

    fun setManualEntryOpen(open: Boolean) {
        _uiState.update { it.copy(isManualEntryOpen = open) }
    }

    fun setDocumentUploadOpen(open: Boolean) {
        _uiState.update { it.copy(isDocumentUploadOpen = open) }
    }

    fun setHealthConnectSetupOpen(open: Boolean) {
        _uiState.update { it.copy(isHealthConnectSetupOpen = open) }
    }

    fun setStopSosConfirmOpen(open: Boolean) {
        _uiState.update { it.copy(isStopSosConfirmOpen = open) }
    }

    fun dismissNotification() {
        _uiState.update { it.copy(notificationMessage = null) }
    }
}
