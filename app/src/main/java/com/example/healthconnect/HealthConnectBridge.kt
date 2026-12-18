package com.example.healthconnect

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.example.domain.model.DataSource
import com.example.domain.model.HealthMetricType
import com.example.domain.model.HealthRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.Instant
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class OnboardingStep {
    WELCOME,
    HEALTH_CONNECT,
    NOTIFICATIONS,
    LOCATION,
    FINISHED
}

enum class PermissionStepStatus {
    GRANTED,
    NOT_GRANTED,
    UNAVAILABLE,
    SKIPPED
}

enum class HealthConnectAvailability {
    AVAILABLE,
    NOT_INSTALLED,
    NOT_SUPPORTED
}

enum class HealthConnectConnectionState {
    NOT_CONNECTED,
    CONNECTING,
    CONNECTED,
    PERMISSIONS_DENIED,
    DISCONNECTED
}

class HealthConnectBridge(private val context: Context) {

    companion object {
        private const val TAG = "HealthConnectBridge"

        /** Record types the app actually reads — do not request unused permissions. */
        val DEFAULT_SYNC_CATEGORIES: Set<HealthMetricType> = setOf(
            HealthMetricType.STEPS,
            HealthMetricType.SLEEP,
            HealthMetricType.HEART_RATE,
            HealthMetricType.WEIGHT,
            HealthMetricType.BLOOD_PRESSURE,
            HealthMetricType.BLOOD_GLUCOSE,
            HealthMetricType.SPO2,
            HealthMetricType.CALORIES
        )
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("healthmind_healthconnect_prefs", Context.MODE_PRIVATE)

    private val _connectionState = MutableStateFlow(HealthConnectConnectionState.NOT_CONNECTED)
    val connectionState: StateFlow<HealthConnectConnectionState> = _connectionState.asStateFlow()

    private val _grantedPermissions = MutableStateFlow<Set<HealthMetricType>>(emptySet())
    val grantedPermissions: StateFlow<Set<HealthMetricType>> = _grantedPermissions.asStateFlow()

    private val _lastSyncTimestamp = MutableStateFlow<Long?>(null)
    val lastSyncTimestamp: StateFlow<Long?> = _lastSyncTimestamp.asStateFlow()

    private val _lastSuccessfulSyncTimestamp = MutableStateFlow<Long?>(null)
    val lastSuccessfulSyncTimestamp: StateFlow<Long?> = _lastSuccessfulSyncTimestamp.asStateFlow()

    private val _onboardingStep = MutableStateFlow(OnboardingStep.WELCOME)
    val onboardingStep: StateFlow<OnboardingStep> = _onboardingStep.asStateFlow()

    private val _hasCompletedOnboarding = MutableStateFlow(prefs.getBoolean("has_completed_onboarding", false))
    val hasCompletedOnboardingFlow: StateFlow<Boolean> = _hasCompletedOnboarding.asStateFlow()

    private val _stepStatuses = MutableStateFlow<Map<OnboardingStep, PermissionStepStatus>>(emptyMap())
    val stepStatuses: StateFlow<Map<OnboardingStep, PermissionStepStatus>> = _stepStatuses.asStateFlow()

    val healthConnectClient: HealthConnectClient? by lazy {
        try {
            if (checkAvailability() == HealthConnectAvailability.AVAILABLE) {
                HealthConnectClient.getOrCreate(context)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "HealthConnectClient init skipped: ${e.message}")
            null
        }
    }

    init {
        val lastSuccess = prefs.getLong("last_successful_sync_time", 0L)
        if (lastSuccess > 0L) {
            _lastSuccessfulSyncTimestamp.value = lastSuccess
            _lastSyncTimestamp.value = prefs.getLong("last_sync_attempt_time", lastSuccess)
        }
        val savedStep = prefs.getString("onboarding_step", OnboardingStep.WELCOME.name)
        _onboardingStep.value = runCatching { OnboardingStep.valueOf(savedStep ?: OnboardingStep.WELCOME.name) }
            .getOrDefault(OnboardingStep.WELCOME)

        val savedStatuses = prefs.getStringSet("onboarding_step_statuses", emptySet()) ?: emptySet()
        _stepStatuses.value = savedStatuses.mapNotNull { entry ->
            val parts = entry.split(":")
            if (parts.size == 2) {
                runCatching {
                    OnboardingStep.valueOf(parts[0]) to PermissionStepStatus.valueOf(parts[1])
                }.getOrNull()
            } else null
        }.toMap()
    }

    fun checkAvailability(): HealthConnectAvailability {
        val sdkStatus = HealthConnectClient.getSdkStatus(context)
        return when (sdkStatus) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.NOT_INSTALLED
            HealthConnectClient.SDK_UNAVAILABLE -> {
                if (Build.VERSION.SDK_INT >= 34) HealthConnectAvailability.AVAILABLE
                else HealthConnectAvailability.NOT_SUPPORTED
            }
            else -> HealthConnectAvailability.NOT_SUPPORTED
        }
    }

    fun getAvailabilityState(): String = when (checkAvailability()) {
        HealthConnectAvailability.AVAILABLE -> "Available"
        HealthConnectAvailability.NOT_INSTALLED -> "Not installed"
        HealthConnectAvailability.NOT_SUPPORTED -> "Not supported"
    }

    fun createDownloadIntent(): Intent {
        val playStoreUri = Uri.parse(
            "market://details?id=com.google.android.apps.healthdata&url=healthconnect%3A%2F%2Fonboarding"
        )
        val webFallbackUri = Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata")
        val intent = Intent(Intent.ACTION_VIEW, playStoreUri).apply {
            setPackage("com.android.vending")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (intent.resolveActivity(context.packageManager) != null) {
            intent
        } else {
            Intent(Intent.ACTION_VIEW, webFallbackUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun getRequiredHealthPermissions(
        types: Set<HealthMetricType>,
        includeHistory: Boolean = false
    ): Set<String> {
        val permissions = mutableSetOf<String>()
        for (type in types) {
            when (type) {
                HealthMetricType.STEPS -> permissions.add(HealthPermission.getReadPermission(StepsRecord::class))
                HealthMetricType.HEART_RATE -> permissions.add(HealthPermission.getReadPermission(HeartRateRecord::class))
                HealthMetricType.SLEEP -> permissions.add(HealthPermission.getReadPermission(SleepSessionRecord::class))
                HealthMetricType.WEIGHT -> permissions.add(HealthPermission.getReadPermission(WeightRecord::class))
                HealthMetricType.BLOOD_PRESSURE -> permissions.add(HealthPermission.getReadPermission(BloodPressureRecord::class))
                HealthMetricType.BLOOD_GLUCOSE -> permissions.add(HealthPermission.getReadPermission(BloodGlucoseRecord::class))
                HealthMetricType.SPO2 -> permissions.add(HealthPermission.getReadPermission(OxygenSaturationRecord::class))
                HealthMetricType.CALORIES -> permissions.add(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class))
                else -> {}
            }
        }
        if (includeHistory) {
            permissions.add(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
        }
        return permissions
    }

    /** Return only permissions that Health Connect has not already granted. */
    suspend fun getMissingHealthPermissions(
        types: Set<HealthMetricType>,
        includeHistory: Boolean = false
    ): Set<String> = withContext(Dispatchers.IO) {
        val required = getRequiredHealthPermissions(types, includeHistory)
        val client = healthConnectClient ?: return@withContext required
        required - client.permissionController.getGrantedPermissions()
    }

    suspend fun hasHealthHistoryPermission(): Boolean = withContext(Dispatchers.IO) {
        val client = healthConnectClient ?: return@withContext false
        runCatching {
            HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in
                client.permissionController.getGrantedPermissions()
        }.getOrDefault(false)
    }

    fun categoriesFromGrantedPermissions(granted: Set<String>): Set<HealthMetricType> {
        val mapped = mutableSetOf<HealthMetricType>()
        for (type in DEFAULT_SYNC_CATEGORIES) {
            val required = getRecordReadPermissions(type)
            if (required.isNotEmpty() && granted.containsAll(required)) {
                mapped.add(type)
            }
        }
        return mapped
    }

    suspend fun refreshGrantedPermissionsFromPlatform(): Set<HealthMetricType> = withContext(Dispatchers.IO) {
        val client = healthConnectClient
        if (client == null) {
            _connectionState.value = HealthConnectConnectionState.NOT_CONNECTED
            return@withContext emptySet()
        }
        return@withContext try {
            val grantedStrings = client.permissionController.getGrantedPermissions()
            val categories = categoriesFromGrantedPermissions(grantedStrings)
            applyGrantedCategories(categories, persist = true)
            categories
        } catch (e: Exception) {
            Log.w(TAG, "Could not read granted permissions: ${e.message}")
            emptySet()
        }
    }

    private fun applyGrantedCategories(categories: Set<HealthMetricType>, persist: Boolean) {
        _grantedPermissions.value = categories
        _connectionState.value = when {
            categories.isEmpty() -> HealthConnectConnectionState.PERMISSIONS_DENIED
            else -> HealthConnectConnectionState.CONNECTED
        }
        if (persist) {
            prefs.edit()
                .putBoolean("is_connected", categories.isNotEmpty())
                .putStringSet("granted_categories", categories.map { it.name }.toSet())
                .apply()
        }
    }

    /**
     * Called after the Health Connect permission sheet returns.
     */
    suspend fun onPermissionsResult(grantedPermissionStrings: Set<String>): Set<HealthMetricType> {
        val categories = categoriesFromGrantedPermissions(grantedPermissionStrings)
        applyGrantedCategories(categories, persist = true)
        return categories
    }

    /** Legacy name used by setup dialog — forwards to permission refresh + categories. */
    fun authorizeCategories(categories: Set<HealthMetricType>) {
        applyGrantedCategories(categories, persist = true)
    }

    suspend fun synchronizeHealthRecords(recentOnly: Boolean = false): HealthSyncResult = withContext(Dispatchers.IO) {
        val attemptTime = System.currentTimeMillis()
        prefs.edit().putLong("last_sync_attempt_time", attemptTime).apply()
        _lastSyncTimestamp.value = attemptTime

        when (checkAvailability()) {
            HealthConnectAvailability.NOT_INSTALLED -> {
                return@withContext HealthSyncResult(
                    outcome = HealthSyncOutcome.UNAVAILABLE,
                    message = "Health Connect is not installed. Install it from the Play Store, then try again.",
                    lastAttemptTime = attemptTime
                )
            }
            HealthConnectAvailability.NOT_SUPPORTED -> {
                return@withContext HealthSyncResult(
                    outcome = HealthSyncOutcome.UNAVAILABLE,
                    message = "Health Connect is not supported on this device.",
                    lastAttemptTime = attemptTime
                )
            }
            HealthConnectAvailability.AVAILABLE -> { /* continue */ }
        }

        val client = healthConnectClient
            ?: return@withContext HealthSyncResult(
                outcome = HealthSyncOutcome.UNAVAILABLE,
                message = "Could not open Health Connect on this device.",
                lastAttemptTime = attemptTime
            )

        _connectionState.value = HealthConnectConnectionState.CONNECTING

        val grantedCategories = refreshGrantedPermissionsFromPlatform()
        if (grantedCategories.isEmpty()) {
            _connectionState.value = HealthConnectConnectionState.PERMISSIONS_DENIED
            return@withContext HealthSyncResult(
                outcome = HealthSyncOutcome.PERMISSION_REQUIRED,
                message = "Health Connect permission is required to read your records.",
                lastAttemptTime = attemptTime
            )
        }

        val records = mutableListOf<HealthRecord>()
        try {
            val zone = ZoneId.systemDefault()
            val endTime = Instant.now()
            val today = LocalDate.now(zone)
            val historyGranted = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in
                client.permissionController.getGrantedPermissions()
            // Foreground refreshes poll a short rolling window so they can run regularly
            // without rereading a year's worth of records. Explicit/manual refreshes retain
            // the full range available to the app, including history when granted.
            val canUseRecentWindow = recentOnly && _lastSuccessfulSyncTimestamp.value != null
            val startDate = if (canUseRecentWindow) {
                today.minusDays(6L)
            } else {
                today.minusDays(if (historyGranted) 364L else 29L)
            }
            val startTime = startDate.atStartOfDay(zone).toInstant()
            val timeFilter = TimeRangeFilter.between(startTime, endTime)

            if (grantedCategories.contains(HealthMetricType.STEPS)) {
                readSteps(
                    client,
                    startDate.atStartOfDay(),
                    LocalDateTime.now(zone),
                    records
                )
            }
            if (grantedCategories.contains(HealthMetricType.HEART_RATE)) {
                readHeartRate(client, timeFilter, records)
            }
            if (grantedCategories.contains(HealthMetricType.SLEEP)) {
                readSleep(client, timeFilter, records)
            }
            if (grantedCategories.contains(HealthMetricType.WEIGHT)) {
                readWeight(client, timeFilter, records)
            }
            if (grantedCategories.contains(HealthMetricType.BLOOD_PRESSURE)) {
                readBloodPressure(client, timeFilter, records)
            }
            if (grantedCategories.contains(HealthMetricType.BLOOD_GLUCOSE)) {
                readBloodGlucose(client, timeFilter, records)
            }
            if (grantedCategories.contains(HealthMetricType.SPO2)) {
                readSpo2(client, timeFilter, records)
            }
            if (grantedCategories.contains(HealthMetricType.CALORIES)) {
                readCalories(client, timeFilter, records)
            }

            if (BuildConfig.DEBUG) {
                val firstRecord = records.minByOrNull { it.timestamp }
                val latestRecord = records.maxByOrNull { it.timestamp }
                val sourceApps = records.asSequence()
                    .mapNotNull { it.note?.substringAfter("source=", it.note)?.takeIf(String::isNotBlank) }
                    .distinct()
                    .take(12)
                    .toList()
                Log.d(
                    TAG,
                    "sync diagnostics availability=AVAILABLE permissions=${grantedCategories.map { it.name }} " +
                        "queryTypes=${grantedCategories.map { it.name }} range=${startTime}..${endTime} " +
                        "returned=${records.size} first=${firstRecord?.timestamp} latest=${latestRecord?.timestamp} " +
                        "sourceApps=${sourceApps.ifEmpty { listOf("Health Connect aggregate; source app not exposed") }}"
                )
            }

            val successTime = System.currentTimeMillis()
            _lastSuccessfulSyncTimestamp.value = successTime
            _lastSyncTimestamp.value = successTime
            prefs.edit()
                .putLong("last_successful_sync_time", successTime)
                .putLong("last_sync_attempt_time", successTime)
                .apply()
            _connectionState.value = HealthConnectConnectionState.CONNECTED

            val outcome = if (records.isEmpty()) HealthSyncOutcome.NO_RECORDS else HealthSyncOutcome.SUCCESS
            val message = when (outcome) {
                HealthSyncOutcome.NO_RECORDS ->
                    "No Health Connect records found for the last 30 days. Connect a fitness app that writes to Health Connect."
                HealthSyncOutcome.SUCCESS ->
                    "Synced ${records.size} record(s) from Health Connect."
                else -> ""
            }

            HealthSyncResult(
                outcome = outcome,
                records = records,
                grantedCategories = grantedCategories,
                stepRangeStartTime = startTime.toEpochMilli().takeIf {
                    HealthMetricType.STEPS in grantedCategories
                },
                calorieRangeStartTime = startTime.toEpochMilli().takeIf {
                    HealthMetricType.CALORIES in grantedCategories
                },
                message = message,
                lastSuccessfulSyncTime = successTime,
                lastAttemptTime = attemptTime
            )
        } catch (e: SecurityException) {
            _connectionState.value = HealthConnectConnectionState.PERMISSIONS_DENIED
            HealthSyncResult(
                outcome = HealthSyncOutcome.PERMISSION_REQUIRED,
                message = "Health Connect permission was revoked. Grant access again in Settings.",
                lastAttemptTime = attemptTime
            )
        } catch (e: Exception) {
            Log.e(TAG, "Health Connect sync failed (${e.javaClass.simpleName}): ${e.message}")
            _connectionState.value = HealthConnectConnectionState.CONNECTED
            val detail = e.message?.replace(Regex("[\\r\\n\\t]+"), " ")?.take(150)
            val friendlyMessage = if (detail?.contains("offline", ignoreCase = true) == true) {
                "Health Connect is available, but your wearable has not published its latest data yet. Open the wearable app, let it finish syncing, then tap Refresh."
            } else {
                "Health Connect could not refresh right now (${e.javaClass.simpleName}). Your saved data is still available; tap Refresh to try again."
            }
            HealthSyncResult(
                outcome = HealthSyncOutcome.FAILED,
                message = friendlyMessage,
                lastAttemptTime = attemptTime,
                lastSuccessfulSyncTime = _lastSuccessfulSyncTimestamp.value
            )
        }
    }

    /** @deprecated Use [synchronizeHealthRecords] — kept for callers being migrated. */
    suspend fun fetchHealthConnectRecords(): List<HealthRecord> {
        return synchronizeHealthRecords().records
    }

    suspend fun fetchTodayStepsFromHealthConnect(): Long = withContext(Dispatchers.IO) {
        val client = healthConnectClient ?: return@withContext 0L
        val granted = refreshGrantedPermissionsFromPlatform()
        if (!granted.contains(HealthMetricType.STEPS)) return@withContext 0L

        val zone = ZoneId.systemDefault()
        val startOfDay = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.DAYS).toInstant()
        val end = Instant.now()
        val timeFilter = TimeRangeFilter.between(startOfDay, end)
        try {
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = timeFilter
                )
            )[StepsRecord.COUNT_TOTAL] ?: 0L
        } catch (e: Exception) {
            Log.w(TAG, "Today's steps read failed: ${e.message}")
            0L
        }
    }

    /** Returns Health Connect's deduplicated step totals for each local clock hour today. */
    suspend fun fetchTodayHourlySteps(): List<Long> = withContext(Dispatchers.IO) {
        val emptyHours = List(24) { 0L }
        val client = healthConnectClient ?: return@withContext emptyList()
        val granted = refreshGrantedPermissionsFromPlatform()
        if (HealthMetricType.STEPS !in granted) return@withContext emptyList()

        val zone = ZoneId.systemDefault()
        val startOfDay = LocalDate.now(zone).atStartOfDay(zone).toInstant()
        val now = Instant.now()
        if (!now.isAfter(startOfDay)) return@withContext emptyHours
        try {
            val buckets = client.aggregateGroupByDuration(
                AggregateGroupByDurationRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startOfDay, now),
                    timeRangeSlicer = Duration.ofHours(1)
                )
            )
            val hourlyTotals = MutableList(24) { 0L }
            buckets.forEach { bucket ->
                val hour = bucket.startTime.atZone(zone).hour
                val steps = bucket.result[StepsRecord.COUNT_TOTAL] ?: 0L
                if (hour in hourlyTotals.indices) hourlyTotals[hour] = steps.coerceAtLeast(0L)
            }
            hourlyTotals
        } catch (e: SecurityException) {
            Log.w(TAG, "Hourly step permission was revoked: ${e.message}")
            emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Hourly steps read failed: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    private suspend fun readSteps(
        client: HealthConnectClient,
        startTime: LocalDateTime,
        endTime: LocalDateTime,
        out: MutableList<HealthRecord>
    ) {
        val dailyTotals = client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
                timeRangeSlicer = Period.ofDays(1)
            )
        )
        for (bucket in dailyTotals) {
            val total = bucket.result[StepsRecord.COUNT_TOTAL] ?: continue
            if (total <= 0L) continue
            val dayStart = bucket.startTime.atZone(ZoneId.systemDefault())
                .toLocalDate()
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
            out.add(
                HealthRecord(
                    id = "hc_steps_day_${dayStart.toEpochMilli()}",
                    type = HealthMetricType.STEPS,
                    value = total.toDouble(),
                    unit = "steps",
                    timestamp = dayStart.toEpochMilli(),
                    source = DataSource.HEALTH_CONNECT,
                    note = "Health Connect daily aggregate"
                )
            )
        }
    }

    private suspend fun readHeartRate(
        client: HealthConnectClient,
        timeFilter: TimeRangeFilter,
        out: MutableList<HealthRecord>
    ) {
        for (record in readAllRecords(client, HeartRateRecord::class, timeFilter)) {
            val stableRecordId = record.metadata.id.ifEmpty { record.startTime.toEpochMilli().toString() }
            record.samples.forEachIndexed { sampleIndex, sample ->
                val bpm = sample.beatsPerMinute.toDouble()
                if (!bpm.isFinite() || bpm <= 0.0) return@forEachIndexed
                out.add(
                    HealthRecord(
                        // Keep sample zero's former id so a refresh updates the old row
                        // instead of leaving a duplicate first reading behind.
                        id = if (sampleIndex == 0) "hc_hr_$stableRecordId" else "hc_hr_${stableRecordId}_$sampleIndex",
                        type = HealthMetricType.HEART_RATE,
                        value = bpm,
                        unit = "bpm",
                        timestamp = sample.time.toEpochMilli(),
                        source = DataSource.HEALTH_CONNECT,
                        note = record.metadata.dataOrigin.packageName
                    )
                )
            }
        }
    }

    private suspend fun readSleep(
        client: HealthConnectClient,
        timeFilter: TimeRangeFilter,
        out: MutableList<HealthRecord>
    ) {
        for (record in readAllRecords(client, SleepSessionRecord::class, timeFilter)) {
            val durationMinutes = ChronoUnit.MINUTES.between(record.startTime, record.endTime)
            val stageMinutes = record.stages.groupBy { it.stage }.mapValues { (_, stages) ->
                stages.sumOf { ChronoUnit.MINUTES.between(it.startTime, it.endTime) }
            }
            val stageDetails = stageMinutes.entries.joinToString(";") { (stage, minutes) ->
                "stage_${stage}_minutes=$minutes"
            }
            out.add(
                HealthRecord(
                    id = "hc_sleep_${record.metadata.id.ifEmpty { UUID.randomUUID().toString() }}",
                    type = HealthMetricType.SLEEP,
                    value = durationMinutes / 60.0,
                    unit = "hrs",
                    timestamp = record.startTime.toEpochMilli(),
                    source = DataSource.HEALTH_CONNECT,
                    note = listOfNotNull(
                        "source=${record.metadata.dataOrigin.packageName}",
                        record.title?.let { "title=$it" },
                        stageDetails.takeIf { it.isNotBlank() }
                    ).joinToString(";").ifBlank { "Sleep session" }
                )
            )
        }
    }

    private suspend fun readWeight(
        client: HealthConnectClient,
        timeFilter: TimeRangeFilter,
        out: MutableList<HealthRecord>
    ) {
        for (record in readAllRecords(client, WeightRecord::class, timeFilter)) {
            out.add(
                HealthRecord(
                    id = "hc_weight_${record.metadata.id.ifEmpty { UUID.randomUUID().toString() }}",
                    type = HealthMetricType.WEIGHT,
                    value = record.weight.inKilograms,
                    unit = "kg",
                    timestamp = record.time.toEpochMilli(),
                    source = DataSource.HEALTH_CONNECT,
                    note = record.metadata.dataOrigin.packageName
                )
            )
        }
    }

    private suspend fun readBloodPressure(
        client: HealthConnectClient,
        timeFilter: TimeRangeFilter,
        out: MutableList<HealthRecord>
    ) {
        for (record in readAllRecords(client, BloodPressureRecord::class, timeFilter)) {
            out.add(
                HealthRecord(
                    id = "hc_bp_${record.metadata.id.ifEmpty { UUID.randomUUID().toString() }}",
                    type = HealthMetricType.BLOOD_PRESSURE,
                    value = record.systolic.inMillimetersOfMercury,
                    secondaryValue = record.diastolic.inMillimetersOfMercury,
                    unit = "mmHg",
                    timestamp = record.time.toEpochMilli(),
                    source = DataSource.HEALTH_CONNECT,
                    note = record.metadata.dataOrigin.packageName
                )
            )
        }
    }

    fun hasCompletedOnboarding(): Boolean = _hasCompletedOnboarding.value

    fun setOnboardingStep(step: OnboardingStep) {
        _onboardingStep.value = step
        prefs.edit().putString("onboarding_step", step.name).apply()
    }

    fun recordStepStatus(step: OnboardingStep, status: PermissionStepStatus) {
        val updated = _stepStatuses.value.toMutableMap()
        updated[step] = status
        _stepStatuses.value = updated
        val serialized = updated.map { "${it.key.name}:${it.value.name}" }.toSet()
        prefs.edit().putStringSet("onboarding_step_statuses", serialized).apply()
    }

    fun advanceOnboardingStep() {
        val next = when (_onboardingStep.value) {
            OnboardingStep.WELCOME -> OnboardingStep.HEALTH_CONNECT
            OnboardingStep.HEALTH_CONNECT -> OnboardingStep.NOTIFICATIONS
            OnboardingStep.NOTIFICATIONS -> OnboardingStep.LOCATION
            OnboardingStep.LOCATION -> OnboardingStep.FINISHED
            OnboardingStep.FINISHED -> OnboardingStep.FINISHED
        }
        setOnboardingStep(next)
    }

    fun completeOnboarding() {
        prefs.edit().putBoolean("has_completed_onboarding", true).apply()
        _hasCompletedOnboarding.value = true
        setOnboardingStep(OnboardingStep.FINISHED)
    }

    fun disconnect() {
        _connectionState.value = HealthConnectConnectionState.DISCONNECTED
        _grantedPermissions.value = emptySet()
        _lastSyncTimestamp.value = null
        prefs.edit()
            .putBoolean("is_connected", false)
            .remove("granted_categories")
            .apply()
    }

    fun recordSyncCompleted(successful: Boolean) {
        val now = System.currentTimeMillis()
        if (successful) {
            _lastSuccessfulSyncTimestamp.value = now
            prefs.edit().putLong("last_successful_sync_time", now).apply()
        }
        _lastSyncTimestamp.value = now
        prefs.edit().putLong("last_sync_attempt_time", now).apply()
    }

    private suspend fun readBloodGlucose(
        client: HealthConnectClient,
        timeFilter: TimeRangeFilter,
        out: MutableList<HealthRecord>
    ) {
        for (record in readAllRecords(client, BloodGlucoseRecord::class, timeFilter)) {
            out.add(
                HealthRecord(
                    id = "hc_glu_${record.metadata.id.ifEmpty { UUID.randomUUID().toString() }}",
                    type = HealthMetricType.BLOOD_GLUCOSE,
                    value = record.level.inMilligramsPerDeciliter,
                    unit = "mg/dL",
                    timestamp = record.time.toEpochMilli(),
                    source = DataSource.HEALTH_CONNECT,
                    note = record.metadata.dataOrigin.packageName
                )
            )
        }
    }

    private suspend fun readSpo2(
        client: HealthConnectClient,
        timeFilter: TimeRangeFilter,
        out: MutableList<HealthRecord>
    ) {
        for (record in readAllRecords(client, OxygenSaturationRecord::class, timeFilter)) {
            out.add(
                HealthRecord(
                    id = "hc_spo2_${record.metadata.id.ifEmpty { UUID.randomUUID().toString() }}",
                    type = HealthMetricType.SPO2,
                    value = record.percentage.value,
                    unit = "%",
                    timestamp = record.time.toEpochMilli(),
                    source = DataSource.HEALTH_CONNECT,
                    note = record.metadata.dataOrigin.packageName
                )
            )
        }
    }

    private suspend fun readCalories(
        client: HealthConnectClient,
        timeFilter: TimeRangeFilter,
        out: MutableList<HealthRecord>
    ) {
        val zone = ZoneId.systemDefault()
        val dailyTotals = client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL),
                timeRangeFilter = timeFilter,
                timeRangeSlicer = Period.ofDays(1)
            )
        )
        for (bucket in dailyTotals) {
            val calories = bucket.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]
                ?.inKilocalories ?: continue
            if (!calories.isFinite() || calories <= 0.0) continue
            val date = bucket.startTime.toLocalDate()
            val dayStart = date.atStartOfDay(zone).toInstant()
            out.add(
                HealthRecord(
                    id = "hc_cal_day_${dayStart.toEpochMilli()}",
                    type = HealthMetricType.CALORIES,
                    value = calories,
                    unit = HealthMetricType.CALORIES.unit,
                    timestamp = dayStart.toEpochMilli(),
                    source = DataSource.HEALTH_CONNECT,
                    note = "Health Connect daily active-calorie aggregate"
                )
            )
        }
    }

    private fun getRecordReadPermissions(type: HealthMetricType): Set<String> = when (type) {
        HealthMetricType.STEPS -> setOf(HealthPermission.getReadPermission(StepsRecord::class))
        HealthMetricType.HEART_RATE -> setOf(HealthPermission.getReadPermission(HeartRateRecord::class))
        HealthMetricType.SLEEP -> setOf(HealthPermission.getReadPermission(SleepSessionRecord::class))
        HealthMetricType.WEIGHT -> setOf(HealthPermission.getReadPermission(WeightRecord::class))
        HealthMetricType.BLOOD_PRESSURE -> setOf(HealthPermission.getReadPermission(BloodPressureRecord::class))
        HealthMetricType.BLOOD_GLUCOSE -> setOf(HealthPermission.getReadPermission(BloodGlucoseRecord::class))
        HealthMetricType.SPO2 -> setOf(HealthPermission.getReadPermission(OxygenSaturationRecord::class))
        HealthMetricType.CALORIES -> setOf(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class))
        else -> emptySet()
    }

    private suspend fun <T : Record> readAllRecords(
        client: HealthConnectClient,
        recordType: kotlin.reflect.KClass<T>,
        timeFilter: TimeRangeFilter
    ): List<T> {
        val allRecords = mutableListOf<T>()
        val seenTokens = mutableSetOf<String>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = timeFilter,
                    pageToken = pageToken
                )
            )
            allRecords.addAll(response.records)
            pageToken = response.pageToken?.takeIf { it.isNotEmpty() && seenTokens.add(it) }
        } while (pageToken != null)
        return allRecords
    }
}
