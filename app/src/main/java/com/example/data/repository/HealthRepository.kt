package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.example.ai.ChatMessage
import com.example.ai.ChatSyncStatus
import com.example.ai.MessageSender
import com.example.data.local.AppDatabase
import com.example.data.local.ChatMessageEntity
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.HealthDocumentEntity
import com.example.data.local.HealthRecordEntity
import com.example.data.local.PendingChatDeletionEntity
import com.example.data.local.SosHistoryEntity
import com.example.domain.model.*
import com.example.firebase.FirestoreSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

enum class HealthConnectSyncStatus {
    CONNECTED,
    SYNCING,
    WAITING,
    PERMISSION_REQUIRED,
    UNAVAILABLE,
    SYNC_ERROR
}

data class SyncEngineState(
    val status: HealthConnectSyncStatus = HealthConnectSyncStatus.WAITING,
    val lastSyncTime: Long? = null,
    val newRecordsCount: Int = 0,
    val changesToken: String = "",
    val grantedCategories: Set<HealthMetricType> = emptySet(),
    val message: String = "No health data available yet."
)

@OptIn(ExperimentalCoroutinesApi::class)
class HealthRepository(private val context: Context) {

    val db: AppDatabase by lazy {
        Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "healthmind_database.db"
        ).addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4).build()
    }

    private val recordDao = db.healthRecordDao()
    private val contactDao = db.emergencyContactDao()
    private val sosDao = db.sosHistoryDao()
    private val docDao = db.healthDocumentDao()

    private val activeUserId = MutableStateFlow(readSavedUserId())

    fun setActiveUser(userId: String) {
        activeUserId.value = userId
    }

    private fun currentUserId(): String = activeUserId.value

    // Local health data is partitioned by the signed-in Firebase UID.
    val recordsFlow: Flow<List<HealthRecord>> = activeUserId.flatMapLatest { uid ->
        recordDao.getAllRecords(uid)
    }.map { entities ->
        latestDailyManualCalories(entities.map { it.toDomain() })
    }

    val contactsFlow: Flow<List<EmergencyContact>> = activeUserId.flatMapLatest { uid ->
        contactDao.getContacts(uid)
    }.map { entities ->
        entities.map { EmergencyContact(it.id, it.name, it.phone, it.relationship, it.isPrimary) }
    }

    val sosHistoryFlow: Flow<List<SosHistoryEntity>> = activeUserId.flatMapLatest { uid ->
        sosDao.getHistory(uid)
    }

    val documentsFlow: Flow<List<UploadedDocument>> = activeUserId.flatMapLatest { uid ->
        docDao.getDocuments(uid)
    }.map { entities ->
        entities.map {
            UploadedDocument(
                id = it.id,
                fileName = it.fileName,
                fileType = it.fileType,
                uploadTimestamp = it.uploadTimestamp,
                extractedCount = it.extractedCount,
                summary = it.summary.ifBlank { "Extracted ${it.extractedCount} health markers" },
                storagePath = it.storagePath,
                reviewStatus = it.reviewStatus
            )
        }
    }

    suspend fun initializeSeedDataIfNeeded() = withContext(Dispatchers.IO) {
        // Enforce zero demo data: clean all tables for fresh user experience
        val uid = currentUserId()
        val hasCleaned = prefs.getBoolean("has_purged_demo_data_v2_$uid", false)
        if (!hasCleaned) {
            recordDao.clearAll(uid)
            sosDao.clearHistory(uid)
            prefs.edit().putBoolean("has_purged_demo_data_v2_$uid", true).apply()
        }
    }

    private val prefs = context.getSharedPreferences("healthmind_repo_prefs", Context.MODE_PRIVATE)
    private val firestoreSync = FirestoreSyncManager(context.applicationContext)
    private val cloudWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun readSavedUserId(): String {
        return context.getSharedPreferences("healthmind_auth_prefs", Context.MODE_PRIVATE)
            .getString("user_uid", "") ?: ""
    }

    suspend fun addRecord(record: HealthRecord) = withContext(Dispatchers.IO) {
        val uid = currentUserId()
        recordDao.insertRecord(record.toEntity(uid))
        if (uid.isNotEmpty()) {
            firestoreSync.syncHealthRecord(record, uid)
        }
    }

    /** Replaces a same-day manual daily total, such as active calories, instead of adding it. */
    suspend fun replaceManualDailyRecord(record: HealthRecord) = withContext(Dispatchers.IO) {
        require(record.source == DataSource.MANUAL_ENTRY) { "Only manual records can be replaced." }

        val uid = currentUserId()
        val zone = ZoneId.systemDefault()
        val day = java.time.Instant.ofEpochMilli(record.timestamp).atZone(zone).toLocalDate()
        val startTimestamp = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val endExclusiveTimestamp = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        db.withTransaction {
            recordDao.deleteRecordsForTypeSourceInRange(
                type = record.type.name,
                source = DataSource.MANUAL_ENTRY.name,
                startTimestamp = startTimestamp,
                endExclusiveTimestamp = endExclusiveTimestamp,
                userId = uid
            )
            recordDao.insertRecord(record.toEntity(uid))
        }

        if (uid.isNotEmpty()) {
            cloudWriteScope.launch {
                firestoreSync.replaceManualDailyRecord(record, startTimestamp, endExclusiveTimestamp, uid)
            }
        }
    }

    suspend fun addRecords(records: List<HealthRecord>) = withContext(Dispatchers.IO) {
        val uid = currentUserId()
        recordDao.insertRecords(records.map { it.toEntity(uid) })
        if (uid.isNotEmpty()) {
            firestoreSync.syncHealthRecordsBatch(records, uid)
        }
    }

    /** Saves locally first so document review never waits for a Firestore network round trip. */
    suspend fun addRecordsLocalFirst(records: List<HealthRecord>) = withContext(Dispatchers.IO) {
        if (records.isEmpty()) return@withContext
        val uid = currentUserId()
        val entities = records.map { it.toEntity(uid) }
        val existing = entities.chunked(400)
            .flatMap { chunk -> recordDao.getRecordsByIds(chunk.map { it.id }, uid) }
            .associateBy { it.id }
        val changedEntities = entities.filter { existing[it.id] != it }
        if (changedEntities.isEmpty()) return@withContext
        recordDao.insertRecords(changedEntities)
        if (uid.isNotEmpty()) {
            val changedIds = changedEntities.mapTo(mutableSetOf()) { it.id }
            val changedRecords = records.filter { record -> "$uid:${record.id}" in changedIds }
            cloudWriteScope.launch {
                firestoreSync.syncHealthRecordsBatch(changedRecords, uid)
            }
        }
    }

    /** Replaces cached Health Connect step rows in the queried range with deduplicated daily totals. */
    suspend fun replaceHealthConnectStepsSince(
        sinceTimestamp: Long,
        dailyTotals: List<HealthRecord>
    ) = withContext(Dispatchers.IO) {
        val uid = currentUserId()
        val incomingEntities = dailyTotals.map { it.toEntity(uid) }
        val existingEntities = recordDao.getRecordsForTypeSourceSince(
            HealthMetricType.STEPS.name,
            DataSource.HEALTH_CONNECT.name,
            sinceTimestamp,
            uid
        )
        if (existingEntities.toSet() == incomingEntities.toSet()) return@withContext

        db.withTransaction {
            recordDao.deleteRecordsForTypeSourceSince(
                HealthMetricType.STEPS.name,
                DataSource.HEALTH_CONNECT.name,
                sinceTimestamp,
                uid
            )
            if (incomingEntities.isNotEmpty()) {
                recordDao.insertRecords(incomingEntities)
            }
        }

        if (uid.isNotEmpty()) {
            val snapshot = dailyTotals.toList()
            cloudWriteScope.launch {
                firestoreSync.replaceHealthConnectStepsSince(sinceTimestamp, snapshot, uid)
            }
        }
    }

    /** Replaces interval-based Health Connect calorie rows with deduplicated daily totals. */
    suspend fun replaceHealthConnectCaloriesSince(
        sinceTimestamp: Long,
        dailyTotals: List<HealthRecord>
    ) = withContext(Dispatchers.IO) {
        val uid = currentUserId()
        val incomingEntities = dailyTotals.map { it.toEntity(uid) }
        val existingEntities = recordDao.getRecordsForTypeSourceSince(
            HealthMetricType.CALORIES.name,
            DataSource.HEALTH_CONNECT.name,
            sinceTimestamp,
            uid
        )
        if (existingEntities.toSet() == incomingEntities.toSet()) return@withContext

        db.withTransaction {
            recordDao.deleteRecordsForTypeSourceSince(
                HealthMetricType.CALORIES.name,
                DataSource.HEALTH_CONNECT.name,
                sinceTimestamp,
                uid
            )
            if (incomingEntities.isNotEmpty()) recordDao.insertRecords(incomingEntities)
        }

        if (uid.isNotEmpty()) {
            val snapshot = dailyTotals.toList()
            cloudWriteScope.launch {
                firestoreSync.replaceHealthConnectCaloriesSince(sinceTimestamp, snapshot, uid)
            }
        }
    }

    suspend fun addContact(contact: EmergencyContact) = withContext(Dispatchers.IO) {
        val entity = EmergencyContactEntity(
            id = contact.id.ifEmpty { UUID.randomUUID().toString() },
            name = contact.name,
            phone = contact.phone,
            relationship = contact.relationship,
            isPrimary = contact.isPrimary,
            userId = currentUserId()
        )
        contactDao.insertContact(entity)
        val uid = currentUserId()
        if (uid.isNotEmpty()) {
            firestoreSync.syncEmergencyContact(contact.copy(id = entity.id), uid)
        }
    }

    suspend fun deleteContact(id: String) = withContext(Dispatchers.IO) {
        val uid = currentUserId()
        contactDao.deleteContactById(id, uid)
        if (uid.isNotEmpty()) {
            firestoreSync.deleteEmergencyContact(id, uid)
        }
    }

    suspend fun addSosHistory(history: SosHistoryEntity) = withContext(Dispatchers.IO) {
        sosDao.insertHistory(history.copy(userId = currentUserId()))
    }

    suspend fun saveChatMessageLocally(
        userId: String,
        sessionId: String,
        message: ChatMessage,
        syncStatus: ChatSyncStatus
    ) = withContext(Dispatchers.IO) {
        require(userId.isNotBlank() && sessionId.isNotBlank())
        db.chatMessageDao().upsert(
            ChatMessageEntity(
                id = message.id,
                userId = userId,
                sessionId = sessionId,
                sender = message.sender.name,
                text = message.text,
                timestamp = message.timestamp,
                syncStatus = syncStatus.name
            )
        )
    }

    suspend fun setChatMessageSyncStatus(userId: String, messageId: String, status: ChatSyncStatus) =
        withContext(Dispatchers.IO) {
            db.chatMessageDao().setSyncStatus(userId, messageId, status.name)
        }

    suspend fun getLocalChatMessages(userId: String, sessionId: String): List<ChatMessage> =
        withContext(Dispatchers.IO) {
            db.chatMessageDao().getMessages(userId, sessionId).mapNotNull { entity ->
                val sender = runCatching { MessageSender.valueOf(entity.sender) }.getOrNull() ?: return@mapNotNull null
                ChatMessage(
                    id = entity.id,
                    sender = sender,
                    text = entity.text,
                    timestamp = entity.timestamp,
                    syncStatus = runCatching { ChatSyncStatus.valueOf(entity.syncStatus) }
                        .getOrDefault(ChatSyncStatus.FAILED)
                )
            }
        }

    suspend fun getPendingChatMessages(userId: String): List<Pair<String, ChatMessage>> =
        withContext(Dispatchers.IO) {
            db.chatMessageDao().getPendingMessages(userId).mapNotNull { entity ->
                val sender = runCatching { MessageSender.valueOf(entity.sender) }.getOrNull() ?: return@mapNotNull null
                entity.sessionId to ChatMessage(
                    id = entity.id,
                    sender = sender,
                    text = entity.text,
                    timestamp = entity.timestamp,
                    syncStatus = runCatching { ChatSyncStatus.valueOf(entity.syncStatus) }
                        .getOrDefault(ChatSyncStatus.FAILED)
                )
            }
        }

    suspend fun queueChatSessionDeletion(userId: String, sessionId: String) = withContext(Dispatchers.IO) {
        require(userId.isNotBlank() && sessionId.isNotBlank())
        db.withTransaction {
            db.chatMessageDao().queueSessionDeletion(
                PendingChatDeletionEntity(userId, sessionId, System.currentTimeMillis())
            )
            db.chatMessageDao().deleteSession(userId, sessionId)
        }
    }

    suspend fun getPendingChatSessionDeletions(userId: String): List<String> = withContext(Dispatchers.IO) {
        db.chatMessageDao().getPendingSessionDeletions(userId)
    }

    suspend fun isChatSessionDeletionPending(userId: String, sessionId: String): Boolean = withContext(Dispatchers.IO) {
        db.chatMessageDao().isSessionDeletionPending(userId, sessionId)
    }

    suspend fun completeChatSessionDeletion(userId: String, sessionId: String) = withContext(Dispatchers.IO) {
        db.chatMessageDao().completeSessionDeletion(userId, sessionId)
    }

    suspend fun deleteLocalChatMessages(userId: String, sessionId: String) = withContext(Dispatchers.IO) {
        db.chatMessageDao().deleteSession(userId, sessionId)
    }

    suspend fun addDocument(doc: HealthDocumentEntity) = withContext(Dispatchers.IO) {
        docDao.insertDocument(doc.copy(userId = currentUserId()))
    }

    suspend fun getVerifiedDocuments(userId: String): List<HealthDocumentEntity> = withContext(Dispatchers.IO) {
        docDao.getVerifiedDocuments(userId)
    }

    suspend fun getDocument(userId: String, documentId: String): HealthDocumentEntity? = withContext(Dispatchers.IO) {
        docDao.getDocument(userId, documentId)
    }

    suspend fun deleteDocument(id: String) = withContext(Dispatchers.IO) {
        val uid = currentUserId()
        recordDao.deleteDocumentRecords(uid, "$uid:document_$id")
        docDao.deleteDocument(id, currentUserId())
    }

    suspend fun calculatePersonalBaseline(metricType: HealthMetricType): PersonalBaseline = withContext(Dispatchers.IO) {
        val thirtyDaysAgo = System.currentTimeMillis() - (30L * 24 * 3600 * 1000L)
        val records = recordDao.getRecordsForTypeSince(metricType.name, thirtyDaysAgo, currentUserId())
            .filter { it.value.isFinite() && it.value >= 0.0 }
        val values = if (metricType == HealthMetricType.STEPS) {
            dailyStepTotalsByDate(records.map { it.toDomain() }, ZoneId.systemDefault()).values.map { it.toDouble() }
        } else {
            records.map { it.value }
        }

        if (values.size < 3) {
            return@withContext PersonalBaseline(
                metricType = metricType,
                averageValue = 0.0,
                standardDeviation = 0.0,
                sampleCount = values.size,
                status = MetricStatus.INSUFFICIENT_DATA,
                deviationPercentage = 0.0,
                explanation = if (values.isEmpty()) "No recorded data yet. Connect Health Connect to establish your personal baseline." else "Establishing baseline (${values.size}/3 valid days recorded)."
            )
        }

        val avg = values.average()
        val variance = values.map { (it - avg).pow(2) }.average()
        val stdDev = sqrt(variance)

        val latest = values.last()
        val diff = latest - avg
        val pct = if (avg != 0.0) (diff / avg) * 100.0 else 0.0

        val secondaryAvg = if (metricType.hasSecondaryValue) {
            records.mapNotNull { it.secondaryValue }.takeIf { it.isNotEmpty() }?.average()
        } else null

        val status = when {
            abs(pct) < 4.0 -> MetricStatus.STABLE
            metricType == HealthMetricType.STEPS && pct > 5.0 -> MetricStatus.IMPROVING
            metricType == HealthMetricType.SLEEP && pct > 5.0 -> MetricStatus.IMPROVING
            metricType == HealthMetricType.HEART_RATE && pct < -3.0 -> MetricStatus.IMPROVING
            metricType == HealthMetricType.WEIGHT && pct < -1.0 && pct > -5.0 -> MetricStatus.IMPROVING
            abs(pct) < 12.0 -> MetricStatus.CHANGING
            else -> MetricStatus.NEEDS_ATTENTION
        }

        val formattedDiff = String.format(Locale.US, "%+.1f", diff)
        val explanation = when (status) {
            MetricStatus.STABLE -> "Your recent average is ${String.format(Locale.US, "%.1f", avg)} ${metricType.unit}. This is consistent with your personal baseline."
            MetricStatus.IMPROVING -> "Positive progress detected: $formattedDiff ${metricType.unit} (${String.format(Locale.US, "%+.1f", pct)}%) compared to your 30-day baseline."
            MetricStatus.CHANGING -> "Notable variation observed: $formattedDiff ${metricType.unit} shift from your typical baseline (${String.format(Locale.US, "%.1f", avg)})."
            MetricStatus.NEEDS_ATTENTION -> "Significant deviation of $formattedDiff ${metricType.unit} (${String.format(Locale.US, "%+.1f", pct)}%) from your historical baseline. Worth observing."
            MetricStatus.INSUFFICIENT_DATA -> "Baseline establishing."
        }

        PersonalBaseline(
            metricType = metricType,
            averageValue = avg,
            secondaryAverage = secondaryAvg,
            standardDeviation = stdDev,
            sampleCount = values.size,
            status = status,
            deviationPercentage = pct,
            explanation = explanation
        )
    }

    /** Returns today's cached total from the same daily rows used by Activity. */
    suspend fun getTodayStepsTotalFromRecords(): Long = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val startOfDay = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.DAYS).toInstant().toEpochMilli()
        val records = recordDao.getRecordsForTypeSince(HealthMetricType.STEPS.name, startOfDay, currentUserId())
            .filter { it.source != DataSource.DOCUMENT_EXTRACTION.name && it.value.isFinite() && it.value >= 0.0 }
        val healthConnectTotals = records.filter { it.source == DataSource.HEALTH_CONNECT.name }
        val selected = if (healthConnectTotals.isNotEmpty()) {
            healthConnectTotals
        } else {
            records.filter { it.source == DataSource.MANUAL_ENTRY.name }.maxByOrNull { it.timestamp }?.let(::listOf).orEmpty()
        }
        selected.sumOf { it.value.toLong() }
    }

    suspend fun getHistoricalDataForChart(metricType: HealthMetricType, days: Int): List<Pair<Long, Double>> = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dayCount = days.coerceIn(1, 365)
        val firstDate = when (dayCount) {
            7 -> today.minusDays((today.dayOfWeek.value - 1).toLong())
            30 -> today.withDayOfMonth(1)
            else -> today.minusDays((dayCount - 1).toLong())
        }
        val start = firstDate.atStartOfDay(zone).toInstant()
        val entities = recordDao.getRecordsForTypeSince(
            metricType.name,
            start.toEpochMilli(),
            currentUserId()
        )
        val records = entities.asSequence()
            .map { it.toDomain() }
            .filter { it.value.isFinite() && it.value >= 0.0 }
            .filter {
                val date = java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate()
                !date.isBefore(firstDate) && !date.isAfter(today)
            }
            .toList()

        val dailyValues = when (metricType) {
            HealthMetricType.STEPS -> dailyStepTotalsByDate(records, zone).mapValues { it.value.toDouble() }
            HealthMetricType.CALORIES -> dailyActiveCaloriesByDate(records, zone)
            else ->
            records.groupBy { java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
                .mapValues { (_, sameDay) ->
                    when (metricType) {
                        HealthMetricType.SLEEP, HealthMetricType.HYDRATION -> sameDay.sumOf { it.value }
                        else -> sameDay.map { it.value }.average()
                    }
                }
        }

        dailyValues.entries.sortedBy { it.key }.map { (date, value) ->
            date.atStartOfDay(zone).toInstant().toEpochMilli() to value
        }
    }

    // "What Changed?" 7-day comparative analysis
    suspend fun getWhatChangedMetrics(): List<MetricTrend> = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val currentWeekStart = today.minusDays(6)
        val previousWeekStart = today.minusDays(13)
        val queryStart = previousWeekStart.atStartOfDay(zone).toInstant().toEpochMilli()

        val keyMetrics = listOf(
            HealthMetricType.STEPS,
            HealthMetricType.SLEEP,
            HealthMetricType.WEIGHT,
            HealthMetricType.HEART_RATE
        )

        keyMetrics.mapNotNull { type ->
            val allPast14 = recordDao.getRecordsForTypeSince(type.name, queryStart, currentUserId())
            if (allPast14.isEmpty()) {
                return@mapNotNull null
            }
            val validRecords = allPast14.map { it.toDomain() }
                .filter { it.value.isFinite() && it.value >= 0.0 }
            val dailyValues = if (type == HealthMetricType.STEPS) {
                dailyStepTotalsByDate(validRecords, zone).mapValues { it.value.toDouble() }
            } else {
                validRecords.groupBy { java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
                    .mapValues { (_, dayRecords) -> dayRecords.map { it.value }.average() }
            }
            val (thisWeek, lastWeek) = dailyValues.entries
                .partition { !it.key.isBefore(currentWeekStart) && !it.key.isAfter(today) }
                .let { (current, previous) ->
                    current.map { it.value } to previous
                        .filter { !it.key.isBefore(previousWeekStart) && it.key.isBefore(currentWeekStart) }
                        .map { it.value }
                }

            if (thisWeek.size < 3 || lastWeek.size < 3) {
                return@mapNotNull null
            }

            val curr = thisWeek.average()
            val prev = lastWeek.average()
            val diff = curr - prev
            val pct = if (prev != 0.0) (diff / prev) * 100.0 else 0.0

            val status = when {
                abs(pct) < 2.5 -> MetricStatus.STABLE
                (type == HealthMetricType.STEPS && pct > 0) || (type == HealthMetricType.SLEEP && pct > 0) -> MetricStatus.IMPROVING
                (type == HealthMetricType.HEART_RATE && pct < 0) -> MetricStatus.IMPROVING
                abs(pct) > 10.0 -> MetricStatus.NEEDS_ATTENTION
                else -> MetricStatus.CHANGING
            }

            val sign = if (pct >= 0) "+" else ""
            val summary = "${type.displayName}: $sign${String.format(Locale.US, "%.1f", pct)}% vs last week"

            MetricTrend(
                metricType = type,
                currentValue = curr,
                previousValue = prev,
                changePercentage = pct,
                status = status,
                summaryText = summary
            )
        }
    }
}

private fun HealthRecordEntity.toDomain(): HealthRecord {
    val metricType = try {
        HealthMetricType.valueOf(type)
    } catch (e: Exception) {
        HealthMetricType.STEPS
    }
    val src = try {
        DataSource.valueOf(source)
    } catch (e: Exception) {
        DataSource.HEALTH_CONNECT
    }
    return HealthRecord(
        id = id,
        type = metricType,
        value = value,
        secondaryValue = secondaryValue,
        unit = unit,
        timestamp = timestamp,
        source = src,
        note = note
    )
}

private fun HealthRecord.toEntity(userId: String): HealthRecordEntity {
    return HealthRecordEntity(
        id = (if (userId.isEmpty()) "" else "$userId:") + id.ifEmpty { UUID.randomUUID().toString() },
        type = type.name,
        value = value,
        secondaryValue = secondaryValue,
        unit = unit,
        timestamp = timestamp,
        source = source.name,
        note = note,
        userId = userId
    )
}
