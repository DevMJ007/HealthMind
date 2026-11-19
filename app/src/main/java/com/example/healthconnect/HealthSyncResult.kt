package com.example.healthconnect

import com.example.domain.model.HealthRecord

enum class HealthSyncOutcome {
    CHECKING,
    SYNCING,
    SUCCESS,
    NO_RECORDS,
    PERMISSION_REQUIRED,
    UNAVAILABLE,
    FAILED
}

data class HealthSyncResult(
    val outcome: HealthSyncOutcome,
    val records: List<HealthRecord> = emptyList(),
    val message: String = "",
    val lastSuccessfulSyncTime: Long? = null,
    val lastAttemptTime: Long = System.currentTimeMillis()
)
