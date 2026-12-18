package com.example.ui

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ChatMessage
import com.example.ai.ChatSessionSummary
import com.example.ai.ChatSyncStatus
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
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.*
import java.util.concurrent.ConcurrentHashMap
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
    val uploadTimestamp: Long,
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
    val chatSyncError: String? = null,
    val isChatLoading: Boolean = false,
    val isGeneratingReport: Boolean = false,
    val deletingChatSessionId: String? = null,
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
    private val connectivityManager = application.getSystemService(ConnectivityManager::class.java)
    private val goalsSyncMutex = Mutex()
    private val deletingChatSessionIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingChatDeletionJobs = ConcurrentHashMap.newKeySet<String>()
    private val pendingGoalCloudSaveUsers = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var lastNetworkRecoveryAt = 0L
    private val connectivityCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
            val now = System.currentTimeMillis()
            if (now - lastNetworkRecoveryAt < 30_000L) return
            lastNetworkRecoveryAt = now
            activeUserId.value.takeIf { it.isNotBlank() }?.let { userId ->
                retryPendingChatHistorySync(userId)
                retryPendingChatDeletions(userId)
                val preferLocalGoals = pendingGoalCloudSaveUsers.remove(userId)
                viewModelScope.launch {
                    runCatching { syncHealthGoalsWithCloud(userId, preferLocalGoals) }
                        .onFailure { error ->
                            if (!isOfflineFirestoreError(error)) {
                                _uiState.update {
                                    it.copy(notificationMessage = "Your goals are saved on this phone, but cloud sync needs attention.")
                                }
                            }
                        }
                }
            }
            if (autoSync.value) syncHealthConnectNow(showNotifications = false, force = true, recentOnly = true)
        }
    }
    private val healthSyncMutex = Mutex()
    private var foregroundHealthPollJob: Job? = null
    @Volatile private var isAppForegrounded = false
    private val chatHistorySyncMutex = Mutex()
    @Volatile private var activeDocumentUpload: Job? = null
    private var activeAiRequestJob: Job? = null
    private var activeAiResponseId: String? = null
    private var pendingChatSyncJob: Job? = null
    private var activeChatSessionId = UUID.randomUUID().toString()
    private var loadedChatUserId: String? = null
    private val chatSubmissionLock = Any()
    private var lastChatSubmissionText: String = ""
    private var lastChatSubmissionSession: String = ""
    private var lastChatSubmissionTime: Long = 0L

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
                        if (isOfflineFirestoreError(error)) {
                            pendingGoalCloudSaveUsers.add(uid)
                        } else {
                            _uiState.update {
                                it.copy(notificationMessage = "Your goals are saved on this phone, but cloud sync needs attention.")
                            }
                        }
                    }
            }
        }
    }

    fun saveNotificationPrefs(prefs: NotificationPrefs) {
        viewModelScope.launch { settingsRepository.setNotificationPrefs(prefs) }
    }

    fun onAppForegrounded() {
        stepCounterBridge.startTracking()
        if (isAppForegrounded && foregroundHealthPollJob?.isActive == true) return
        isAppForegrounded = true
        foregroundHealthPollJob?.cancel()
        foregroundHealthPollJob = viewModelScope.launch {
            refreshDailyStepTotal()
            activeUserId.value.takeIf { it.isNotBlank() }?.let { userId ->
                retryPendingChatHistorySync(userId)
                retryPendingChatDeletions(userId)
            }
            if (autoSync.value) {
                // A wearable companion may have just published records, or publish them
                // shortly after returning from its app. Refresh now and poll while visible.
                syncHealthConnectNow(showNotifications = false, force = true, recentOnly = true)
            }
            while (isActive && isAppForegrounded) {
                delay(5 * 60_000L)
                if (autoSync.value) syncHealthConnectNow(showNotifications = false, force = true, recentOnly = true)
            }
        }
    }

    fun onAppBackgrounded() {
        isAppForegrounded = false
        foregroundHealthPollJob?.cancel()
        foregroundHealthPollJob = null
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
        runCatching { connectivityManager?.registerDefaultNetworkCallback(connectivityCallback) }
            .onFailure { Log.w("HealthMindSync", "Could not observe connectivity recovery.") }

        viewModelScope.launch {
            authManager.authState.collectLatest { authState ->
                val uid = (authState as? AuthState.Authenticated)?.user?.uid.orEmpty()
                activeUserId.value = uid
                repository.setActiveUser(uid)
                restoreChatHistoryForUser(uid)
                if (uid.isNotBlank()) {
                    runCatching { backfillVerifiedDocumentMetrics(uid) }
                        .onFailure { error -> Log.w("MedicalDocument", "Could not backfill saved report metrics (${error.javaClass.simpleName}).") }
                    runCatching { syncHealthGoalsWithCloud(uid) }
                        .onFailure { error ->
                            if (!isOfflineFirestoreError(error)) {
                                _uiState.update {
                                    it.copy(notificationMessage = "Your goals are available on this phone, but cloud sync needs attention.")
                                }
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

    override fun onCleared() {
        runCatching { connectivityManager?.unregisterNetworkCallback(connectivityCallback) }
        stepCounterBridge.stopTracking()
        super.onCleared()
    }

    private suspend fun syncHealthGoalsWithCloud(userId: String, preferLocalGoals: Boolean = false) {
        goalsSyncMutex.withLock {
            if (preferLocalGoals) {
                firestoreSyncManager.saveHealthGoals(userId, settingsRepository.goalsForUser(userId).first())
                return@withLock
            }
            val remoteGoals = firestoreSyncManager.loadHealthGoals(userId)
            if (remoteGoals != null) {
                settingsRepository.setGoals(userId, remoteGoals)
            } else {
                firestoreSyncManager.saveHealthGoals(userId, settingsRepository.goalsForUser(userId).first())
            }
        }
    }

    private fun isOfflineFirestoreError(error: Throwable): Boolean {
        val causes = generateSequence(error) { it.cause }.take(8).toList()
        val firestoreCode = causes.filterIsInstance<FirebaseFirestoreException>().firstOrNull()?.code
        return firestoreCode == FirebaseFirestoreException.Code.UNAVAILABLE ||
            firestoreCode == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
            causes.any { cause ->
                cause.message?.contains("offline", ignoreCase = true) == true ||
                    cause.javaClass.simpleName in setOf("UnknownHostException", "ConnectException", "SocketTimeoutException")
            }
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
        val pendingDeletions = runCatching { repository.getPendingChatSessionDeletions(userId).toSet() }
            .getOrDefault(emptySet())
        deletingChatSessionIds.addAll(pendingDeletions)
        try {
            val sessions = firestoreSyncManager.getChatSessions(userId).filterNot { it.id in pendingDeletions }
            val pending = repository.getPendingChatMessages(userId).filterNot { it.first in pendingDeletions }
            val newestPending = pending.maxByOrNull { it.second.timestamp }
            val latestRemote = sessions.firstOrNull()
            val selectedSessionId = if (
                newestPending != null &&
                (latestRemote == null || newestPending.second.timestamp > latestRemote.updatedAt)
            ) newestPending.first else latestRemote?.id
            val remoteMessages = selectedSessionId?.let {
                firestoreSyncManager.getChatMessages(userId, it)
            }.orEmpty()
            val localMessages = selectedSessionId?.let { repository.getLocalChatMessages(userId, it) }.orEmpty()
            val messages = deduplicateChatMessages(remoteMessages + localMessages)
            if (selectedSessionId != null) activeChatSessionId = selectedSessionId
            val pendingSessions = pending.groupBy { it.first }.map { (sessionId, entries) ->
                val title = sessions.firstOrNull { it.id == sessionId }?.title
                    ?: entries.firstOrNull { it.second.sender == MessageSender.USER }?.second?.text?.take(80)
                    ?: "Health conversation"
                ChatSessionSummary(sessionId, title, entries.maxOfOrNull { it.second.timestamp } ?: 0L)
            }
            _uiState.update {
                it.copy(
                    chatSessions = (sessions + pendingSessions).distinctBy { summary -> summary.id }
                        .sortedByDescending { summary -> summary.updatedAt },
                    chatMessages = messages.ifEmpty { listOf(welcomeChatMessage()) },
                    activeChatSessionId = activeChatSessionId
                )
            }
            retryPendingChatHistorySync(userId)
            retryPendingChatDeletions(userId)
        } catch (e: Exception) {
            loadedChatUserId = null
            val pending = runCatching { repository.getPendingChatMessages(userId) }
                .getOrDefault(emptyList())
                .filterNot { it.first in pendingDeletions }
            val pendingSession = pending.maxByOrNull { it.second.timestamp }?.first
            val localMessages = pendingSession?.let { repository.getLocalChatMessages(userId, it) }.orEmpty()
            if (pendingSession != null) activeChatSessionId = pendingSession
            _uiState.update {
                it.copy(
                    chatSessions = pending.groupBy { entry -> entry.first }.map { (sessionId, entries) ->
                        ChatSessionSummary(
                            sessionId,
                            entries.firstOrNull { entry -> entry.second.sender == MessageSender.USER }?.second?.text?.take(80)
                                ?: "Health conversation",
                            entries.maxOfOrNull { entry -> entry.second.timestamp } ?: 0L
                        )
                    },
                    chatMessages = localMessages.ifEmpty { listOf(welcomeChatMessage()) },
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
            if (sessionId in deletingChatSessionIds || repository.isChatSessionDeletionPending(userId, sessionId)) {
                _uiState.update { it.copy(notificationMessage = "This chat is being deleted.") }
                return@launch
            }
            runCatching {
                val remote = firestoreSyncManager.getChatMessages(userId, sessionId)
                val local = repository.getLocalChatMessages(userId, sessionId)
                deduplicateChatMessages(remote + local)
            }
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

    fun deleteChatSession(sessionId: String) {
        val userId = activeUserId.value
        if (userId.isBlank() || sessionId.isBlank() || !deletingChatSessionIds.add(sessionId)) return
        _uiState.update { it.copy(deletingChatSessionId = sessionId) }
        viewModelScope.launch {
            try {
                // Persist a tombstone and remove local messages first so the UI never
                // waits on Firestore. The tombstone also prevents a later sync from
                // recreating this session while its cloud deletion is queued.
                repository.queueChatSessionDeletion(userId, sessionId)
                val wasActive = _uiState.value.activeChatSessionId == sessionId
                val replacementSessionId = if (wasActive) UUID.randomUUID().toString() else activeChatSessionId
                activeChatSessionId = replacementSessionId
                _uiState.update { state ->
                    state.copy(
                        chatSessions = state.chatSessions.filterNot { it.id == sessionId },
                        chatMessages = if (wasActive) listOf(welcomeChatMessage()) else state.chatMessages,
                        activeChatSessionId = replacementSessionId,
                        deletingChatSessionId = null,
                        notificationMessage = "Chat removed from this phone. Cloud deletion will retry automatically if needed."
                    )
                }
                retryPendingChatDeletions(userId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deletingChatSessionIds.remove(sessionId)
                _uiState.update {
                    it.copy(
                        deletingChatSessionId = null,
                        notificationMessage = "Could not remove this chat from this phone. Please try again."
                    )
                }
            } finally {
                _uiState.update { state ->
                    if (state.deletingChatSessionId == sessionId) state.copy(deletingChatSessionId = null) else state
                }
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

    fun syncHealthConnectNow(
        showNotifications: Boolean = true,
        force: Boolean = showNotifications,
        allowRetry: Boolean = true,
        recentOnly: Boolean = false
    ) {
        viewModelScope.launch {
            val lastSuccess = healthConnectBridge.lastSuccessfulSyncTimestamp.value
            if (!force && lastSuccess != null &&
                System.currentTimeMillis() - lastSuccess < 60_000L
            ) {
                val granted = refreshGrantedHealthCategories()
                if (granted.isEmpty()) {
                    _uiState.update { state ->
                        state.copy(
                            syncState = state.syncState.copy(
                                status = HealthConnectSyncStatus.PERMISSION_REQUIRED,
                                message = "Health Connect permission is required to refresh health data."
                            )
                        )
                    }
                    return@launch
                }
                refreshDailyStepTotal()
                _hourlyStepTotals.value = healthConnectBridge.fetchTodayHourlySteps()
                val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(lastSuccess))
                _uiState.update { state ->
                    state.copy(
                        syncState = state.syncState.copy(
                            status = if (healthConnectBridge.connectionState.value == HealthConnectConnectionState.CONNECTED) {
                                HealthConnectSyncStatus.CONNECTED
                            } else state.syncState.status,
                            lastSyncTime = lastSuccess,
                            message = "Health data is up to date · synced at $timeStr"
                        )
                    )
                }
                return@launch
            }

            if (!healthSyncMutex.tryLock()) return@launch
            var shouldRetry = false
            try {
                _uiState.update {
                    it.copy(
                        syncState = it.syncState.copy(
                            status = HealthConnectSyncStatus.SYNCING,
                            message = "Refreshing Health Connect · saved data stays visible"
                        )
                    )
                }

                val result = healthConnectBridge.synchronizeHealthRecords(recentOnly = recentOnly)
                val syncSucceeded = result.outcome == HealthSyncOutcome.SUCCESS ||
                    result.outcome == HealthSyncOutcome.NO_RECORDS
                if (syncSucceeded && result.stepRangeStartTime != null) {
                    val stepRecords = result.records.filter { it.type == HealthMetricType.STEPS }
                    repository.replaceHealthConnectStepsSince(result.stepRangeStartTime, stepRecords)
                }
                if (syncSucceeded && result.calorieRangeStartTime != null) {
                    val calorieRecords = result.records.filter { it.type == HealthMetricType.CALORIES }
                    repository.replaceHealthConnectCaloriesSince(result.calorieRangeStartTime, calorieRecords)
                }
                val otherRecords = result.records.filter {
                    it.type != HealthMetricType.STEPS && it.type != HealthMetricType.CALORIES
                }
                if (otherRecords.isNotEmpty()) {
                    repository.addRecordsLocalFirst(otherRecords)
                }
                _hourlyStepTotals.value = if (HealthMetricType.STEPS in result.grantedCategories) {
                    healthConnectBridge.fetchTodayHourlySteps()
                } else {
                    emptyList()
                }
                healthConnectBridge.recordSyncCompleted(successful = syncSucceeded)
                refreshDailyStepTotal()
                shouldRetry = allowRetry && result.outcome == HealthSyncOutcome.FAILED &&
                    !result.message.contains("offline", ignoreCase = true)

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
                        notificationMessage = if (showNotifications && !shouldRetry) result.message else it.notificationMessage
                    )
                }
            } catch (e: Exception) {
                shouldRetry = allowRetry
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "Health data could not be refreshed. Try again."
                _uiState.update {
                    it.copy(
                        syncState = it.syncState.copy(
                            status = HealthConnectSyncStatus.SYNC_ERROR,
                            message = message
                        ),
                        notificationMessage = if (showNotifications && !shouldRetry) message else it.notificationMessage
                    )
                }
            } finally {
                healthSyncMutex.unlock()
            }
            if (shouldRetry) {
                delay(2_000L)
                syncHealthConnectNow(showNotifications = false, force = true, allowRetry = false)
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
            val record = HealthRecord(
                    id = UUID.randomUUID().toString(),
                    type = type,
                    value = value,
                    secondaryValue = secondaryValue,
                    unit = type.unit,
                    timestamp = System.currentTimeMillis(),
                    source = DataSource.MANUAL_ENTRY,
                    note = note
                )
            if (type == HealthMetricType.CALORIES) {
                repository.replaceManualDailyRecord(record)
            } else {
                repository.addRecord(record)
            }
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
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return
        synchronized(chatSubmissionLock) {
            if (_uiState.value.isChatLoading) return
            val sessionId = activeChatSessionId
            val now = System.currentTimeMillis()
            val fingerprint = cleanQuery.replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
            if (sessionId == lastChatSubmissionSession &&
                fingerprint == lastChatSubmissionText &&
                now - lastChatSubmissionTime < 1_800L
            ) return

            lastChatSubmissionText = fingerprint
            lastChatSubmissionSession = sessionId
            lastChatSubmissionTime = now
            val userMsg = ChatMessage(
                sender = MessageSender.USER,
                text = cleanQuery,
                syncStatus = if (activeUserId.value.isBlank()) ChatSyncStatus.SYNCED else ChatSyncStatus.PENDING
            )
            _uiState.update { it.copy(chatMessages = it.chatMessages + userMsg, isChatLoading = true) }
            requestAiAnswer(cleanQuery, sessionId, userMsg)
        }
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

    fun retryChatHistorySync(message: ChatMessage, sessionId: String = activeChatSessionId) {
        val userId = activeUserId.value
        if (userId.isBlank() || sessionId.isBlank()) return
        persistChatMessageBestEffort(userId, sessionId, message.copy(syncStatus = ChatSyncStatus.PENDING))
    }

    fun retryCurrentChatHistorySync() {
        val userId = activeUserId.value
        val sessionId = activeChatSessionId
        if (userId.isBlank() || sessionId.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(chatSyncError = null) }
            val localMessages = runCatching {
                repository.getLocalChatMessages(userId, sessionId)
            }.getOrDefault(emptyList())
            val messagesToRetry = (localMessages + _uiState.value.chatMessages)
                .distinctBy { it.id }
                .filter { it.syncStatus != ChatSyncStatus.SYNCED }
            messagesToRetry.forEach { message ->
                syncChatMessageBestEffort(userId, sessionId, message.copy(syncStatus = ChatSyncStatus.PENDING))
            }
        }
    }

    fun cancelAiResponse() {
        val responseId = activeAiResponseId ?: return
        activeAiRequestJob?.cancel()
        _uiState.update { state ->
            state.copy(chatMessages = state.chatMessages.map { message ->
                if (message.id == responseId) message.copy(
                    text = "Response stopped. You can retry when ready.",
                    isError = true
                ) else message
            })
        }
    }

    private fun requestAiAnswer(query: String, sessionId: String, userMessage: ChatMessage?) {
        val responseId = UUID.randomUUID().toString()
        val history = _uiState.value.chatMessages.dropLast(1).let { messages ->
            if (userMessage == null && messages.lastOrNull()?.sender == MessageSender.USER) messages.dropLast(1) else messages
        }
        _uiState.update {
            it.copy(
                chatMessages = it.chatMessages + ChatMessage(
                    id = responseId,
                    sender = MessageSender.AI_ASSISTANT,
                    text = "Generating response…",
                    isSafetyVerified = false
                )
            )
        }
        activeAiResponseId = responseId
        lateinit var requestJob: Job
        requestJob = viewModelScope.launch {
            val uid = activeUserId.value
            if (uid.isNotBlank() && userMessage != null) {
                persistChatMessageBestEffort(uid, sessionId, userMessage)
            }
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
                    },
                    onPartialResponse = { partialText ->
                        _uiState.update { state ->
                            state.copy(
                                chatMessages = state.chatMessages.map { message ->
                                    if (message.id == responseId) message.copy(text = partialText) else message
                                }
                            )
                        }
                    }
                )
                val completedMessage = aiMessage.copy(
                    id = responseId,
                    syncStatus = if (uid.isBlank()) ChatSyncStatus.SYNCED else ChatSyncStatus.PENDING
                )
                _uiState.update { state ->
                    state.copy(
                        chatMessages = state.chatMessages.map { message ->
                            if (message.id == responseId) completedMessage else message
                        }
                    )
                }
                if (uid.isNotBlank()) {
                    persistChatMessageBestEffort(uid, sessionId, completedMessage)
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _uiState.update { state ->
                    state.copy(
                        chatMessages = state.chatMessages.map { message ->
                            if (message.id == responseId) message.copy(
                                text = "The AI request timed out. Check your connection and try again.",
                                isError = true
                            ) else message
                        }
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
                _uiState.update { state ->
                    state.copy(
                        chatMessages = state.chatMessages.map { message ->
                            if (message.id == responseId) message.copy(text = detail, isError = true) else message
                        },
                        isChatLoading = false
                    )
                }
            } finally {
                _uiState.update { it.copy(isChatLoading = false) }
                if (activeAiRequestJob === requestJob) {
                    activeAiRequestJob = null
                    activeAiResponseId = null
                }
            }
        }
        activeAiRequestJob = requestJob
    }

    private fun persistChatMessageBestEffort(
        userId: String,
        sessionId: String,
        message: ChatMessage
    ) {
        viewModelScope.launch { syncChatMessageBestEffort(userId, sessionId, message) }
    }

    private suspend fun syncChatMessageBestEffort(userId: String, sessionId: String, message: ChatMessage) {
        if (sessionId in deletingChatSessionIds) return
        _uiState.update { state ->
            state.copy(chatMessages = state.chatMessages.map { current ->
                if (current.id == message.id) current.copy(syncStatus = ChatSyncStatus.PENDING) else current
            })
        }
        try {
            if (repository.isChatSessionDeletionPending(userId, sessionId)) return
            repository.saveChatMessageLocally(userId, sessionId, message, ChatSyncStatus.PENDING)
            val syncedToCloud = withTimeout(20_000L) {
                chatHistorySyncMutex.withLock {
                    if (sessionId in deletingChatSessionIds || repository.isChatSessionDeletionPending(userId, sessionId)) false
                    else {
                        persistChatMessage(userId, sessionId, message)
                        true
                    }
                }
            }
            if (!syncedToCloud) {
                repository.deleteLocalChatMessages(userId, sessionId)
                return
            }
            repository.setChatMessageSyncStatus(userId, message.id, ChatSyncStatus.SYNCED)
            updateChatMessageSyncStatus(message.id, ChatSyncStatus.SYNCED)
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            // Firestore queues writes while offline. Keep the durable local copy pending so
            // the UI doesn't falsely report data loss; foreground/retry can resume backup.
            runCatching { repository.setChatMessageSyncStatus(userId, message.id, ChatSyncStatus.PENDING) }
            updateChatMessageSyncStatus(message.id, ChatSyncStatus.PENDING)
            Log.w("HealthMindAI", "Chat history backup is still pending; message remains saved locally.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { repository.setChatMessageSyncStatus(userId, message.id, ChatSyncStatus.FAILED) }
            updateChatMessageSyncStatus(message.id, ChatSyncStatus.FAILED)
            val syncError = chatSyncFailureMessage(e)
            setChatSyncError(syncError)
            val firestoreCode = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()?.code
            Log.w("HealthMindAI", "Chat history sync failed (${e.javaClass.simpleName}, code=$firestoreCode).")
        }
    }

    private fun updateChatMessageSyncStatus(messageId: String, status: ChatSyncStatus) {
        _uiState.update { state ->
            val messages = state.chatMessages.map { message ->
                if (message.id == messageId) message.copy(syncStatus = status) else message
            }
            state.copy(
                chatMessages = messages,
                chatSyncError = if (status == ChatSyncStatus.SYNCED && messages.none { it.syncStatus == ChatSyncStatus.FAILED }) {
                    null
                } else state.chatSyncError
            )
        }
    }

    private fun setChatSyncError(message: String) {
        _uiState.update { it.copy(chatSyncError = message) }
    }

    private fun chatSyncFailureMessage(error: Throwable): String {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        return when (firestoreError?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "Chat is saved on this phone, but Firebase denied cloud backup. Check the Firestore rules for this database."
            FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                "Chat is saved on this phone. Sign in again to back up chat history."
            FirebaseFirestoreException.Code.NOT_FOUND ->
                "Chat is saved on this phone, but the configured Firestore database was not found."
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                "Chat is saved on this phone. Firebase is unavailable; check your connection and retry."
            else ->
                "Chat is saved on this phone, but cloud backup failed (${error.javaClass.simpleName}). Retry when ready."
        }
    }

    private fun deduplicateChatMessages(messages: List<ChatMessage>): List<ChatMessage> {
        val ordered = messages.distinctBy { it.id }.sortedBy { it.timestamp }
        val result = mutableListOf<ChatMessage>()
        for (message in ordered) {
            val previous = result.lastOrNull()
            val sameText = previous?.text?.trim()?.replace(Regex("\\s+"), " ")
                ?.equals(message.text.trim().replace(Regex("\\s+"), " "), ignoreCase = true) == true
            if (previous != null && previous.sender == message.sender && sameText &&
                message.timestamp - previous.timestamp in 0..1_800L
            ) {
                val preferred = listOf(previous, message).minBy { syncStatusPriority(it.syncStatus) }
                result[result.lastIndex] = preferred.copy(timestamp = minOf(previous.timestamp, message.timestamp))
            } else {
                result += message
            }
        }
        return result
    }

    private fun syncStatusPriority(status: ChatSyncStatus): Int = when (status) {
        ChatSyncStatus.SYNCED -> 0
        ChatSyncStatus.PENDING -> 1
        ChatSyncStatus.FAILED -> 2
    }

    private fun retryPendingChatHistorySync(userId: String) {
        if (userId.isBlank() || pendingChatSyncJob?.isActive == true) return
        pendingChatSyncJob = viewModelScope.launch {
            try {
                val deleting = runCatching { repository.getPendingChatSessionDeletions(userId).toSet() }
                    .getOrDefault(emptySet())
                runCatching { repository.getPendingChatMessages(userId) }
                    .getOrDefault(emptyList())
                    .filterNot { it.first in deleting }
                    .take(8)
                    .forEach { (sessionId, message) ->
                        syncChatMessageBestEffort(userId, sessionId, message)
                    }
            } finally {
                pendingChatSyncJob = null
            }
        }
    }

    private fun retryPendingChatDeletions(userId: String) {
        if (userId.isBlank()) return
        viewModelScope.launch {
            val sessionIds = runCatching { repository.getPendingChatSessionDeletions(userId) }
                .getOrDefault(emptyList())
            sessionIds.forEach { sessionId ->
                deletingChatSessionIds.add(sessionId)
                val jobKey = "$userId::$sessionId"
                if (!pendingChatDeletionJobs.add(jobKey)) return@forEach
                viewModelScope.launch {
                    try {
                        withTimeout(15_000L) {
                            chatHistorySyncMutex.withLock {
                                if (!repository.isChatSessionDeletionPending(userId, sessionId)) return@withLock
                                firestoreSyncManager.deleteChatSession(userId, sessionId)
                                repository.completeChatSessionDeletion(userId, sessionId)
                            }
                        }
                        Log.i("HealthMindAI", "Queued chat deletion synced to Firestore.")
                    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                        Log.w("HealthMindAI", "Chat deletion remains queued while Firestore is slow or offline.")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val firestoreCode = generateSequence<Throwable>(e) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()?.code
                        Log.w("HealthMindAI", "Queued chat deletion failed (${e.javaClass.simpleName}, code=$firestoreCode).")
                        if (activeUserId.value == userId && (
                                firestoreCode == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                                    firestoreCode == FirebaseFirestoreException.Code.UNAUTHENTICATED
                                )
                        ) {
                            _uiState.update {
                                it.copy(notificationMessage = if (firestoreCode == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                                    "The chat is removed from this phone, but Firebase denied cloud deletion. Check Firestore rules."
                                } else {
                                    "The chat is removed from this phone. Sign in again to finish cloud deletion."
                                })
                            }
                        }
                    } finally {
                        pendingChatDeletionJobs.remove(jobKey)
                    }
                }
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
        val title = existing?.title
            ?: message.takeIf { it.sender == MessageSender.USER }?.text?.take(80)
            ?: _uiState.value.chatMessages.lastOrNull { it.sender == MessageSender.USER }?.text?.take(80)
            ?: "Health conversation"
        firestoreSyncManager.saveChatMessage(userId, sessionId, title, message)
        val session = ChatSessionSummary(sessionId, title, message.timestamp)
        _uiState.update { state ->
            state.copy(
                chatSessions = (listOf(session) + state.chatSessions.filterNot { it.id == sessionId })
                    .sortedByDescending { it.updatedAt }
            )
        }
    }

    // Generate an AI narrative from the selected local measurement period.
    fun generateReport(type: String) {
        if (_uiState.value.isGeneratingReport) return
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingReport = true, notificationMessage = null) }
            try {
                val stepSource = when (stepCounterBridge.activeSource.value) {
                    StepCounterSensorBridge.StepDataSource.HEALTH_CONNECT -> "Health Connect"
                    StepCounterSensorBridge.StepDataSource.DEVICE_SENSOR -> "phone step sensor"
                    StepCounterSensorBridge.StepDataSource.NONE -> "no live step source"
                }
                val report = aiEngine.generateHealthReport(
                    type = type,
                    records = _uiState.value.records,
                    currentDailyStepTotal = _dailyStepTotal.value,
                    stepSource = stepSource
                )
                _uiState.update {
                    it.copy(
                        generatedReport = report,
                        notificationMessage = "Generated the ${type.lowercase(Locale.ROOT)} AI health report."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    val message = e.message.orEmpty()
                    it.copy(
                        notificationMessage = if (message.startsWith("There are no recorded measurements")) {
                            "No measurements are available in this period yet. Sync Health Connect or log a reading, then try again."
                        } else {
                            "Could not generate the report. ${aiFailureMessage(e)}"
                        }
                    )
                }
            } finally {
                _uiState.update { it.copy(isGeneratingReport = false) }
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
            var stagedDocument: HealthDocumentEntity? = null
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

                // Persist the original report and a visible processing row before calling AI.
                // A slow/failed model request must not make the user's upload disappear.
                withContext(Dispatchers.IO) {
                    val directory = localFile.parentFile
                    require(directory != null && (directory.exists() || directory.mkdirs())) {
                        "Could not create private report storage on this device."
                    }
                    localFile.writeBytes(bytes)
                }
                val pendingDocument = HealthDocumentEntity(
                    id = documentId,
                    fileName = fileName,
                    fileType = mimeType,
                    uploadTimestamp = System.currentTimeMillis(),
                    extractedCount = 0,
                    rawContent = "",
                    userId = uid,
                    storagePath = storagePath,
                    summary = "Report saved on this device. AI analysis is in progress.",
                    extractedJson = "[]",
                    fileSizeBytes = bytes.size.toLong(),
                    reviewStatus = "analyzing"
                )
                repository.addDocument(pendingDocument)
                stagedDocument = pendingDocument
                reportSavedLocally = true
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
                    aiEngine.extractDocument(fileName, mimeType, bytes, extractedText)
                }
                _uiState.update { it.copy(documentUploadProgress = 0.85f) }
                val biomarkerMaps = analysis.biomarkers.map { it.toFirestoreMap() }
                repository.addDocument(
                    pendingDocument.copy(
                        extractedCount = analysis.biomarkers.size,
                        summary = analysis.summary,
                        extractedJson = biomarkerMaps.toJson(),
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
                            uploadTimestamp = pendingDocument.uploadTimestamp,
                            storagePath = storagePath,
                            analysis = analysis
                        )
                    )
                }
            } catch (e: CancellationException) {
                stagedDocument?.let { pending ->
                    withContext(NonCancellable + Dispatchers.IO) {
                        repository.addDocument(
                            pending.copy(
                                summary = "Analysis was canceled. The saved report is available in your report history.",
                                reviewStatus = "analysis_failed"
                            )
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                stagedDocument?.let { pending ->
                    runCatching {
                        repository.addDocument(
                            pending.copy(
                                summary = "Analysis did not finish. The report is saved on this device; upload it again to retry.",
                                reviewStatus = "analysis_failed"
                            )
                        )
                    }
                }
                Log.w(
                    "MedicalDocument",
                    "Local save or extraction failed (stage=${if (reportSavedLocally) "analysis" else "read"}, type=${e.javaClass.simpleName})."
                )
                _uiState.update {
                    it.copy(
                        documentUploadError = documentFailureMessage(e, reportSavedLocally)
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

    fun reviewSavedDocument(documentId: String) {
        viewModelScope.launch {
            try {
                val uid = activeUserId.value
                require(uid.isNotBlank() && FirebaseAuth.getInstance().currentUser?.uid == uid) {
                    "Sign in with the account that owns this report."
                }
                val document = repository.getDocument(uid, documentId)
                    ?: throw IllegalStateException("This report could not be found on this device.")
                require(document.reviewStatus == "pending_review") {
                    "This report does not have extracted values waiting for review."
                }
                val biomarkers = parseExtractedBiomarkers(document.extractedJson)
                _uiState.update {
                    it.copy(
                        isDocumentUploadOpen = true,
                        documentUploadError = null,
                        documentDraft = DocumentReviewDraft(
                            id = document.id,
                            fileName = document.fileName,
                            mimeType = document.fileType,
                            fileSizeBytes = document.fileSizeBytes,
                            uploadTimestamp = document.uploadTimestamp,
                            storagePath = document.storagePath,
                            analysis = DocumentExtractionResult(document.summary, biomarkers)
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(notificationMessage = e.message ?: "Could not reopen report values.") }
            }
        }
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
                        uploadTimestamp = draft.uploadTimestamp,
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
                    biomarker.toHealthRecord(draft.id, index, draft.uploadTimestamp)
                }
                if (records.isNotEmpty()) repository.addRecordsLocalFirst(records)
                _uiState.update {
                    it.copy(
                        isSavingDocumentReview = false,
                        documentDraft = null,
                        isDocumentUploadOpen = false,
                        notificationMessage = when {
                            records.isEmpty() -> "Report saved. Its extracted markers are available in report history but do not match a supported health metric."
                            records.size < draft.analysis.biomarkers.size -> "${records.size} supported metric value(s) saved. Other extracted markers remain in report history."
                            else -> "${records.size} health metric value(s) saved from the report. Account sync continues in the background."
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

    private fun parseExtractedBiomarkers(json: String): List<ExtractedBiomarker> {
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name").trim()
                val unit = item.optString("unit").trim()
                val value = item.optDouble("value", Double.NaN)
                if (name.isBlank() || unit.isBlank() || !value.isFinite()) continue
                val secondary = item.optDouble("secondaryValue", Double.NaN)
                val confidence = item.optDouble("confidence", Double.NaN)
                add(
                    ExtractedBiomarker(
                        name = name,
                        value = value,
                        secondaryValue = secondary.takeIf { it.isFinite() },
                        unit = unit,
                        referenceRange = item.optString("referenceRange").takeUnless { it.isBlank() || it == "null" },
                        collectionDate = item.optString("collectionDate").takeUnless { it.isBlank() || it == "null" },
                        confidence = confidence.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
                    )
                )
            }
        }
    }

    private suspend fun backfillVerifiedDocumentMetrics(userId: String) {
        val records = repository.getVerifiedDocuments(userId).flatMap { document ->
            parseExtractedBiomarkers(document.extractedJson).mapIndexedNotNull { index, biomarker ->
                biomarker.toHealthRecord(document.id, index, document.uploadTimestamp)
            }
        }
        if (records.isNotEmpty()) repository.addRecordsLocalFirst(records)
    }

    private fun ExtractedBiomarker.toHealthRecord(
        documentId: String,
        index: Int,
        fallbackTimestamp: Long = System.currentTimeMillis()
    ): HealthRecord? {
        val date = collectionDate?.let(::parseReportDate)
        val dateWasProvided = date != null
        val displayDate = date ?: Instant.ofEpochMilli(fallbackTimestamp.takeIf { it > 0L } ?: System.currentTimeMillis())
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        val timestamp = displayDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val normalized = name.lowercase(Locale.ROOT)
        val normalizedUnit = unit.trim().lowercase(Locale.ROOT).replace(" ", "")
        val activeCalories = listOf("active calorie", "calories burned", "calorie burn", "exercise calorie", "active energy", "exercise energy", "energy expenditure")
            .any(normalized::contains)
        val hydrationVolume = listOf("water intake", "water consumed", "water consumption", "fluid intake", "fluid consumed", "fluid consumption", "hydration")
            .any(normalized::contains)
        val type = when {
            ("glucose" in normalized || "blood sugar" in normalized) && unit.equals("mg/dl", true) -> HealthMetricType.BLOOD_GLUCOSE
            ("blood pressure" in normalized || "systolic" in normalized || "diastolic" in normalized) && unit.contains("mmhg", true) && secondaryValue != null -> HealthMetricType.BLOOD_PRESSURE
            ("heart rate" in normalized || "pulse" in normalized) && (normalizedUnit.contains("bpm") || normalizedUnit.contains("/min") || normalizedUnit.contains("beats/min")) -> HealthMetricType.HEART_RATE
            "weight" in normalized && unit.equals("kg", true) -> HealthMetricType.WEIGHT
            ("oxygen saturation" in normalized || "spo2" in normalized || "o2 saturation" in normalized || "peripheral oxygen saturation" in normalized) && normalizedUnit in setOf("%", "percent", "percentage") -> HealthMetricType.SPO2
            ("temperature" in normalized || "body temp" in normalized) && normalizedUnit in setOf("°c", "c", "celsius", "°f", "f", "fahrenheit") -> HealthMetricType.BODY_TEMP
            activeCalories && normalizedUnit in setOf("kcal", "kcal/day", "kcalories", "kilocalorie", "kilocalories", "calorie", "calories", "cal", "cal/day", "kj", "kj/day") -> HealthMetricType.CALORIES
            hydrationVolume && normalizedUnit in setOf("ml", "ml/day", "mlperday", "milliliter", "milliliters", "millilitre", "millilitres", "l", "l/day", "liter", "liters", "litre", "litres", "floz", "floz/day", "fluidoz", "fluidoz/day", "fluidounce", "fluidounces", "cup", "cups") -> HealthMetricType.HYDRATION
            else -> return null
        }
        if (!value.isFinite() || secondaryValue?.isFinite() == false) return null
        val normalizedValue = when {
            type == HealthMetricType.BODY_TEMP && normalizedUnit in setOf("°f", "f", "fahrenheit") -> (value - 32.0) * 5.0 / 9.0
            type == HealthMetricType.CALORIES && normalizedUnit in setOf("kj", "kj/day") -> value / 4.184
            type == HealthMetricType.HYDRATION && normalizedUnit in setOf("l", "l/day", "liter", "liters", "litre", "litres") -> value * 1000.0
            type == HealthMetricType.HYDRATION && normalizedUnit in setOf("floz", "floz/day", "fluidoz", "fluidoz/day", "fluidounce", "fluidounces") -> value * 29.5735
            type == HealthMetricType.HYDRATION && normalizedUnit in setOf("cup", "cups") -> value * 236.588
            else -> value
        }
        val recordNote = if (dateWasProvided) {
            "Reviewed result from $documentId · report date ${displayDate}"
        } else {
            "Reviewed result from $documentId · report date not provided; displayed by saved date ${displayDate}"
        }
        return HealthRecord(
            id = "document_${documentId}_$index",
            type = type,
            value = normalizedValue,
            secondaryValue = secondaryValue,
            unit = type.unit,
            timestamp = timestamp,
            source = DataSource.DOCUMENT_EXTRACTION,
            note = recordNote
        )
    }

    private fun parseReportDate(raw: String): LocalDate? {
        val value = raw.trim()
        runCatching { LocalDate.parse(value) }.getOrNull()?.let { return it }
        val formats = listOf(
            "d/M/uuuu", "dd/MM/uuuu", "M/d/uuuu", "MM/dd/uuuu",
            "d/M/uu", "dd/MM/uu", "M/d/uu", "MM/dd/uu",
            "d-M-uuuu", "dd-MM-uuuu", "d-MMM-uuuu", "d-MMMM-uuuu",
            "uuuu/M/d", "uuuu-MM-dd", "d MMM uuuu", "d MMMM uuuu",
            "MMM d, uuuu", "MMMM d, uuuu"
        )
        return formats.firstNotNullOfOrNull { pattern ->
            runCatching {
                LocalDate.parse(value, java.time.format.DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
            }.getOrNull()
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
