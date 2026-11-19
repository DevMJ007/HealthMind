package com.example

import com.example.ai.HealthIntelligenceEngine
import com.example.ai.MedicalKnowledgeBase
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class HealthIntelligenceUnitTest {

    private val engine = HealthIntelligenceEngine()

    @Test
    fun testMedicalKnowledgeRetrieval() {
        val sleepResults = MedicalKnowledgeBase.search("Why has my sleep been declining?")
        assertTrue(sleepResults.isNotEmpty())
        assertTrue(sleepResults.any { it.topicKeywords.contains("sleep") })

        val hrResults = MedicalKnowledgeBase.search("resting heart rate and bpm")
        assertTrue(hrResults.isNotEmpty())
        assertTrue(hrResults.any { it.organization.contains("Heart") || it.topicKeywords.contains("heart rate") })
    }

    @Test
    fun testDocumentBiomarkerExtraction() {
        val labReportText = """
            CLINICAL REPORT
            Date: 10/01/2026
            Patient fasting blood glucose: 104 mg/dL
            Resting Blood Pressure: 128/82 mmHg
            Heart Rate: 74 BPM
            Weight: 71.5 kg
        """.trimIndent()

        val (extracted, summary) = engine.parseDocumentContent("Lab_Panel.txt", labReportText)

        assertEquals(4, extracted.size)
        assertTrue(extracted.any { it.type == HealthMetricType.BLOOD_GLUCOSE && it.value == 104.0 })
        assertTrue(extracted.any { it.type == HealthMetricType.BLOOD_PRESSURE && it.value == 128.0 && it.secondaryValue == 82.0 })
        assertTrue(extracted.any { it.type == HealthMetricType.HEART_RATE && it.value == 74.0 })
        assertTrue(extracted.any { it.type == HealthMetricType.WEIGHT && it.value == 71.5 })
        assertTrue(summary.contains("biomarkers"))
    }

    @Test
    fun testHealthReportGeneration() {
        val baselines = listOf(
            PersonalBaseline(
                metricType = HealthMetricType.STEPS,
                averageValue = 8900.0,
                status = MetricStatus.IMPROVING,
                deviationPercentage = 8.5
            ),
            PersonalBaseline(
                metricType = HealthMetricType.HEART_RATE,
                averageValue = 68.0,
                status = MetricStatus.STABLE,
                deviationPercentage = -1.2
            )
        )

        val trends = listOf(
            MetricTrend(
                metricType = HealthMetricType.STEPS,
                currentValue = 9200.0,
                previousValue = 8500.0,
                changePercentage = 8.2,
                status = MetricStatus.IMPROVING,
                summaryText = "Steps: +8.2%"
            )
        )

        val report = engine.generateHealthReport("Weekly", baselines, trends)
        assertNotNull(report)
        assertEquals("Weekly", report.type)
        assertTrue(report.positiveChanges.isNotEmpty())
        assertTrue(report.actionSteps.isNotEmpty())
        assertTrue(report.evidenceSources.isNotEmpty())
        assertTrue(report.confidenceLevel.contains("Confidence"))
    }
}
