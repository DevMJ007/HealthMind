package com.example.ai

import android.os.SystemClock
import android.util.Log
import com.example.domain.model.*
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.*
import kotlin.math.abs

data class MedicalKnowledgeArticle(
    val id: String,
    val topicKeywords: List<String>,
    val title: String,
    val organization: String,
    val year: String,
    val summary: String,
    val clinicalRecommendation: String,
    val evidenceLevel: String
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: MessageSender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val sources: List<MedicalEvidence> = emptyList(),
    val isSafetyVerified: Boolean = true,
    val shapAttributions: List<Pair<String, Double>> = emptyList(),
    val isError: Boolean = false,
    val syncStatus: ChatSyncStatus = ChatSyncStatus.SYNCED
)

enum class ChatSyncStatus { PENDING, SYNCED, FAILED }

data class ExtractedBiomarker(
    val name: String,
    val value: Double,
    val secondaryValue: Double? = null,
    val unit: String,
    val referenceRange: String? = null,
    val collectionDate: String? = null,
    val confidence: Double? = null
)

data class DocumentExtractionResult(
    val summary: String,
    val biomarkers: List<ExtractedBiomarker>
)

data class ChatSessionSummary(
    val id: String,
    val title: String,
    val updatedAt: Long
)

enum class MessageSender {
    USER,
    AI_ASSISTANT
}

object MedicalKnowledgeBase {
    val articles = listOf(
        MedicalKnowledgeArticle(
            id = "who_phys_activity_2024",
            topicKeywords = listOf("steps", "activity", "exercise", "walking", "cardio", "calories", "movement"),
            title = "WHO Guidelines on Physical Activity and Sedentary Behaviour",
            organization = "World Health Organization (WHO)",
            year = "2024",
            summary = "Adults should undertake 150–300 minutes of moderate-intensity aerobic physical activity per week. Progressive step counts (e.g., 8,000–10,000 daily) associate with reduced all-cause cardiovascular mortality and improved glycemic control.",
            clinicalRecommendation = "Maintain steady incremental step increases; abrupt spikes may cause musculoskeletal strain.",
            evidenceLevel = "Grade A (Meta-Analysis)"
        ),
        MedicalKnowledgeArticle(
            id = "aha_resting_hr_2025",
            topicKeywords = listOf("heart rate", "pulse", "resting", "bpm", "tachycardia", "bradycardia", "cardiac"),
            title = "American Heart Association Clinical Advisory on Resting Heart Rate Variability",
            organization = "American Heart Association (AHA)",
            year = "2025",
            summary = "Normal adult resting heart rate spans 60–100 BPM, with endurance-trained individuals commonly exhibiting 45–60 BPM. Persistent upward deviations of >8–10 BPM from an established personal baseline often correlate with systemic fatigue, early viral response, or acute stress.",
            clinicalRecommendation = "Evaluate baseline over consecutive 7-day morning windows rather than isolated midday measurements.",
            evidenceLevel = "Grade A (Clinical Consensus)"
        ),
        MedicalKnowledgeArticle(
            id = "sleep_found_duration_2025",
            topicKeywords = listOf("sleep", "insomnia", "rem", "deep sleep", "rest", "fatigue", "circadian"),
            title = "Consensus Conference on Recommended Sleep Duration for Healthy Adults",
            organization = "National Sleep Foundation & AASM",
            year = "2025",
            summary = "Adults require 7–9 hours of sleep nightly for optimal cognitive performance, metabolic equilibrium, and neurovascular repair. Chronic sleep duration below 6.5 hours triggers cortisol surges, insulin resistance, and elevates sympathetic tone.",
            clinicalRecommendation = "Consistent sleep-wake timing exerts higher restorative impact than sporadic weekend recovery sleep.",
            evidenceLevel = "Grade A (Consensus Guideline)"
        ),
        MedicalKnowledgeArticle(
            id = "aha_acc_hypertension_2024",
            topicKeywords = listOf("blood pressure", "hypertension", "systolic", "diastolic", "cuff", "bp"),
            title = "ACC/AHA Guideline for the Prevention, Detection, and Management of High Blood Pressure",
            organization = "American College of Cardiology / AHA",
            year = "2024",
            summary = "Normal BP is defined as <120/80 mmHg. Elevated BP is systolic 120–129 and diastolic <80. Stage 1 hypertension is 130–139 or diastolic 80–89 mmHg. Serial self-monitoring eliminates white-coat effect.",
            clinicalRecommendation = "Rest quietly for 5 minutes with supported back and uncrossed legs before recording resting blood pressure.",
            evidenceLevel = "Grade A (Systematic Review)"
        ),
        MedicalKnowledgeArticle(
            id = "ada_glucose_standards_2026",
            topicKeywords = listOf("glucose", "sugar", "diabetes", "fasting", "metabolic", "insulin"),
            title = "Standards of Medical Care in Diabetes: Glycemic Targets",
            organization = "American Diabetes Association (ADA)",
            year = "2026",
            summary = "Normal fasting plasma glucose ranges 70–99 mg/dL. Values between 100–125 mg/dL indicate impaired fasting glucose. Postprandial peaks should ideally remain below 140 mg/dL in healthy individuals.",
            clinicalRecommendation = "Pair morning glucose trends with hydration status and preceding evening carbohydrate intake.",
            evidenceLevel = "Grade A (Clinical Standard)"
        ),
        MedicalKnowledgeArticle(
            id = "ats_oxygen_saturation_2024",
            topicKeywords = listOf("spo2", "oxygen", "saturation", "respiratory", "breathing", "hypoxia", "lungs"),
            title = "Clinical Guidance on Pulse Oximetry and Peripheral Oxygen Saturation",
            organization = "American Thoracic Society (ATS)",
            year = "2024",
            summary = "Healthy baseline resting SpO2 at sea level is typically 95%–100%. Persistent readings below 94% warrant clinical assessment, while values ≤90% require prompt medical evaluation.",
            clinicalRecommendation = "Ensure warm extremities and clean sensor placement when obtaining pulse oximetry readings.",
            evidenceLevel = "Grade B (Clinical Review)"
        )
    )

    fun search(query: String): List<MedicalKnowledgeArticle> {
        val lowerQuery = query.lowercase(Locale.ROOT)
        return articles.map { article ->
            var score = 0
            for (kw in article.topicKeywords) {
                if (lowerQuery.contains(kw)) score += 3
            }
            if (lowerQuery.contains(article.organization.lowercase(Locale.ROOT))) score += 2
            if (lowerQuery.contains(article.title.lowercase(Locale.ROOT))) score += 2
            article to score
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
            .ifEmpty { listOf(articles[0], articles[1]) }
    }
}

class HealthIntelligenceEngine {
    private val model by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI())
            .generativeModel("gemini-3.8-flash")
    }
    private val chatModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI())
            .generativeModel(
                modelName = "gemini-3.5-flash-lite",
                generationConfig = generationConfig { maxOutputTokens = 320 }
            )
    }

    suspend fun answerHealthQuery(
        userQuery: String,
        userBaselines: List<PersonalBaseline>,
        recentRecords: List<HealthRecord>,
        conversationHistory: List<ChatMessage> = emptyList(),
        currentDailyStepTotal: Long? = null,
        dailyStepSource: String = "device step counter",
        onPartialResponse: (String) -> Unit = {}
    ): ChatMessage = withContext(Dispatchers.IO) {
        require(userQuery.isNotBlank() && userQuery.length <= 2_000) { "Enter a question under 2,000 characters." }
        val context = buildRelevantHealthContext(
            userQuery,
            userBaselines,
            recentRecords,
            currentDailyStepTotal,
            dailyStepSource
        )
        val conversation = conversationHistory.takeLast(4).joinToString("\n") { message ->
            val role = if (message.sender == MessageSender.USER) "User" else "Assistant"
            "$role: ${message.text.take(280)}"
        }
        val prompt = """
You are HealthMind AI, a conversational wellness assistant. Answer the user's actual question naturally in at most 120 words. A greeting should receive a short, friendly greeting.

Use only the supplied health context for claims about this user's measurements. If it does not contain the requested data, say that the data is unavailable; never estimate or invent it. Do not invent citations or attribute guidance to an organization unless a source was supplied. This is informational wellness support, not diagnosis or a replacement for professional medical care. Be clear about uncertainty and recommend urgent professional care for severe or concerning symptoms.

Relevant user health context (may be empty):
$context

Recent conversation (may be empty):
$conversation

User question:
${userQuery.trim()}
        """.trimIndent()
        val streamedResponse = StringBuilder()
        val requestStartedAt = SystemClock.elapsedRealtime()
        var firstTokenMillis: Long? = null
        try {
            withTimeout(35_000L) {
                chatModel.generateContentStream(prompt).collect { chunk ->
                    val textChunk = chunk.text.orEmpty()
                    if (textChunk.isNotEmpty()) {
                        if (firstTokenMillis == null) {
                            firstTokenMillis = SystemClock.elapsedRealtime() - requestStartedAt
                        }
                        streamedResponse.append(textChunk)
                        onPartialResponse(streamedResponse.toString())
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(
                "HealthIntelligenceEngine",
                "Gemini stream failed after ${SystemClock.elapsedRealtime() - requestStartedAt} ms (${e.javaClass.simpleName})."
            )
            throw e
        }
        val text = streamedResponse.toString().trim()
        if (text.isBlank()) throw IllegalStateException("The AI service returned an empty response.")
        Log.d(
            "HealthIntelligenceEngine",
            "Gemini stream completed in ${SystemClock.elapsedRealtime() - requestStartedAt} ms; first token=${firstTokenMillis ?: -1} ms; chars=${text.length}."
        )
        ChatMessage(
            sender = MessageSender.AI_ASSISTANT,
            text = text,
            sources = emptyList(),
            isSafetyVerified = false,
            shapAttributions = emptyList()
        )
    }

    suspend fun extractDocument(
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        extractedText: String? = null
    ): DocumentExtractionResult = withContext(Dispatchers.IO) {
        require(bytes.isNotEmpty()) { "The selected medical report is empty." }
        val prompt = """
Read this user's medical report and return only one JSON object with this shape:
{"summary":"plain-language summary","biomarkers":[{"name":"exact biomarker name","value":number,"secondaryValue":number|null,"unit":"unit printed in report","referenceRange":"range printed or null","collectionDate":"YYYY-MM-DD printed in report or null","confidence":number from 0 to 1|null}]}

Extract only values that are visibly present. Never infer a missing value, unit, date, reference range, diagnosis, or result. For blood pressure, use systolic as value and diastolic as secondaryValue. Do not convert units. Keep the summary descriptive, not diagnostic. If no result is readable, return an empty biomarkers array and explain that in summary. File name: $fileName.
${extractedText?.let { "\nActual text extracted from the selected document:\n$it" }.orEmpty()}
        """.trimIndent()
        val content = if (extractedText == null) {
            content {
                // Firebase AI Logic recommends placing a PDF before its text prompt.
                inlineData(bytes, mimeType)
                text(prompt)
            }
        } else {
            content { text(prompt) }
        }
        // PDF pages can take longer to process than a normal chat turn.
        val response = withTimeout(120_000L) { model.generateContent(content) }
        val responseText = response.text?.trim().orEmpty()
        val jsonStart = responseText.indexOf('{')
        val jsonEnd = responseText.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd < jsonStart) {
            throw IllegalStateException("The AI service returned an unreadable extraction response.")
        }
        val json = responseText.substring(jsonStart, jsonEnd + 1)
        val parsed = JSONObject(json)
        val biomarkersJson = parsed.optJSONArray("biomarkers") ?: JSONArray()
        val biomarkers = buildList {
            for (index in 0 until biomarkersJson.length()) {
                val item = biomarkersJson.optJSONObject(index) ?: continue
                val name = item.optString("name").trim()
                val value = item.optDouble("value", Double.NaN)
                val unit = item.optString("unit").trim()
                val secondary = item.optDouble("secondaryValue", Double.NaN)
                val confidence = item.optDouble("confidence", Double.NaN)
                if (name.isBlank() || unit.isBlank() || !value.isFinite()) continue
                add(
                    ExtractedBiomarker(
                        name = name,
                        value = value,
                        secondaryValue = secondary.takeIf { it.isFinite() },
                        unit = unit,
                        referenceRange = item.optString("referenceRange").takeUnless { it.isBlank() || it == "null" },
                        collectionDate = item.optString("collectionDate").takeUnless { it.isBlank() || it == "null" },
                        confidence = confidence.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)
                    )
                )
            }
        }
        DocumentExtractionResult(
            summary = parsed.optString("summary").trim().ifBlank { "No readable summary was returned. Review the extracted values before saving." },
            biomarkers = biomarkers
        )
    }

    private fun buildRelevantHealthContext(
        query: String,
        baselines: List<PersonalBaseline>,
        records: List<HealthRecord>,
        currentDailyStepTotal: Long?,
        dailyStepSource: String
    ): String {
        val q = query.lowercase(Locale.ROOT)
        val requestedTypes = buildSet {
            if (listOf("step", "walk", "activity", "exercise", "calorie").any(q::contains)) {
                add(HealthMetricType.STEPS); add(HealthMetricType.CALORIES)
            }
            if (listOf("sleep", "rest", "insomnia").any(q::contains)) add(HealthMetricType.SLEEP)
            if (listOf("heart", "pulse", "bpm").any(q::contains)) add(HealthMetricType.HEART_RATE)
            if (listOf("blood pressure", " bp ", "systolic", "diastolic").any(q::contains)) add(HealthMetricType.BLOOD_PRESSURE)
            if (listOf("glucose", "blood sugar").any(q::contains)) add(HealthMetricType.BLOOD_GLUCOSE)
            if (listOf("oxygen", "spo2").any(q::contains)) add(HealthMetricType.SPO2)
            if (listOf("weight", "body weight").any(q::contains)) add(HealthMetricType.WEIGHT)
        }
        if (requestedTypes.isEmpty()) return ""

        val range: Pair<Long, Long>? = when {
            "yesterday" in q -> {
                val zone = ZoneId.systemDefault()
                val date = LocalDate.now(zone).minusDays(1)
                date.atStartOfDay(zone).toInstant().toEpochMilli() to date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            }
            "week" in q || "weekly" in q -> {
                val period = HealthPeriods.current(HealthPeriod.WEEK)
                period.start.toEpochMilli() to period.endExclusive.toEpochMilli()
            }
            "month" in q || "monthly" in q -> {
                val period = HealthPeriods.current(HealthPeriod.MONTH)
                period.start.toEpochMilli() to period.endExclusive.toEpochMilli()
            }
            "today" in q || requestedTypes.contains(HealthMetricType.STEPS) || requestedTypes.contains(HealthMetricType.CALORIES) -> {
                val period = HealthPeriods.current(HealthPeriod.DAY)
                period.start.toEpochMilli() to period.endExclusive.toEpochMilli()
            }
            else -> null
        }

        val relevant = records.asSequence()
            .filter { it.type in requestedTypes && it.value.isFinite() && it.value >= 0.0 }
            .filter { range == null || (it.timestamp >= range.first && it.timestamp < range.second) }
            .sortedByDescending { it.timestamp }
            .take(20)
            .toList()
        val relevantBaselines = baselines.filter { it.metricType in requestedTypes && it.averageValue.isFinite() }
        val usesCurrentStepCount = HealthMetricType.STEPS in requestedTypes &&
            currentDailyStepTotal != null && currentDailyStepTotal > 0L &&
            "yesterday" !in q && "week" !in q && "weekly" !in q && "month" !in q && "monthly" !in q
        if (relevant.isEmpty() && relevantBaselines.isEmpty() && !usesCurrentStepCount) {
            return "No authorized records for the requested metric and period are available."
        }

        val zone = ZoneId.systemDefault()
        val lines = mutableListOf<String>()
        if (usesCurrentStepCount) {
            lines += "Today's current step total from $dailyStepSource: $currentDailyStepTotal steps."
        } else if (requestedTypes.contains(HealthMetricType.STEPS) && relevant.any { it.type == HealthMetricType.STEPS }) {
            val total = dailyStepTotalsByDate(relevant, zone).values.sum()
            val periodLabel = when {
                "yesterday" in q -> "yesterday"
                "week" in q || "weekly" in q -> "this calendar week"
                "month" in q || "monthly" in q -> "this calendar month"
                else -> "today"
            }
            lines += "Recorded step total for $periodLabel: $total steps."
        }
        relevant.forEach { record ->
            if (record.type == HealthMetricType.STEPS) return@forEach
            val date = Instant.ofEpochMilli(record.timestamp).atZone(zone).toLocalDate()
            lines += "${record.type.displayName}: ${record.value}${record.secondaryValue?.let { "/$it" }.orEmpty()} ${record.unit}, recorded $date."
        }
        relevantBaselines.forEach { baseline ->
            lines += "${baseline.metricType.displayName} personal average: ${"%.1f".format(Locale.US, baseline.averageValue)} ${baseline.metricType.unit}, based on ${baseline.sampleCount} valid samples."
        }
        return lines.joinToString("\n")
    }

    // Generator for full clinical health reports
    fun generateHealthReport(
        type: String, // "Daily", "Weekly", "Monthly"
        baselines: List<PersonalBaseline>,
        whatChanged: List<MetricTrend>
    ): HealthReport {
        val dateFormat = SimpleDateFormat("MMM d, yyyy", Locale.US)
        val today = dateFormat.format(Date())
        val range = if (type == "Daily") "Today ($today)" else if (type == "Weekly") "Past 7 Days (Ending $today)" else "Past 30 Days (Ending $today)"

        val positive = mutableListOf<String>()
        val monitor = mutableListOf<String>()

        whatChanged.forEach { trend ->
            when (trend.status) {
                MetricStatus.IMPROVING -> positive.add("${trend.metricType.displayName} improved by ${String.format(Locale.US, "%.1f", abs(trend.changePercentage))}% vs prior period.")
                MetricStatus.NEEDS_ATTENTION -> monitor.add("${trend.metricType.displayName} shifted by ${String.format(Locale.US, "%.1f", abs(trend.changePercentage))}%; observe for continuous deviation.")
                MetricStatus.CHANGING -> monitor.add("${trend.metricType.displayName} showing moderate fluctuation (${String.format(Locale.US, "%.1f", trend.changePercentage)}%).")
                else -> positive.add("${trend.metricType.displayName} maintains healthy baseline stability.")
            }
        }

        if (positive.isEmpty()) {
            positive.add("Overall vital signs remain within expected historical limits.")
        }
        if (monitor.isEmpty()) {
            monitor.add("No critical deviations observed across primary biometric channels.")
        }

        val supportingData = baselines.take(4).joinToString(", ") {
            "${it.metricType.displayName}: ${String.format(Locale.US, "%.1f", it.averageValue)} ${it.metricType.unit}"
        }

        val confidenceLabel = when {
            baselines.size >= 5 -> "High data coverage"
            baselines.size >= 3 -> "Moderate data coverage"
            else -> "Limited data coverage"
        }

        val summary = if (baselines.isEmpty()) {
            "No personal baselines were available for this $type period. The report lists your recorded metric trends only; connect Health Connect or log more biometrics for a fuller picture."
        } else {
            "HealthMind AI evaluated $type trends across ${baselines.size} personal baselines built from your recorded Health Connect and manual entries. " +
                "${positive.size} metric(s) look stable or improving; ${monitor.size} need monitoring."
        }

        val derivedSteps = baselines.firstOrNull { it.metricType == HealthMetricType.STEPS }
        val derivedSleep = baselines.firstOrNull { it.metricType == HealthMetricType.SLEEP }
        val derivedBp = baselines.firstOrNull { it.metricType == HealthMetricType.BLOOD_PRESSURE }

        val actionSteps = buildList {
            derivedSteps?.let {
                add("Your typical day is ${String.format(Locale.US, "%,.0f", it.averageValue)} steps. Aim to hold that level rather than spiking.")
            }
            derivedSleep?.let {
                add("Your average sleep is ${String.format(Locale.US, "%.1f", it.averageValue)} h — keep a consistent sleep and wake time.")
            }
            derivedBp?.let {
                add("Keep logging blood pressure at rest, same time of day, for reliable comparisons.")
            }
            if (isEmpty()) {
                add("Connect Health Connect or log a few readings so reports can be based on your own data.")
            }
        }

        return HealthReport(
            id = UUID.randomUUID().toString(),
            type = type,
            dateRange = range,
            summary = summary,
            positiveChanges = positive,
            changesToMonitor = monitor,
            confidenceLevel = confidenceLabel,
            supportingData = supportingData,
            evidenceSources = emptyList(),
            limitations = "Observations are generated from consumer wearable and manual home records. Environmental factors and measurement intervals may influence variance.",
            actionSteps = actionSteps
        )
    }

    // Document parser and structured metric extraction
    fun parseDocumentContent(fileName: String, content: String): Pair<List<HealthRecord>, String> {
        val extractedRecords = mutableListOf<HealthRecord>()
        val lower = content.lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()

        // Extract glucose
        val glucoseMatch = Regex("(?i)(glucose|blood sugar)[^0-9]*([0-9]{2,3})").find(content)
        glucoseMatch?.groupValues?.getOrNull(2)?.toDoubleOrNull()?.let { value ->
            extractedRecords.add(
                HealthRecord(
                    id = UUID.randomUUID().toString(),
                    type = HealthMetricType.BLOOD_GLUCOSE,
                    value = value,
                    unit = "mg/dL",
                    timestamp = now,
                    source = DataSource.DOCUMENT_EXTRACTION,
                    note = "Extracted from $fileName"
                )
            )
        }

        // Extract Blood Pressure
        val bpMatch = Regex("([0-9]{2,3})\\s*/\\s*([0-9]{2,3})\\s*(?:mmHg)?").findAll(content).firstOrNull { match ->
            val sys = match.groupValues.getOrNull(1)?.toDoubleOrNull()
            val dia = match.groupValues.getOrNull(2)?.toDoubleOrNull()
            sys != null && dia != null && sys in 80.0..220.0 && dia in 50.0..130.0
        }
        if (bpMatch != null) {
            val sys = bpMatch.groupValues.getOrNull(1)?.toDoubleOrNull()
            val dia = bpMatch.groupValues.getOrNull(2)?.toDoubleOrNull()
            if (sys != null && dia != null) {
                extractedRecords.add(
                    HealthRecord(
                        id = UUID.randomUUID().toString(),
                        type = HealthMetricType.BLOOD_PRESSURE,
                        value = sys,
                        secondaryValue = dia,
                        unit = "mmHg",
                        timestamp = now,
                        source = DataSource.DOCUMENT_EXTRACTION,
                        note = "Extracted from $fileName"
                    )
                )
            }
        }

        // Extract Heart Rate / Pulse
        val hrMatch = Regex("(?i)(heart rate|pulse|bpm)[^0-9]*([0-9]{2,3})").find(content)
        hrMatch?.groupValues?.getOrNull(2)?.toDoubleOrNull()?.let { value ->
            if (value in 40.0..180.0) {
                extractedRecords.add(
                    HealthRecord(
                        id = UUID.randomUUID().toString(),
                        type = HealthMetricType.HEART_RATE,
                        value = value,
                        unit = "BPM",
                        timestamp = now,
                        source = DataSource.DOCUMENT_EXTRACTION,
                        note = "Extracted from $fileName"
                    )
                )
            }
        }

        // Extract Weight
        val weightMatch = Regex("(?i)(weight|body mass)[^0-9]*([0-9]{2,3}(?:\\.[0-9]+)?)\\s*(?:kg|lbs)?").find(content)
        weightMatch?.groupValues?.getOrNull(2)?.toDoubleOrNull()?.let { value ->
            val weightKg = if (lower.contains("lbs") || lower.contains("pounds")) value * 0.453592 else value
            extractedRecords.add(
                HealthRecord(
                    id = UUID.randomUUID().toString(),
                    type = HealthMetricType.WEIGHT,
                    value = (weightKg * 10).toInt() / 10.0,
                    unit = "kg",
                    timestamp = now,
                    source = DataSource.DOCUMENT_EXTRACTION,
                    note = "Extracted from $fileName"
                )
            )
        }

        val summary = if (extractedRecords.isNotEmpty()) {
            "Successfully extracted ${extractedRecords.size} clinical biomarkers: " +
                    extractedRecords.joinToString(", ") { "${it.type.displayName} (${it.value} ${it.unit})" }
        } else {
            "Document processed. No standardized vital metrics matched parsing criteria."
        }

        return extractedRecords to summary
    }
}
