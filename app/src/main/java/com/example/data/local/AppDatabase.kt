package com.example.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthRecordDao {
    @Query("SELECT * FROM health_records ORDER BY timestamp DESC")
    fun getAllRecords(): Flow<List<HealthRecordEntity>>

    @Query("SELECT * FROM health_records WHERE type = :type ORDER BY timestamp DESC")
    fun getRecordsByType(type: String): Flow<List<HealthRecordEntity>>

    @Query("SELECT * FROM health_records WHERE type = :type ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestRecordByType(type: String): HealthRecordEntity?

    @Query("SELECT * FROM health_records WHERE timestamp >= :sinceTimestamp ORDER BY timestamp DESC")
    suspend fun getRecordsSince(sinceTimestamp: Long): List<HealthRecordEntity>

    @Query("SELECT * FROM health_records WHERE type = :type AND timestamp >= :sinceTimestamp ORDER BY timestamp ASC")
    suspend fun getRecordsForTypeSince(type: String, sinceTimestamp: Long): List<HealthRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: HealthRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecords(records: List<HealthRecordEntity>)

    @Query("DELETE FROM health_records WHERE id = :id")
    suspend fun deleteRecord(id: String)

    @Query("DELETE FROM health_records")
    suspend fun clearAll()
}

@Dao
interface EmergencyContactDao {
    @Query("SELECT * FROM emergency_contacts ORDER BY isPrimary DESC, name ASC")
    fun getContacts(): Flow<List<EmergencyContactEntity>>

    @Query("SELECT * FROM emergency_contacts")
    suspend fun getContactsSync(): List<EmergencyContactEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: EmergencyContactEntity)

    @Delete
    suspend fun deleteContact(contact: EmergencyContactEntity)

    @Query("DELETE FROM emergency_contacts WHERE id = :id")
    suspend fun deleteContactById(id: String)
}

@Dao
interface SosHistoryDao {
    @Query("SELECT * FROM sos_history ORDER BY startTime DESC")
    fun getHistory(): Flow<List<SosHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: SosHistoryEntity)

    @Query("DELETE FROM sos_history WHERE id = :id")
    suspend fun deleteHistory(id: String)

    @Query("DELETE FROM sos_history")
    suspend fun clearHistory()
}

@Dao
interface HealthDocumentDao {
    @Query("SELECT * FROM health_documents ORDER BY uploadTimestamp DESC")
    fun getDocuments(): Flow<List<HealthDocumentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: HealthDocumentEntity)

    @Query("DELETE FROM health_documents WHERE id = :id")
    suspend fun deleteDocument(id: String)
}

@Database(
    entities = [
        HealthRecordEntity::class,
        EmergencyContactEntity::class,
        SosHistoryEntity::class,
        HealthDocumentEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun healthRecordDao(): HealthRecordDao
    abstract fun emergencyContactDao(): EmergencyContactDao
    abstract fun sosHistoryDao(): SosHistoryDao
    abstract fun healthDocumentDao(): HealthDocumentDao
}
