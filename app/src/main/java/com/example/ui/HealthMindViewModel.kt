package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ChatMessage
import com.example.ai.ChatSessionSummary
import com.example.ai.DocumentExtractionResult
import com.example.ai.ExtractedBiomarker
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
import com.example.firebase.FirestoreSyncManager
import com.example.domain.model.*
import com.example.healthconnect.HealthConnectBridge
import com.example.healthconnect.HealthConnectAvailability
import com.example.healthconnect.HealthConnectConnectionState
import com.example.healthconnect.HealthSyncOutcome
import com.example.healthconnect.StepCounterSensorBridge
import com.example.sos.SosActivationState
import com.example.sos.SosManager
import com.example.ui.theme.AppThemeMode
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.*
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

data class HealthDimension(
    val title: String,
    val status: MetricStatus,
    val description: String
)

data class DocumentReviewDraft(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val storagePath: String,
    val analysis: DocumentExtractionResult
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
    val isDocumentUploading: Boolean = false,
    val documentUploadProgress: Float = 0f,
    val documentUploadError: String? = null,
    val documentDraft: DocumentReviewDraft? = null,
    val isSavingDocumentReview: Boolean = false,
    val chatMessages: List<ChatMessage> = emptyList(),
    val chatSessions: List<ChatSessionSummary> = emptyList(),
    val activeChatSessionId: String = "",
    val isChatLoading: Boolean = false,
    val generatedReport: HealthReport? = null,
    val selectedMetricForDetail: HealthMetricType? = null,
    val isManualEntryOpen: Boolean = false,
    val isDocumentUploadOpen: Boolean = false,
    val isHealthConnectSetupOpen: Boolean = false,
    val includeHealthHistory: Boolean = false,
    val isStopSosConfirmOpen: Boolean = false,
    val notificationMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class HealthMindViewModel(application: Application) : AndroidViewModel(application) {

    val repository = HealthRepository(application)
    val authManager = AuthManager(application)
    val healthConnectBridge = HealthConnectBridge(application)
    val sosManager = SosManager(application, repository, viewModelScope)
    private val aiEngine = HealthIntelligenceEngine()
    val settingsRepository = SettingsRepository(application)
    private val firestoreSyncManager = FirestoreSyncManager(application)
    private val activeUserId = MutableStateFlow(
        application.getSharedPreferences("healthmind_auth_prefs", android.content.Context.MODE_PRIVATE)
            .getString("user_uid", "") ?: ""
    )
    // Step tracking bridge - native sensor fallback
    private val stepCounterBridge = StepCounterSensorBridge(application)
    private val healthSyncMutex = Mutex()
    @Volatile private var activeDocumentUpload: Job? = null
    private var activeChatSessionId = UUID.randomUUID().toString()
    private var loadedChatUserId: String? = null

    // ---- Global preferences (persisted in DataStore) ----
    val themeMode: StateFlow<AppThemeMode> = settingsRepository.themeMode
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, AppThemeMode.PEACH)

    val units: StateFlow<String> = settingsRepository.units
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, "metric")

    val autoSync: StateFlow<Boolean> = settingsRepository.autoSync
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, true)

    val goals: StateFlow<HealthGoals> = activeUserId
        .flatMapLatest { settingsRepository.goalsForUser(it) }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, HealthGoals())

    val notificationPrefs: StateFlow<NotificationPrefs> = settingsRepository.notificationPrefs
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, NotificationPrefs())

    val sensorStepCount: StateFlow<Long> = stepCounterBridge.dailyStepsFlow
    val stepDataSource: StateFlow<StepCounterSensorBridge.StepDataSource> = stepCounterBridge.activeSource
    val stepLastUpdateTime: StateFlow<Long> = stepCounterBridge.lastUpdateTime
    val stepTrackingAvailable: StateFlow<Boolean> = stepCounterBridge.trackingAvailable

    private val _dailyStepTotal = MutableStateFlow(0L)
    val dailyStepTotal: StateFlow<Long> = _dailyStepTotal.asStateFlow()

    private val _hourlyStepTotals = MutableStateFlow<List<Long>>(emptyList())
    val hourlyStepTotals: StateFlow<List<Long>> = _hourlyStepTotals.asStateFlow()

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
        viewModelScope.launch {
            val uid = activeUserId.value
            settingsRepository.setGoals(uid, goals)
            if (uid.isNotBlank()) {
                runCatching { firestoreSyncManager.saveHealthGoals(uid, goals) }
                    .onFailure { error ->
                        _uiState.update {
                            it.copy(notificationMessage = "Goal saved on this device. Cloud sync failed: ${error.message ?: "try again later"}")
                        }
                    }
            }
        }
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
        val liveHc = healthConnectBridge.fetchTodayStepsFromHealthConnect()
        if (liveHc > 0) {
            stepCounterBridge.publishAuthoritativeDailySteps(
                liveHc,
                StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT
            )
            _dailyStepTotal.value = liveHc
            return
        }
        val cachedHc = repository.getTodayStepsTotalFromRecords()
        if (cachedHc > 0) {
            stepCounterBridge.publishAuthoritativeDailySteps(
                cachedHc,
                StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT
            )
            _dailyStepTotal.value = cachedHc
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
            authManager.authState.collectLatest { authState ->
                val uid = (authState as? AuthState.Authenticated)?.user?.uid.orEmpty()
                activeUserId.value = uid
                repository.setActiveUser(uid)
                restoreChatHistoryForUser(uid)
                if (uid.isNotBlank()) {
                    runCatching {
                        val remoteGoals = firestoreSyncManager.loadHealthGoals(uid)
                        if (remoteGoals != null) {
                            settingsRepository.setGoals(uid, remoteGoals)
                        } else {
                            firestoreSyncManager.saveHealthGoals(uid, settingsRepository.goalsForUser(uid).first())
                        }
                    }.onFailure { error ->
                        _uiState.update {
                            it.copy(notificationMessage = "Using this device's saved goals. Cloud goal sync failed: ${error.message ?: "try again later"}")
                        }
                    }
                }
            }
        }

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
        activeChatSessionId = UUID.randomUUID().toString()
        _uiState.update {
            it.copy(chatMessages = listOf(welcomeMsg), activeChatSessionId = activeChatSessionId)
        }
    }

    private suspend fun restoreChatHistoryForUser(userId: String) {
        if (loadedChatUserId == userId) return
        loadedChatUserId = userId
        activeChatSessionId = UUID.randomUUID().toString()
        if (userId.isBlank()) {
            val welcome = ChatMessage(
                sender = MessageSender.AI_ASSISTANT,
                text = "Hello! I am HealthMind AI. Sign in to keep your chat history across sessions.",
                isSafetyVerified = false
            )
            _uiState.update { it.copy(chatSessions = emptyList(), chatMessages = listOf(welcome), activeChatSessionId = activeChatSessionId) }
            return
        }
        try {
            val sessions = firestoreSyncManager.getChatSessions(userId)
            val latest = sessions.firstOrNull()
            val messages = latest?.let { firestoreSyncManager.getChatMessages(userId, it.id) }.orEmpty()
            if (latest != null) activeChatSessionId = latest.id
            _uiState.update {
                it.copy(
                    chatSessions = sessions,
                    chatMessages = messages.ifEmpty { listOf(welcomeChatMessage()) },
                    activeChatSessionId = activeChatSessionId
                )
            }
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    chatSessions = emptyList(),
                    chatMessages = listOf(welcomeChatMessage()),
                    activeChatSessionId = activeChatSessionId,
                    notificationMessage = "Could not load saved chats. Check your connection and try again."
                )
            }
        }
    }

    private fun welcomeChatMessage() = ChatMessage(
        sender = MessageSender.AI_ASSISTANT,
        text = "Hello! I am HealthMind AI. Ask a general wellness question or ask about health information that you have recorded.",
        isSafetyVerified = false
    )

    fun startNewChat() {
        if (_uiState.value.isChatLoading) return
        activeChatSessionId = UUID.randomUUID().toString()
        _uiState.update {
            it.copy(chatMessages = listOf(welcomeChatMessage()), activeChatSessionId = activeChatSessionId)
        }
    }

    fun loadChatSession(sessionId: String) {
        val userId = activeUserId.value
        if (userId.isBlank() || sessionId.isBlank() || _uiState.value.isChatLoading) return
        viewModelScope.launch {
            runCatching { firestoreSyncManager.getChatMessages(userId, sessionId) }
                .onSuccess { messages ->
                    activeChatSessionId = sessionId
                    _uiState.update {
                        it.copy(chatMessages = messages.ifEmpty { listOf(welcomeChatMessage()) }, activeChatSessionId = sessionId)
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(notificationMessage = "Could not open this chat. Check your connection and retry.") }
                }
        }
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
            } else {
                _uiState.update {
                    it.copy(notificationMessage = result.exceptionOrNull()?.message ?: "Sign in failed")
                }
            }
        }
    }

    fun signInWithEmail(email: String, password: String) {
        viewModelScope.launch {
            val result = authManager.signInWithEmailPassword(email, password)
            if (result.isSuccess) {
                val profile = result.getOrNull()
                _uiState.update { it.copy(notificationMessage = "Welcome, ${profile?.displayName}!") }
            }
        }
    }

    fun createAccountWithEmail(email: String, name: String, password: String) {
        viewModelScope.launch {
            val result = authManager.createAccountWithEmailPassword(email, password, name)
            if (result.isSuccess) {
                _uiState.update { it.copy(notificationMessage = "Account created. Welcome to HealthMind!") }
            }
        }
    }

    fun clearAuthError() = authManager.clearAuthError()

    fun signOut() {
        authManager.signOut()
        _uiState.update { it.copy(notificationMessage = "Signed out successfully.") }
    }

    fun syncHealthConnectNow(showNotifications: Boolean = true) {
        viewModelScope.launch {
            val lastAttempt = healthConnectBridge.lastSyncTimestamp.value
            if (!showNotifications && lastAttempt != null &&
                System.currentTimeMillis() - lastAttempt < 60_000L
            ) {
                refreshGrantedHealthCategories()
                refreshDailyStepTotal()
                _hourlyStepTotals.value = healthConnectBridge.fetchTodayHourlySteps()
                return@launch
            }

            if (!healthSyncMutex.tryLock()) return@launch
            try {
                _uiState.update {
                    it.copy(
                        syncState = it.syncState.copy(
                            status = HealthConnectSyncStatus.SYNCING,
                            message = "Checking health-data access…"
                        )
                    )
                }

                val result = healthConnectBridge.synchronizeHealthRecords()
                val syncSucceeded = result.outcome == HealthSyncOutcome.SUCCESS ||
                    result.outcome == HealthSyncOutcome.NO_RECORDS
                if (syncSucceeded && result.stepRangeStartTime != null) {
                    val stepRecords = result.records.filter { it.type == HealthMetricType.STEPS }
                    repository.replaceHealthConnectStepsSince(result.stepRangeStartTime, stepRecords)
                }
                val otherRecords = result.records.filter { it.type != HealthMetricType.STEPS }
                if (otherRecords.isNotEmpty()) {
                    repository.addRecords(otherRecords)
                }
                _hourlyStepTotals.value = if (HealthMetricType.STEPS in result.grantedCategories) {
                    healthConnectBridge.fetchTodayHourlySteps()
                } else {
                    emptyList()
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
                    HealthSyncOutcome.NO_RECORDS -> result.message
                    HealthSyncOutcome.PERMISSION_REQUIRED -> result.message
                    HealthSyncOutcome.UNAVAILABLE -> result.message
                    HealthSyncOutcome.FAILED -> result.message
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
                        notificationMessage = if (showNotifications) result.message else it.notificationMessage
                    )
                }
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "Health data could not be refreshed. Try again."
                _uiState.update {
                    it.copy(
                        syncState = it.syncState.copy(
                            status = HealthConnectSyncStatus.SYNC_ERROR,
                            message = message
                        ),
                        notificationMessage = if (showNotifications) message else it.notificationMessage
                    )
                }
            } finally {
                healthSyncMutex.unlock()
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

    fun toggleHealthHistoryPermission() {
        _uiState.update { it.copy(includeHealthHistory = !it.includeHealthHistory) }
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
        if (query.isBlank() || _uiState.value.isChatLoading) return
        val userMsg = ChatMessage(sender = MessageSender.USER, text = query)
        _uiState.update { it.copy(chatMessages = it.chatMessages + userMsg, isChatLoading = true) }
        requestAiAnswer(query, activeChatSessionId, userMsg)
    }

    fun retryLastChatMessage() {
        val state = _uiState.value
        if (state.isChatLoading) return
        val query = state.chatMessages.lastOrNull { it.sender == MessageSender.USER }?.text ?: return
        val error = state.chatMessages.lastOrNull()?.takeIf { it.isError }
        _uiState.update {
            it.copy(
                chatMessages = if (error == null) it.chatMessages else it.chatMessages.filterNot { message -> message.id == error.id },
                isChatLoading = true
            )
        }
        requestAiAnswer(query, activeChatSessionId, userMessage = null)
    }

    private fun requestAiAnswer(query: String, sessionId: String, userMessage: ChatMessage?) {
        viewModelScope.launch {
            val uid = activeUserId.value
            if (uid.isNotBlank() && userMessage != null) {
                persistChatMessageBestEffort(uid, sessionId, userMessage, "Your question could not be synced to chat history.")
            }
            val history = _uiState.value.chatMessages.dropLast(1)
            try {
                val aiMessage = aiEngine.answerHealthQuery(
                    userQuery = query,
                    userBaselines = _uiState.value.baselines.values.toList(),
                    recentRecords = _uiState.value.records,
                    conversationHistory = history,
                    currentDailyStepTotal = _dailyStepTotal.value,
                    dailyStepSource = when (stepCounterBridge.activeSource.value) {
                        StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT -> "Health Connect"
                        StepCounterSensorBridge.StepDataSource.DEVICE_SENSOR -> "the phone's step counter"
                        StepCounterSensorBridge.StepDataSource.NONE -> "the connected step source"
                    }
                )
                _uiState.update { it.copy(chatMessages = it.chatMessages + aiMessage) }
                if (uid.isNotBlank()) {
                    persistChatMessageBestEffort(uid, sessionId, aiMessage, "The reply is shown, but it could not be saved to chat history.")
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _uiState.update {
                    it.copy(
                        chatMessages = it.chatMessages + ChatMessage(
                            sender = MessageSender.AI_ASSISTANT,
                            text = "The AI request timed out. Check your connection and try again.",
                            isSafetyVerified = false,
                            isError = true
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("HealthMindAI", "AI request failed (${e.javaClass.simpleName}).")
                val detail = when {
                    e is kotlinx.coroutines.TimeoutCancellationException -> "The AI request timed out. Check your connection and retry."
                    else -> aiFailureMessage(e)
                }
                val errorMessage = ChatMessage(
                    sender = MessageSender.AI_ASSISTANT,
                    text = detail,
                    isSafetyVerified = false,
                    isError = true
                )
                _uiState.update { it.copy(chatMessages = it.chatMessages + errorMessage, isChatLoading = false) }
            } finally {
                _uiState.update { it.copy(isChatLoading = false) }
            }
        }
    }

    private fun persistChatMessageBestEffort(
        userId: String,
        sessionId: String,
        message: ChatMessage,
        failureMessage: String
    ) {
        viewModelScope.launch {
            try {
                withTimeout(8_000L) { persistChatMessage(userId, sessionId, message) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                Log.w("HealthMindAI", "Chat history sync timed out.")
                _uiState.update { state -> state.copy(notificationMessage = failureMessage) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("HealthMindAI", "Chat history sync failed (${e.javaClass.simpleName}).")
                _uiState.update { state -> state.copy(notificationMessage = failureMessage) }
            }
        }
    }

    private fun documentFailureMessage(error: Exception, reportSavedLocally: Boolean): String {
        if (reportSavedLocally) {
            val detail = when {
                error is kotlinx.coroutines.TimeoutCancellationException -> "The AI analysis timed out. Check your connection and retry."
                else -> aiFailureMessage(error)
            }
            return "The report was saved on this device, but analysis did not finish. $detail"
        }
        return error.message?.takeIf { it.isNotBlank() }
            ?: "Android Files could not open the selected report. Select it again and retry."
    }

    private fun aiFailureMessage(error: Throwable): String {
        val causes = mutableListOf<Throwable>()
        var current: Throwable? = error
        while (current != null && causes.size < 6) {
            val cause = current
            if (causes.any { it === cause }) break
            causes += cause
            current = cause.cause
        }
        val message = causes.mapNotNull { it.message }.joinToString(" ")
        val exceptionNames = causes.map { it.javaClass.simpleName }
        val status = Regex("\\b(400|401|403|404|429|500|502|503|504)\\b").find(message)?.value
        val diagnostic = message
            .replace(Regex("(?i)(key|token)=\\S+"), "$1=[redacted]")
            .replace(Regex("[\\r\\n\\t]+"), " ")
            .take(160)
        return when {
            message.contains("App Check", ignoreCase = true) || message.contains("appcheck", ignoreCase = true) ->
                "Firebase App Check blocked this request. Register this device's debug token under Firebase Console → App Check → Apps → Manage debug tokens, then retry. Keep the token private."
            status == "403" || message.contains("PERMISSION_DENIED", ignoreCase = true) ->
                "Firebase AI Logic denied the request. Enable Firebase AI Logic with Gemini Developer API and register this debug build's App Check token in Firebase Console."
            exceptionNames.any { it in setOf("APINotConfiguredException", "ServiceDisabledException") } ->
                "Firebase AI Logic is not enabled for this Firebase project. Enable it with Gemini Developer API in Firebase Console, then retry."
            exceptionNames.any { it in setOf("InvalidAPIKeyException", "InvalidLocationException") } ->
                "Firebase rejected the project configuration. Confirm this app uses the matching google-services.json and that Firebase AI Logic is enabled."
            status == "404" || message.contains("NOT_FOUND", ignoreCase = true) ->
                "Firebase AI Logic could not find the configured model or project setup."
            status == "429" || message.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ->
                "The Gemini free-tier request limit was reached. Wait for its quota window to reset, then retry."
            status == "503" || message.contains("UNAVAILABLE", ignoreCase = true) ->
                "Gemini is temporarily unavailable. Wait a moment and retry."
            "ServerException" in exceptionNames ->
                "Firebase AI Logic returned a server error. Confirm AI Logic is enabled and this debug build's App Check token is registered in Firebase Console. If both are set, wait briefly and retry."
            message.contains("Unable to resolve host", ignoreCase = true) || message.contains("network", ignoreCase = true) ->
                "The AI request could not reach the service. Check internet access and retry."
            diagnostic.isNotBlank() -> "AI request failed (${error.javaClass.simpleName}${status?.let { ", HTTP $it" } ?: ""}): $diagnostic"
            else -> "The AI service could not complete this request (${error.javaClass.simpleName}). Check Firebase AI Logic setup and retry."
        }
    }

    private suspend fun persistChatMessage(userId: String, sessionId: String, message: ChatMessage) {
        val existing = _uiState.value.chatSessions.firstOrNull { it.id == sessionId }
        val title = existing?.title ?: _uiState.value.chatMessages
            .lastOrNull { it.sender == MessageSender.USER }?.text.orEmpty().take(80).ifBlank { "Health conversation" }
        firestoreSyncManager.saveChatMessage(userId, sessionId, title, message)
        val session = ChatSessionSummary(sessionId, title, message.timestamp)
        _uiState.update { state ->
            state.copy(
                chatSessions = (listOf(session) + state.chatSessions.filterNot { it.id == sessionId })
                    .sortedByDescending { it.updatedAt }
            )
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
    fun uploadDocumentAndExtract(
        uri: Uri,
        documentId: String,
        fileName: String,
        mimeType: String
    ) {
        if (_uiState.value.isDocumentUploading) return
        val uploadJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _uiState.update {
                it.copy(
                    isDocumentUploading = true,
                    documentUploadProgress = 0f,
                    documentUploadError = null,
                    documentDraft = null
                )
            }
            var reportSavedLocally = false
            var analysisFailed = false
            try {
                val uid = activeUserId.value
                val firebaseUid = FirebaseAuth.getInstance().currentUser?.uid
                require(uid.isNotBlank() && firebaseUid == uid) {
                    "Sign in with your Firebase account before uploading a medical report."
                }

                val bytes = withContext(Dispatchers.IO) {
                    val input = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Android Files could not open the selected document.")
                    input.use { readLimited(it, 20 * 1024 * 1024) }
                }
                require(bytes.isNotEmpty()) { "The selected medical report is empty." }

                _uiState.update { it.copy(documentUploadProgress = 0.2f) }
                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "report" }
                val safeUid = uid.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val safeDocumentId = documentId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
                val storagePath = "medical_reports/$safeUid/${safeDocumentId}_$safeName"
                val localFile = resolveLocalReportFile(uid, storagePath)
                _uiState.update { it.copy(documentUploadProgress = 0.45f) }

                val extractedText = when {
                    mimeType == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> extractDocxText(bytes)
                    mimeType == "text/plain" -> bytes.toString(Charsets.UTF_8).take(100_000)
                    else -> null
                }
                val analysis = if (mimeType == "application/msword") {
                    DocumentExtractionResult(
                        summary = "This legacy DOC file was uploaded. Automatic text extraction is unavailable for this format; convert it to PDF or DOCX to review biomarkers.",
                        biomarkers = emptyList()
                    )
                } else {
                    try {
                        aiEngine.extractDocument(fileName, mimeType, bytes, extractedText)
                    } catch (e: Exception) {
                        analysisFailed = true
                        throw e
                    }
                }
                _uiState.update { it.copy(documentUploadProgress = 0.85f) }
                withContext(Dispatchers.IO) {
                    val directory = localFile.parentFile
                    require(directory != null && (directory.exists() || directory.mkdirs())) {
                        "Could not create private report storage on this device."
                    }
                    localFile.writeBytes(bytes)
                }
                reportSavedLocally = true

                val createdAt = System.currentTimeMillis()
                val biomarkerMaps = analysis.biomarkers.map { it.toFirestoreMap() }
                repository.addDocument(
                    HealthDocumentEntity(
                        id = documentId,
                        fileName = fileName,
                        fileType = mimeType,
                        uploadTimestamp = createdAt,
                        extractedCount = analysis.biomarkers.size,
                        rawContent = "",
                        userId = uid,
                        storagePath = storagePath,
                        summary = analysis.summary,
                        extractedJson = biomarkerMaps.toJson(),
                        fileSizeBytes = bytes.size.toLong(),
                        reviewStatus = "pending_review"
                    )
                )
                _uiState.update {
                    it.copy(
                        isDocumentUploading = false,
                        documentUploadProgress = 1f,
                        documentUploadError = null,
                        documentDraft = DocumentReviewDraft(
                            id = documentId,
                            fileName = fileName,
                            mimeType = mimeType,
                            fileSizeBytes = bytes.size.toLong(),
                            storagePath = storagePath,
                            analysis = analysis
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(
                    "MedicalDocument",
                    "Local save or extraction failed (stage=${if (reportSavedLocally) "analysis" else "read"}, type=${e.javaClass.simpleName})."
                )
                _uiState.update {
                    it.copy(
                        documentUploadError = if (analysisFailed) {
                            "AI analysis did not finish, so the report has not been saved to history. ${aiFailureMessage(e)}"
                        } else {
                            documentFailureMessage(e, reportSavedLocally)
                        }
                    )
                }
            } finally {
                val currentJob = coroutineContext[Job]
                if (activeDocumentUpload === currentJob) activeDocumentUpload = null
                _uiState.update { it.copy(isDocumentUploading = false) }
            }
        }
        activeDocumentUpload = uploadJob
        uploadJob.start()
    }

    fun cancelDocumentUpload() {
        activeDocumentUpload?.cancel()
        _uiState.update { it.copy(isDocumentUploading = false, documentUploadError = "Report analysis canceled.") }
    }

    fun confirmDocumentReview() {
        val draft = _uiState.value.documentDraft ?: return
        if (_uiState.value.isSavingDocumentReview) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingDocumentReview = true, documentUploadError = null) }
            try {
                val uid = activeUserId.value
                require(uid.isNotBlank() && FirebaseAuth.getInstance().currentUser?.uid == uid) {
                    "Your Firebase sign-in changed. Sign in again to save this report."
                }
                val biomarkerMaps = draft.analysis.biomarkers.map { it.toFirestoreMap() }
                repository.addDocument(
                    HealthDocumentEntity(
                        id = draft.id,
                        fileName = draft.fileName,
                        fileType = draft.mimeType,
                        uploadTimestamp = System.currentTimeMillis(),
                        extractedCount = draft.analysis.biomarkers.size,
                        rawContent = "",
                        userId = uid,
                        storagePath = draft.storagePath,
                        summary = draft.analysis.summary,
                        extractedJson = biomarkerMaps.toJson(),
                        fileSizeBytes = draft.fileSizeBytes,
                        reviewStatus = "verified"
                    )
                )
                val records = draft.analysis.biomarkers.mapIndexedNotNull { index, biomarker ->
                    biomarker.toHealthRecord(draft.id, index)
                }
                if (records.isNotEmpty()) repository.addRecords(records)
                _uiState.update {
                    it.copy(
                        isSavingDocumentReview = false,
                        documentDraft = null,
                        isDocumentUploadOpen = false,
                        notificationMessage = if (records.isEmpty()) {
                            "Medical report saved. Its extracted values remain in report history and were not added to dated health records."
                        } else {
                            "Medical report reviewed and saved with ${records.size} dated health record(s)."
                        }
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSavingDocumentReview = false, documentUploadError = e.message ?: "Could not save the review.")
                }
            }
        }
    }

    fun downloadMedicalDocument(document: UploadedDocument, onResult: (Uri?, String?) -> Unit) {
        viewModelScope.launch {
            try {
                val uid = activeUserId.value
                require(uid.isNotBlank() && FirebaseAuth.getInstance().currentUser?.uid == uid) {
                    "Sign in with the account that owns this report."
                }
                val app = getApplication<Application>()
                val localFile = resolveLocalReportFile(uid, document.storagePath)
                require(localFile.isFile) {
                    "This report is not saved on this device. Older cloud-only reports must be selected and saved again."
                }
                onResult(FileProvider.getUriForFile(app, "${app.packageName}.files", localFile), null)
            } catch (e: Exception) {
                onResult(null, e.message ?: "Could not download this report.")
            }
        }
    }

    fun deleteMedicalDocument(document: UploadedDocument, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            try {
                val uid = activeUserId.value
                require(uid.isNotBlank() && FirebaseAuth.getInstance().currentUser?.uid == uid) {
                    "Sign in with the account that owns this report."
                }
                val localFile = resolveLocalReportFile(uid, document.storagePath)
                if (localFile.exists() && !localFile.delete()) {
                    throw IllegalStateException("Could not delete the report file from this device.")
                }
                firestoreSyncManager.deleteDocumentMedicalRecords(uid, document.id)
                repository.deleteDocument(document.id)
                onResult(true, "Medical report deleted.")
            } catch (e: Exception) {
                onResult(false, e.message ?: "Could not delete this report.")
            }
        }
    }

    private fun resolveLocalReportFile(uid: String, storagePath: String): File {
        val safeUid = uid.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val prefix = "medical_reports/$safeUid/"
        require(storagePath.startsWith(prefix)) {
            "This report is not stored in the private on-device report folder."
        }
        val fileName = storagePath.removePrefix(prefix)
        require(fileName.isNotBlank() && !fileName.contains('/') && !fileName.contains('\\') && ".." !in fileName) {
            "This report has an invalid local file path."
        }
        val directory = File(getApplication<Application>().filesDir, "medical_reports/$safeUid").canonicalFile
        val file = File(directory, fileName).canonicalFile
        require(file.path.startsWith(directory.path + File.separator)) {
            "This report path is outside the private report folder."
        }
        return file
    }

    private fun extractDocxText(bytes: ByteArray): String {
        val xml = ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var documentXml: String? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    documentXml = readLimited(zip, 2 * 1024 * 1024).toString(Charsets.UTF_8)
                    break
                }
            }
            documentXml
        } ?: throw IllegalArgumentException("The DOCX file did not contain readable document text.")
        return xml
            .replace(Regex("</w:p\\s*>"), "\n")
            .replace(Regex("<w:tab[^>]*/>"), "\t")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace(Regex("[ \\t]+"), " ")
            .trim()
            .take(100_000)
    }

    private fun readLimited(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "Medical report content exceeds the allowed size." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun ExtractedBiomarker.toFirestoreMap(): Map<String, Any?> = mapOf(
        "name" to name,
        "value" to value,
        "secondaryValue" to secondaryValue,
        "unit" to unit,
        "referenceRange" to referenceRange,
        "collectionDate" to collectionDate,
        "confidence" to confidence
    )

    private fun List<Map<String, Any?>>.toJson(): String = JSONArray().apply {
        forEach { biomarker ->
            put(JSONObject().apply {
                biomarker.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
            })
        }
    }.toString()

    private fun ExtractedBiomarker.toHealthRecord(documentId: String, index: Int): HealthRecord? {
        val date = collectionDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val timestamp = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val normalized = name.lowercase(Locale.ROOT)
        val type = when {
            ("glucose" in normalized || "blood sugar" in normalized) && unit.equals("mg/dl", true) -> HealthMetricType.BLOOD_GLUCOSE
            "blood pressure" in normalized && unit.contains("mmhg", true) && secondaryValue != null -> HealthMetricType.BLOOD_PRESSURE
            ("heart rate" in normalized || "pulse" in normalized) && (unit.contains("bpm", true) || unit.contains("min", true)) -> HealthMetricType.HEART_RATE
            "weight" in normalized && unit.equals("kg", true) -> HealthMetricType.WEIGHT
            else -> return null
        }
        if (!value.isFinite() || secondaryValue?.isFinite() == false) return null
        return HealthRecord(
            id = "document_${documentId}_$index",
            type = type,
            value = value,
            secondaryValue = secondaryValue,
            unit = unit,
            timestamp = timestamp,
            source = DataSource.DOCUMENT_EXTRACTION,
            note = "Reviewed result from $documentId"
        )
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
        if (!open) {
            _uiState.update { it.copy(isHealthConnectSetupOpen = false) }
            return
        }
        viewModelScope.launch {
            val granted = refreshGrantedHealthCategories()
            _uiState.update {
                it.copy(
                    isHealthConnectSetupOpen = true,
                    syncState = it.syncState.copy(grantedCategories = granted)
                )
            }
        }
    }

    fun connectHealthData(requestPermission: (Set<String>) -> Unit) {
        val state = _uiState.value
        val selected = state.syncState.grantedCategories
        if (selected.isEmpty()) {
            _uiState.update { it.copy(notificationMessage = "Select at least one health category to connect.") }
            return
        }
        if (healthConnectBridge.checkAvailability() != HealthConnectAvailability.AVAILABLE) {
            _uiState.update { it.copy(notificationMessage = "Health Connect is not available on this device. Install or update it, then retry.") }
            return
        }
        viewModelScope.launch {
            try {
                val missing = healthConnectBridge.getMissingHealthPermissions(selected, state.includeHealthHistory)
                if (missing.isNotEmpty()) {
                    requestPermission(missing)
                } else {
                    _uiState.update { it.copy(includeHealthHistory = false) }
                    refreshGrantedHealthCategories()
                    syncHealthConnectNow()
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(notificationMessage = e.message ?: "Could not check Health Connect access. Try again.")
                }
            }
        }
    }

    fun onHealthConnectPermissionsResult() {
        viewModelScope.launch {
            val granted = refreshGrantedHealthCategories()
            _uiState.update { it.copy(includeHealthHistory = false) }
            if (granted.isEmpty()) {
                _uiState.update { it.copy(notificationMessage = "No Health Connect categories were granted. You can change this in Health Connect settings.") }
            } else {
                syncHealthConnectNow()
            }
        }
    }

    private suspend fun refreshGrantedHealthCategories(): Set<HealthMetricType> {
        val granted = healthConnectBridge.refreshGrantedPermissionsFromPlatform()
        _uiState.update { state ->
            state.copy(syncState = state.syncState.copy(grantedCategories = granted))
        }
        return granted
    }

    fun setStopSosConfirmOpen(open: Boolean) {
        _uiState.update { it.copy(isStopSosConfirmOpen = open) }
    }

    fun dismissNotification() {
        _uiState.update { it.copy(notificationMessage = null) }
    }
}
