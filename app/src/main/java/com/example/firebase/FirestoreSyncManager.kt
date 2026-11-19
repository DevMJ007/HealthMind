package com.example.firebase

import android.content.Context
import android.util.Log
import com.example.R
import com.example.auth.UserProfile
import com.example.domain.model.DataSource
import com.example.domain.model.EmergencyContact
import com.example.domain.model.HealthMetricType
import com.example.domain.model.HealthRecord
import com.example.domain.model.SosSession
import com.google.firebase.auth.FirebaseAuth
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

    /**
     * Syncs a batch of health records to Firestore
     */
    suspend fun syncHealthRecordsBatch(records: List<HealthRecord>, userId: String) {
        if (userId.isEmpty() || records.isEmpty()) return
        try {
            val batch = firestore.batch()
            val collection = firestore.collection("users").document(userId).collection("health_records")
            for (record in records.take(100)) {
                val doc = collection.document(record.id)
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
                batch.set(doc, data, SetOptions.merge())
            }
            batch.commit().await()
            Log.d(TAG, "Successfully committed batch of ${records.size} records to Firestore")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to commit batch to Firestore: ${e.message}")
        }
    }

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
