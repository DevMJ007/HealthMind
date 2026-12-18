package com.example.domain.model

enum class HealthCategory {
    ACTIVITY,
    VITALS,
    SLEEP,
    BODY,
    LIFESTYLE
}

enum class DataSource {
    HEALTH_CONNECT,
    MANUAL_ENTRY,
    DOCUMENT_EXTRACTION
}

enum class MetricStatus {
    STABLE,
    IMPROVING,
    CHANGING,
    NEEDS_ATTENTION,
    INSUFFICIENT_DATA
}

enum class HealthMetricType(
    val displayName: String,
    val unit: String,
    val standardBaseline: Double,
    val category: HealthCategory,
    val hasSecondaryValue: Boolean = false,
    val secondaryUnit: String = ""
) {
    STEPS("Steps", "steps", 8000.0, HealthCategory.ACTIVITY),
    HEART_RATE("Heart Rate", "BPM", 72.0, HealthCategory.VITALS),
    SLEEP("Sleep Duration", "hrs", 7.5, HealthCategory.SLEEP),
    SPO2("Oxygen Saturation", "%", 98.0, HealthCategory.VITALS),
    BLOOD_PRESSURE("Blood Pressure", "mmHg", 120.0, HealthCategory.VITALS, true, "mmHg"),
    BLOOD_GLUCOSE("Blood Glucose", "mg/dL", 95.0, HealthCategory.VITALS),
    WEIGHT("Body Weight", "kg", 68.0, HealthCategory.BODY),
    // Health Connect stores active energy in kcal; show it in the usual food Calorie (Cal) scale.
    CALORIES("Active Calories", "Cal", 450.0, HealthCategory.ACTIVITY),
    BODY_TEMP("Body Temperature", "°C", 36.6, HealthCategory.VITALS),
    RESPIRATORY_RATE("Respiratory Rate", "br/min", 16.0, HealthCategory.VITALS),
    HYDRATION("Hydration", "mL", 2200.0, HealthCategory.LIFESTYLE)
}

data class HealthRecord(
    val id: String,
    val type: HealthMetricType,
    val value: Double,
    val secondaryValue: Double? = null,
    val unit: String = type.unit,
    val timestamp: Long = System.currentTimeMillis(),
    val source: DataSource = DataSource.HEALTH_CONNECT,
    val note: String? = null
)

data class PersonalBaseline(
    val metricType: HealthMetricType,
    val averageValue: Double,
    val secondaryAverage: Double? = null,
    val standardDeviation: Double = 0.0,
    val sampleCount: Int = 0,
    val status: MetricStatus = MetricStatus.STABLE,
    val deviationPercentage: Double = 0.0,
    val explanation: String = ""
)

data class MetricTrend(
    val metricType: HealthMetricType,
    val currentValue: Double,
    val previousValue: Double,
    val changePercentage: Double,
    val status: MetricStatus,
    val summaryText: String
)

data class MedicalEvidence(
    val sourceName: String,
    val title: String,
    val year: String,
    val excerpt: String,
    val credibility: String = "High (Clinical Guideline)"
)

data class HealthInsight(
    val id: String,
    val title: String,
    val summary: String,
    val detailedExplanation: String,
    val category: HealthCategory,
    val confidenceScore: Float,
    val sources: List<MedicalEvidence>,
    val timestamp: Long = System.currentTimeMillis(),
    val userFeedbackPositive: Boolean? = null
)

data class HealthReport(
    val id: String,
    val type: String, // Daily, Weekly, Monthly
    val dateRange: String,
    val summary: String,
    val positiveChanges: List<String>,
    val changesToMonitor: List<String>,
    val confidenceLevel: String,
    val supportingData: String,
    val evidenceSources: List<String>,
    val limitations: String,
    val actionSteps: List<String>,
    val generatedAt: Long = System.currentTimeMillis()
)

data class EmergencyContact(
    val id: String,
    val name: String,
    val phone: String,
    val relationship: String,
    val isPrimary: Boolean = false
)

data class SosLocationPoint(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Float,
    val timestamp: Long
)

data class SosSession(
    val sessionId: String,
    val startTime: Long,
    val endTime: Long? = null,
    val isActive: Boolean = true,
    val currentLatitude: Double,
    val currentLongitude: Double,
    val batteryLevel: Int = 85,
    val networkStatus: String = "4G LTE / GPS Strong",
    val contactsNotified: List<String> = emptyList(),
    val trackingToken: String = ""
)

data class UploadedDocument(
    val id: String,
    val fileName: String,
    val fileType: String,
    val uploadTimestamp: Long,
    val extractedCount: Int,
    val summary: String,
    val storagePath: String = "",
    val reviewStatus: String = "pending_review"
)
