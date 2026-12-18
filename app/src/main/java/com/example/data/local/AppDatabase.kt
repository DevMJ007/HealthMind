package com.example.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthRecordDao {
    @Query("SELECT * FROM health_records WHERE userId = :userId ORDER BY timestamp DESC")
    fun getAllRecords(userId: String): Flow<List<HealthRecordEntity>>

    @Query("SELECT * FROM health_records WHERE type = :type ORDER BY timestamp DESC")
    fun getRecordsByType(type: String): Flow<List<HealthRecordEntity>>

    @Query("SELECT * FROM health_records WHERE type = :type ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestRecordByType(type: String): HealthRecordEntity?

    @Query("SELECT * FROM health_records WHERE timestamp >= :sinceTimestamp ORDER BY timestamp DESC")
    suspend fun getRecordsSince(sinceTimestamp: Long): List<HealthRecordEntity>

    @Query("SELECT * FROM health_records WHERE userId = :userId AND type = :type AND timestamp >= :sinceTimestamp ORDER BY timestamp ASC")
    suspend fun getRecordsForTypeSince(type: String, sinceTimestamp: Long, userId: String): List<HealthRecordEntity>

    @Query("SELECT * FROM health_records WHERE userId = :userId AND type = :type AND source = :source AND timestamp >= :sinceTimestamp ORDER BY timestamp ASC")
    suspend fun getRecordsForTypeSourceSince(type: String, source: String, sinceTimestamp: Long, userId: String): List<HealthRecordEntity>

    @Query("SELECT * FROM health_records WHERE userId = :userId AND id IN (:ids)")
    suspend fun getRecordsByIds(ids: List<String>, userId: String): List<HealthRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: HealthRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecords(records: List<HealthRecordEntity>)

    @Query("DELETE FROM health_records WHERE id = :id")
    suspend fun deleteRecord(id: String)

    @Query("DELETE FROM health_records WHERE userId = :userId AND source = 'DOCUMENT_EXTRACTION' AND id LIKE :idPrefix || '%'")
    suspend fun deleteDocumentRecords(userId: String, idPrefix: String)

    @Query("DELETE FROM health_records WHERE userId = :userId AND type = :type AND source = :source AND timestamp >= :sinceTimestamp")
    suspend fun deleteRecordsForTypeSourceSince(type: String, source: String, sinceTimestamp: Long, userId: String)

    @Query("DELETE FROM health_records WHERE userId = :userId AND type = :type AND source = :source AND timestamp >= :startTimestamp AND timestamp < :endExclusiveTimestamp")
    suspend fun deleteRecordsForTypeSourceInRange(
        type: String,
        source: String,
        startTimestamp: Long,
        endExclusiveTimestamp: Long,
        userId: String
    )

    @Query("DELETE FROM health_records WHERE userId = :userId")
    suspend fun clearAll(userId: String)
}

@Dao
interface EmergencyContactDao {
    @Query("SELECT * FROM emergency_contacts WHERE userId = :userId ORDER BY isPrimary DESC, name ASC")
    fun getContacts(userId: String): Flow<List<EmergencyContactEntity>>

    @Query("SELECT * FROM emergency_contacts WHERE userId = :userId")
    suspend fun getContactsSync(userId: String): List<EmergencyContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: EmergencyContactEntity)

    @Delete
    suspend fun deleteContact(contact: EmergencyContactEntity)

    @Query("DELETE FROM emergency_contacts WHERE userId = :userId AND id = :id")
    suspend fun deleteContactById(id: String, userId: String)
}

@Dao
interface SosHistoryDao {
    @Query("SELECT * FROM sos_history WHERE userId = :userId ORDER BY startTime DESC")
    fun getHistory(userId: String): Flow<List<SosHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: SosHistoryEntity)

    @Query("DELETE FROM sos_history WHERE id = :id")
    suspend fun deleteHistory(id: String)

    @Query("DELETE FROM sos_history WHERE userId = :userId")
    suspend fun clearHistory(userId: String)
}

@Dao
interface HealthDocumentDao {
    @Query("SELECT * FROM health_documents WHERE userId = :userId ORDER BY uploadTimestamp DESC")
    fun getDocuments(userId: String): Flow<List<HealthDocumentEntity>>

    @Query("SELECT * FROM health_documents WHERE userId = :userId AND reviewStatus = 'verified' ORDER BY uploadTimestamp DESC")
    suspend fun getVerifiedDocuments(userId: String): List<HealthDocumentEntity>

    @Query("SELECT * FROM health_documents WHERE userId = :userId AND id = :documentId LIMIT 1")
    suspend fun getDocument(userId: String, documentId: String): HealthDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: HealthDocumentEntity)

    @Query("DELETE FROM health_documents WHERE id = :id AND userId = :userId")
    suspend fun deleteDocument(id: String, userId: String)
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages WHERE userId = :userId AND sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getMessages(userId: String, sessionId: String): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE userId = :userId AND syncStatus != 'SYNCED' ORDER BY timestamp ASC")
    suspend fun getPendingMessages(userId: String): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: ChatMessageEntity)

    @Query("UPDATE chat_messages SET syncStatus = :syncStatus WHERE userId = :userId AND id = :messageId")
    suspend fun setSyncStatus(userId: String, messageId: String, syncStatus: String)

    @Query("DELETE FROM chat_messages WHERE userId = :userId AND sessionId = :sessionId")
    suspend fun deleteSession(userId: String, sessionId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun queueSessionDeletion(deletion: PendingChatDeletionEntity)

    @Query("SELECT sessionId FROM pending_chat_deletions WHERE userId = :userId")
    suspend fun getPendingSessionDeletions(userId: String): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM pending_chat_deletions WHERE userId = :userId AND sessionId = :sessionId)")
    suspend fun isSessionDeletionPending(userId: String, sessionId: String): Boolean

    @Query("DELETE FROM pending_chat_deletions WHERE userId = :userId AND sessionId = :sessionId")
    suspend fun completeSessionDeletion(userId: String, sessionId: String)
}

@Database(
    entities = [
        HealthRecordEntity::class,
        EmergencyContactEntity::class,
        SosHistoryEntity::class,
        HealthDocumentEntity::class,
        ChatMessageEntity::class,
        PendingChatDeletionEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun healthRecordDao(): HealthRecordDao
    abstract fun emergencyContactDao(): EmergencyContactDao
    abstract fun sosHistoryDao(): SosHistoryDao
    abstract fun healthDocumentDao(): HealthDocumentDao
    abstract fun chatMessageDao(): ChatMessageDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE health_records ADD COLUMN userId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE emergency_contacts ADD COLUMN userId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE sos_history ADD COLUMN userId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE health_documents ADD COLUMN userId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE health_documents ADD COLUMN storagePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE health_documents ADD COLUMN summary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE health_documents ADD COLUMN extractedJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE health_documents ADD COLUMN fileSizeBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE health_documents ADD COLUMN reviewStatus TEXT NOT NULL DEFAULT 'pending_review'")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS chat_messages (" +
                        "id TEXT NOT NULL, userId TEXT NOT NULL, sessionId TEXT NOT NULL, " +
                        "sender TEXT NOT NULL, text TEXT NOT NULL, timestamp INTEGER NOT NULL, " +
                        "syncStatus TEXT NOT NULL, PRIMARY KEY(id))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chat_messages_userId_sessionId_timestamp ON chat_messages(userId, sessionId, timestamp)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS pending_chat_deletions (" +
                        "userId TEXT NOT NULL, sessionId TEXT NOT NULL, requestedAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(userId, sessionId))"
                )
            }
        }
    }
}
