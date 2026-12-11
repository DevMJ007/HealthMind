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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: HealthDocumentEntity)

    @Query("DELETE FROM health_documents WHERE id = :id AND userId = :userId")
    suspend fun deleteDocument(id: String, userId: String)
}

@Database(
    entities = [
        HealthRecordEntity::class,
        EmergencyContactEntity::class,
        SosHistoryEntity::class,
        HealthDocumentEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun healthRecordDao(): HealthRecordDao
    abstract fun emergencyContactDao(): EmergencyContactDao
    abstract fun sosHistoryDao(): SosHistoryDao
    abstract fun healthDocumentDao(): HealthDocumentDao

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
    }
}
