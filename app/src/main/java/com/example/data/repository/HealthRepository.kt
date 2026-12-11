package com.example.data.repository

import android.content.Context
import androidx.room.Room
import com.example.data.local.AppDatabase
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.HealthDocumentEntity
import com.example.data.local.HealthRecordEntity
import com.example.data.local.SosHistoryEntity
import com.example.domain.model.*
import com.example.firebase.FirestoreSyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.ZoneId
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
    val lastSyncTime: Long = System.currentTimeMillis(),
    val newRecordsCount: Int = 0,
    val changesToken: String = "",
    val grantedCategories: Set<HealthMetricType> = emptySet(),
    val message: String = "No health data available yet."
)

class HealthRepository(private val context: Context) {

    val db: AppDatabase by lazy {
        Room.databaseBuilder(
            context.applicationContext,
            AppDatabase::class.java,
            "healthmind_database.db"
        ).fallbackToDestructiveMigration(dropAllTables = true).build()
    }

    private val recordDao = db.healthRecordDao()
    private val contactDao = db.emergencyContactDao()
    private val sosDao = db.sosHistoryDao()
    private val docDao = db.healthDocumentDao()

    // Flow of all records mapped to domain model
    val recordsFlow: Flow<List<HealthRecord>> = recordDao.getAllRecords().map { entities ->
        entities.map { it.toDomain() }
    }

    val contactsFlow: Flow<List<EmergencyContact>> = contactDao.getContacts().map { entities ->
        entities.map { EmergencyContact(it.id, it.name, it.phone, it.relationship, it.isPrimary) }
    }

    val sosHistoryFlow: Flow<List<SosHistoryEntity>> = sosDao.getHistory()

    val documentsFlow: Flow<List<UploadedDocument>> = docDao.getDocuments().map { entities ->
        entities.map {
            UploadedDocument(
                id = it.id,
                fileName = it.fileName,
                fileType = it.fileType,
                uploadTimestamp = it.uploadTimestamp,
                extractedCount = it.extractedCount,
                summary = "Extracted ${it.extractedCount} health markers"
            )
        }
    }

    suspend fun initializeSeedDataIfNeeded() = withContext(Dispatchers.IO) {
        // Enforce zero demo data: clean all tables for fresh user experience
        val hasCleaned = prefs.getBoolean("has_purged_demo_data_v2", false)
        if (!hasCleaned) {
            recordDao.clearAll()
            sosDao.clearHistory()
            prefs.edit().putBoolean("has_purged_demo_data_v2", true).apply()
        }
    }

    private val prefs = context.getSharedPreferences("healthmind_repo_prefs", Context.MODE_PRIVATE)
    private val firestoreSync = FirestoreSyncManager(context.applicationContext)

    private fun getCurrentUserId(): String {
        return context.getSharedPreferences("healthmind_auth_prefs", Context.MODE_PRIVATE)
            .getString("user_uid", "") ?: ""
    }

    suspend fun addRecord(record: HealthRecord) = withContext(Dispatchers.IO) {
        recordDao.insertRecord(record.toEntity())
        val uid = getCurrentUserId()
        if (uid.isNotEmpty()) {
            firestoreSync.syncHealthRecord(record, uid)
        }
    }

    suspend fun addRecords(records: List<HealthRecord>) = withContext(Dispatchers.IO) {
        recordDao.insertRecords(records.map { it.toEntity() })
        val uid = getCurrentUserId()
        if (uid.isNotEmpty()) {
            firestoreSync.syncHealthRecordsBatch(records, uid)
        }
    }

    suspend fun addContact(contact: EmergencyContact) = withContext(Dispatchers.IO) {
        val entity = EmergencyContactEntity(
            id = contact.id.ifEmpty { UUID.randomUUID().toString() },
            name = contact.name,
            phone = contact.phone,
            relationship = contact.relationship,
            isPrimary = contact.isPrimary
        )
        contactDao.insertContact(entity)
        val uid = getCurrentUserId()
        if (uid.isNotEmpty()) {
            firestoreSync.syncEmergencyContact(contact.copy(id = entity.id), uid)
        }
    }

    suspend fun deleteContact(id: String) = withContext(Dispatchers.IO) {
        contactDao.deleteContactById(id)
        val uid = getCurrentUserId()
        if (uid.isNotEmpty()) {
            firestoreSync.deleteEmergencyContact(id, uid)
        }
    }

    suspend fun addSosHistory(history: SosHistoryEntity) = withContext(Dispatchers.IO) {
        sosDao.insertHistory(history)
    }

    suspend fun addDocument(doc: HealthDocumentEntity) = withContext(Dispatchers.IO) {
        docDao.insertDocument(doc)
    }

    suspend fun calculatePersonalBaseline(metricType: HealthMetricType): PersonalBaseline = withContext(Dispatchers.IO) {
        val thirtyDaysAgo = System.currentTimeMillis() - (30L * 24 * 3600 * 1000L)
        val records = recordDao.getRecordsForTypeSince(metricType.name, thirtyDaysAgo)
            .filter { !it.value.isNaN() && !it.value.isInfinite() }

        if (records.size < 3) {
            return@withContext PersonalBaseline(
                metricType = metricType,
                averageValue = 0.0,
                standardDeviation = 0.0,
                sampleCount = records.size,
                status = MetricStatus.INSUFFICIENT_DATA,
                deviationPercentage = 0.0,
                explanation = if (records.isEmpty()) "No recorded data yet. Connect Health Connect to establish your personal baseline." else "Establishing baseline (${records.size}/3 records recorded)."
            )
        }

        val values = records.map { it.value }
        val avg = values.average()
        val variance = values.map { (it - avg).pow(2) }.average()
        val stdDev = sqrt(variance)

        val latest = records.last().value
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
            sampleCount = records.size,
            status = status,
            deviationPercentage = pct,
            explanation = explanation
        )
    }

    /** Sums step records logged since local midnight (Health Connect intervals only). */
    suspend fun getTodayStepsTotalFromRecords(): Long = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val startOfDay = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.DAYS).toInstant().toEpochMilli()
        val records = recordDao.getRecordsForTypeSince(HealthMetricType.STEPS.name, startOfDay)
        records
            .filter { it.source == DataSource.HEALTH_CONNECT.name }
            .sumOf { it.value.toLong() }
    }

    suspend fun getHistoricalDataForChart(metricType: HealthMetricType, days: Int): List<Pair<Long, Double>> = withContext(Dispatchers.IO) {
        val since = System.currentTimeMillis() - (days.toLong() * 24 * 3600 * 1000L)
        val entities = recordDao.getRecordsForTypeSince(metricType.name, since)
        entities.map { it.timestamp to it.value }
    }

    // "What Changed?" 7-day comparative analysis
    suspend fun getWhatChangedMetrics(): List<MetricTrend> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val sevenDaysAgo = now - 7L * 24 * 3600 * 1000L
        val fourteenDaysAgo = now - 14L * 24 * 3600 * 1000L

        val keyMetrics = listOf(
            HealthMetricType.STEPS,
            HealthMetricType.SLEEP,
            HealthMetricType.WEIGHT,
            HealthMetricType.HEART_RATE
        )

        keyMetrics.mapNotNull { type ->
            val allPast14 = recordDao.getRecordsForTypeSince(type.name, fourteenDaysAgo)
            if (allPast14.isEmpty()) {
                return@mapNotNull null
            }
            val thisWeek = allPast14.filter { it.timestamp >= sevenDaysAgo }.map { it.value }
            val lastWeek = allPast14.filter { it.timestamp < sevenDaysAgo }.map { it.value }

            if (thisWeek.isEmpty() && lastWeek.isEmpty()) {
                return@mapNotNull null
            }

            val curr = if (thisWeek.isNotEmpty()) thisWeek.average() else 0.0
            val prev = if (lastWeek.isNotEmpty()) lastWeek.average() else curr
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

private fun HealthRecord.toEntity(): HealthRecordEntity {
    return HealthRecordEntity(
        id = id.ifEmpty { UUID.randomUUID().toString() },
        type = type.name,
        value = value,
        secondaryValue = secondaryValue,
        unit = unit,
        timestamp = timestamp,
        source = source.name,
        note = note
    )
}
