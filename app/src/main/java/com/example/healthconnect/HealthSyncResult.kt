package com.example.healthconnect

import com.example.domain.model.HealthRecord
import com.example.domain.model.HealthMetricType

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
    val grantedCategories: Set<HealthMetricType> = emptySet(),
    val stepRangeStartTime: Long? = null,
    val calorieRangeStartTime: Long? = null,
    val message: String = "",
    val lastSuccessfulSyncTime: Long? = null,
    val lastAttemptTime: Long = System.currentTimeMillis()
)
