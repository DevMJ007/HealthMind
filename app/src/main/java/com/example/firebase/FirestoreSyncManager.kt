package com.example.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.example.auth.UserProfile
import com.example.ai.ChatMessage
import com.example.ai.ChatSessionSummary
import com.example.ai.MessageSender
import com.example.data.settings.HealthGoals
import com.example.domain.model.DataSource
import com.example.domain.model.EmergencyContact
import com.example.domain.model.HealthMetricType
import com.example.domain.model.HealthRecord
import com.example.domain.model.SosSession
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

private const val TAG = "FirestoreSyncManager"

class FirestoreSyncManager(private val context: Context) {

    // Resolves database ID from string resources
    val firestore: FirebaseFirestore by lazy {
        val dbId = context.getString(R.string.firestore_database_id)
        FirebaseFirestore.getInstance(dbId)
    }

    private var recordsListener: ListenerRegistration? = null
    private var contactsListener: ListenerRegistration? = null

    suspend fun loadHealthGoals(userId: String): HealthGoals? {
        if (userId.isBlank()) return null
        val snapshot = firestore.collection("users").document(userId)
            .collection("settings").document("health_goals").get().await()
        if (!snapshot.exists()) return null
        fun number(field: String, default: Float): Float =
            (snapshot.getDouble(field)?.toFloat() ?: default).takeIf { it.isFinite() && it > 0f } ?: default
        return HealthGoals(
            dailySteps = number("dailySteps", 10000f),
            sleepHours = number("sleepHours", 8f),
            hydrationMl = number("hydrationMl", 2500f)
        )
    }

    suspend fun saveHealthGoals(userId: String, goals: HealthGoals) {
        if (userId.isBlank()) return
        firestore.collection("users").document(userId)
            .collection("settings").document("health_goals")
            .set(
                mapOf(
                    "dailySteps" to goals.dailySteps.toDouble(),
                    "sleepHours" to goals.sleepHours.toDouble(),
                    "hydrationMl" to goals.hydrationMl.toDouble(),
                    "updatedAt" to System.currentTimeMillis()
                ),
                SetOptions.merge()
            ).await()
    }

    suspend fun saveMedicalDocument(userId: String, documentId: String, data: Map<String, Any?>) {
        require(userId.isNotBlank() && documentId.isNotBlank())
        firestore.collection("users").document(userId)
            .collection("medical_documents").document(documentId)
            .set(data, SetOptions.merge()).await()
    }

    suspend fun deleteMedicalDocument(userId: String, documentId: String) {
        if (userId.isBlank() || documentId.isBlank()) return
        firestore.collection("users").document(userId)
            .collection("medical_documents").document(documentId).delete().await()
    }

    suspend fun deleteDocumentMedicalRecords(userId: String, documentId: String) {
        if (userId.isBlank() || documentId.isBlank()) return
        val collection = firestore.collection("users").document(userId).collection("health_records")
        val documents = collection.whereEqualTo("note", "Reviewed result from $documentId")
            .get().await().documents
            .filter { it.getString("source") == DataSource.DOCUMENT_EXTRACTION.name }
        documents.chunked(400).forEach { chunk ->
            val batch = firestore.batch()
            chunk.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
    }

    suspend fun saveChatMessage(userId: String, sessionId: String, title: String, message: ChatMessage) {
        if (userId.isBlank()) return
        require(sessionId.isNotBlank() && message.text.length <= 12_000)
        check(FirebaseAuth.getInstance().currentUser?.uid == userId) {
            "The signed-in Firebase account changed before chat history sync."
        }
        val session = firestore.collection("users").document(userId)
            .collection("chat_sessions").document(sessionId)
        val batch = firestore.batch()
        batch.set(
            session,
            mapOf(
                "id" to sessionId,
                "userId" to userId,
                "title" to title.take(80),
                "updatedAt" to message.timestamp,
                "updatedAtServer" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        )
        batch.set(
            session.collection("messages").document(message.id),
            mapOf(
                "id" to message.id,
                "userId" to userId,
                "sender" to message.sender.name,
                "text" to message.text,
                "timestamp" to message.timestamp,
                "createdAtServer" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        )
        batch.commit().await()
    }

    suspend fun getChatSessions(userId: String): List<ChatSessionSummary> {
        if (userId.isBlank()) return emptyList()
        return firestore.collection("users").document(userId)
            .collection("chat_sessions").orderBy("updatedAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
            .limit(30).get().await().documents.mapNotNull { document ->
                val id = document.id
                val title = document.getString("title") ?: return@mapNotNull null
                ChatSessionSummary(id, title, document.getLong("updatedAt") ?: 0L)
            }
    }

    suspend fun getChatMessages(userId: String, sessionId: String): List<ChatMessage> {
        if (userId.isBlank() || sessionId.isBlank()) return emptyList()
        val snapshots = firestore.collection("users").document(userId)
            .collection("chat_sessions").document(sessionId).collection("messages")
            .orderBy("timestamp").limit(200).get().await()
        return snapshots.documents.mapNotNull { document ->
            val sender = document.getString("sender")?.let { runCatching { MessageSender.valueOf(it) }.getOrNull() }
                ?: return@mapNotNull null
            val text = document.getString("text") ?: return@mapNotNull null
            ChatMessage(
                id = document.id,
                sender = sender,
                text = text,
                timestamp = document.getLong("timestamp") ?: 0L,
                isSafetyVerified = false
            )
        }
    }

    suspend fun deleteChatSession(userId: String, sessionId: String) {
        if (userId.isBlank() || sessionId.isBlank()) return
        check(FirebaseAuth.getInstance().currentUser?.uid == userId) {
            "The signed-in Firebase account changed before chat deletion."
        }
        val session = firestore.collection("users").document(userId)
            .collection("chat_sessions").document(sessionId)
        val messages = session.collection("messages")
        var lastDeletedDocument: com.google.firebase.firestore.DocumentSnapshot? = null
        var sessionDeletedInBatch = false
        while (true) {
            var query = messages
                .orderBy(com.google.firebase.firestore.FieldPath.documentId())
                .limit(500)
            lastDeletedDocument?.let { query = query.startAfter(it) }
            val page = query.get().await().documents
            if (page.isEmpty()) break
            val batch = firestore.batch()
            page.forEach { batch.delete(it.reference) }
            if (page.size < 500) {
                // A batch can hold at most 500 writes. For normal chats, remove
                // every message and its parent session in this same commit.
                batch.delete(session)
                sessionDeletedInBatch = true
            }
            batch.commit().await()
            lastDeletedDocument = page.last()
            if (page.size < 500) break
        }
        if (!sessionDeletedInBatch) session.delete().await()
    }

    /**
     * Stores or updates the user profile in Firestore under /users/{userId}
     */
    suspend fun syncUserProfile(user: UserProfile) {
        try {
            val userDoc = firestore.collection("users").document(user.uid)
            val data = hashMapOf(
                "uid" to user.uid,
                "displayName" to user.displayName,
                "email" to user.email,
                "photoUrl" to (user.photoUrl ?: ""),
                "lastSyncTime" to System.currentTimeMillis()
            )
            userDoc.set(data, SetOptions.merge()).await()
            Log.d(TAG, "Successfully synced user profile to Firestore: ${user.uid}")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to sync user profile to Firestore: ${e.message}")
        }
    }

    /**
     * Syncs an individual health record to Firestore under /users/{userId}/health_records/{recordId}
     */
    suspend fun syncHealthRecord(record: HealthRecord, userId: String) {
        if (userId.isEmpty()) return
        try {
            val recordDoc = firestore.collection("users")
                .document(userId)
                .collection("health_records")
                .document(record.id)

            val data = hashMapOf(
                "id" to record.id,
                "userId" to userId,
                "type" to record.type.name,
                "value" to record.value,
                "secondaryValue" to (record.secondaryValue ?: 0.0),
                "unit" to record.unit,
                "timestamp" to record.timestamp,
                "source" to record.source.name,
                "note" to (record.note ?: "")
            )
            recordDoc.set(data, SetOptions.merge()).await()
            Log.d(TAG, "Successfully synced record ${record.id} to Firestore")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to sync record to Firestore: ${e.message}")
        }
    }

    /** Deletes same-day manual values before storing the corrected daily total. */
    suspend fun replaceManualDailyRecord(
        record: HealthRecord,
        startTimestamp: Long,
        endExclusiveTimestamp: Long,
        userId: String
    ) {
        if (userId.isBlank()) return
        try {
            val collection = firestore.collection("users").document(userId).collection("health_records")
            val oldManualRecords = collection.whereEqualTo("type", record.type.name)
                .get()
                .await()
                .documents
                .filter { document ->
                    document.getString("source") == DataSource.MANUAL_ENTRY.name &&
                        (document.getLong("timestamp") ?: Long.MIN_VALUE) in startTimestamp until endExclusiveTimestamp &&
                        document.id != record.id
                }

            oldManualRecords.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            collection.document(record.id).set(record.toFirestoreData(userId), SetOptions.merge()).await()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to replace manual daily record: ${e.message}")
        }
    }

    /**
     * Syncs a batch of health records to Firestore
     */
    suspend fun syncHealthRecordsBatch(records: List<HealthRecord>, userId: String) {
        if (userId.isEmpty() || records.isEmpty()) return
        try {
            val collection = firestore.collection("users").document(userId).collection("health_records")
            records.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { record ->
                    batch.set(collection.document(record.id), record.toFirestoreData(userId), SetOptions.merge())
                }
                batch.commit().await()
            }
            Log.d(TAG, "Successfully committed batch of ${records.size} records to Firestore")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to commit batch to Firestore: ${e.message}")
        }
    }

    /** Removes stale interval-based step rows and writes the current deduplicated daily totals. */
    suspend fun replaceHealthConnectStepsSince(
        sinceTimestamp: Long,
        dailyTotals: List<HealthRecord>,
        userId: String
    ) {
        if (userId.isEmpty()) return
        try {
            val collection = firestore.collection("users").document(userId).collection("health_records")
            val oldStepDocuments = collection.whereEqualTo("type", HealthMetricType.STEPS.name)
                .get()
                .await()
                .documents
                .filter { document ->
                    document.getString("source") == DataSource.HEALTH_CONNECT.name &&
                        (document.getLong("timestamp") ?: Long.MIN_VALUE) >= sinceTimestamp
                }
            val retainedIds = dailyTotals.mapTo(mutableSetOf()) { it.id }

            oldStepDocuments.filterNot { it.id in retainedIds }.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            dailyTotals.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { record ->
                    batch.set(collection.document(record.id), record.toFirestoreData(userId), SetOptions.merge())
                }
                batch.commit().await()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to replace Health Connect step rows: ${e.message}")
        }
    }

    /** Removes stale interval-based calorie rows and writes the deduplicated daily totals. */
    suspend fun replaceHealthConnectCaloriesSince(
        sinceTimestamp: Long,
        dailyTotals: List<HealthRecord>,
        userId: String
    ) {
        if (userId.isEmpty()) return
        try {
            val collection = firestore.collection("users").document(userId).collection("health_records")
            val oldCalorieDocuments = collection.whereEqualTo("type", HealthMetricType.CALORIES.name)
                .get()
                .await()
                .documents
                .filter { document ->
                    document.getString("source") == DataSource.HEALTH_CONNECT.name &&
                        (document.getLong("timestamp") ?: Long.MIN_VALUE) >= sinceTimestamp
                }
            val retainedIds = dailyTotals.mapTo(mutableSetOf()) { it.id }

            oldCalorieDocuments.filterNot { it.id in retainedIds }.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            dailyTotals.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { record ->
                    batch.set(collection.document(record.id), record.toFirestoreData(userId), SetOptions.merge())
                }
                batch.commit().await()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to replace Health Connect calorie rows: ${e.message}")
        }
    }

    private fun HealthRecord.toFirestoreData(userId: String) = hashMapOf(
        "id" to id,
        "userId" to userId,
        "type" to type.name,
        "value" to value,
        "secondaryValue" to (secondaryValue ?: 0.0),
        "unit" to unit,
        "timestamp" to timestamp,
        "source" to source.name,
        "note" to (note ?: "")
    )

    /**
     * Syncs an emergency contact to Firestore under /users/{userId}/emergency_contacts/{contactId}
     */
    suspend fun syncEmergencyContact(contact: EmergencyContact, userId: String) {
        if (userId.isEmpty()) return
        try {
            val contactDoc = firestore.collection("users")
                .document(userId)
                .collection("emergency_contacts")
                .document(contact.id)

            val data = hashMapOf(
                "id" to contact.id,
                "userId" to userId,
                "name" to contact.name,
                "phone" to contact.phone,
                "relationship" to contact.relationship,
                "isPrimary" to contact.isPrimary
            )
            contactDoc.set(data, SetOptions.merge()).await()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to sync contact to Firestore: ${e.message}")
        }
    }

    suspend fun deleteEmergencyContact(contactId: String, userId: String) {
        if (userId.isEmpty()) return
        try {
            firestore.collection("users")
                .document(userId)
                .collection("emergency_contacts")
                .document(contactId)
                .delete()
                .await()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to delete contact from Firestore: ${e.message}")
        }
    }

    /**
     * Publishes a new live SOS session to Firestore under /sos_sessions/{sessionId}
     */
    suspend fun publishSosSession(session: SosSession, userId: String) {
        try {
            val doc = firestore.collection("sos_sessions").document(session.sessionId)
            val data = hashMapOf(
                "sessionId" to session.sessionId,
                "userId" to userId,
                "startTime" to session.startTime,
                "lastUpdated" to System.currentTimeMillis(),
                "isActive" to session.isActive,
                "currentLatitude" to session.currentLatitude,
                "currentLongitude" to session.currentLongitude,
                "batteryLevel" to session.batteryLevel,
                "networkStatus" to session.networkStatus,
                "contactsNotified" to session.contactsNotified,
                "trackingToken" to session.trackingToken
            )
            doc.set(data, SetOptions.merge()).await()
            Log.d(TAG, "Live SOS session published to Firestore: ${session.sessionId}")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to publish SOS session to Firestore: ${e.message}")
        }
    }

    /**
     * Streams live GPS coordinates and telemetry for an active SOS session
     */
    fun updateLiveSosLocation(
        sessionId: String,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        batteryLevel: Int,
        networkStatus: String
    ) {
        try {
            val updates = hashMapOf<String, Any>(
                "currentLatitude" to latitude,
                "currentLongitude" to longitude,
                "accuracy" to accuracy,
                "batteryLevel" to batteryLevel,
                "networkStatus" to networkStatus,
                "lastUpdated" to System.currentTimeMillis()
            )
            firestore.collection("sos_sessions")
                .document(sessionId)
                .update(updates)
                .addOnSuccessListener {
                    Log.d(TAG, "Updated live SOS GPS: $latitude, $longitude")
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Error updating live SOS GPS: ${e.message}")
                }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to send live location update: ${e.message}")
        }
    }

    /**
     * Terminates an SOS session on Firestore
     */
    fun terminateSosSession(sessionId: String) {
        try {
            val updates = hashMapOf<String, Any>(
                "isActive" to false,
                "endedAt" to System.currentTimeMillis()
            )
            firestore.collection("sos_sessions")
                .document(sessionId)
                .update(updates)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to terminate SOS session: ${e.message}")
        }
    }

    fun removeListeners() {
        recordsListener?.remove()
        recordsListener = null
        contactsListener?.remove()
        contactsListener = null
    }
}
