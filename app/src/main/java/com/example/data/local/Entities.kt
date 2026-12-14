package com.example.data.local

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey
import androidx.room.Index
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.example.domain.model.DataSource
import com.example.domain.model.HealthMetricType

@Entity(tableName = "health_records")
data class HealthRecordEntity(
    @PrimaryKey
    val id: String,
    val type: String,
    val value: Double,
    val secondaryValue: Double?,
    val unit: String,
    val timestamp: Long,
    val source: String,
    val note: String?,
    @ColumnInfo(defaultValue = "''") val userId: String = ""
)

@Entity(tableName = "emergency_contacts")
data class EmergencyContactEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val phone: String,
    val relationship: String,
    val isPrimary: Boolean,
    @ColumnInfo(defaultValue = "''") val userId: String = ""
)

@Entity(tableName = "sos_history")
data class SosHistoryEntity(
    @PrimaryKey
    val id: String,
    val startTime: Long,
    val endTime: Long,
    val lastLatitude: Double,
    val lastLongitude: Double,
    val contactsNotifiedCount: Int,
    val trackingUrl: String,
    @ColumnInfo(defaultValue = "''") val userId: String = ""
)

@Entity(tableName = "health_documents")
data class HealthDocumentEntity(
    @PrimaryKey
    val id: String,
    val fileName: String,
    val fileType: String,
    val uploadTimestamp: Long,
    val extractedCount: Int,
    val rawContent: String,
    @ColumnInfo(defaultValue = "''") val userId: String = "",
    @ColumnInfo(defaultValue = "''") val storagePath: String = "",
    @ColumnInfo(defaultValue = "''") val summary: String = "",
    @ColumnInfo(defaultValue = "'[]'") val extractedJson: String = "[]",
    @ColumnInfo(defaultValue = "0") val fileSizeBytes: Long = 0L,
    @ColumnInfo(defaultValue = "'pending_review'") val reviewStatus: String = "pending_review"
)

@Entity(
    tableName = "chat_messages",
    indices = [Index(value = ["userId", "sessionId", "timestamp"])]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val sessionId: String,
    val sender: String,
    val text: String,
    val timestamp: Long,
    val syncStatus: String
)

@Entity(tableName = "pending_chat_deletions", primaryKeys = ["userId", "sessionId"])
data class PendingChatDeletionEntity(
    val userId: String,
    val sessionId: String,
    val requestedAt: Long
)
