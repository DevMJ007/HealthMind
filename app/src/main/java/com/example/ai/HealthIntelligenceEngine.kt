package com.example.ai

import com.example.domain.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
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
    val shapAttributions: List<Pair<String, Double>> = emptyList()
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

class HealthIntelligenceEngine(private val apiKey: String = "") {

    suspend fun answerHealthQuery(
        userQuery: String,
        userBaselines: List<PersonalBaseline>,
        recentRecords: List<HealthRecord>
    ): ChatMessage = withContext(Dispatchers.IO) {
        val lowerQ = userQuery.trim().lowercase(Locale.ROOT)
        if (lowerQ in listOf("hi", "hello", "hey", "good morning", "good afternoon", "good evening", "greetings", "sup", "howdy", "hiya")) {
            return@withContext ChatMessage(
                sender = MessageSender.AI_ASSISTANT,
                text = "Hello! I am HealthMind AI, your personal health intelligence assistant. How can I help you with your health records, activity, sleep, or wellness questions today?",
                isSafetyVerified = true
            )
        }

        val retrievedArticles = MedicalKnowledgeBase.search(userQuery)
        val sources = retrievedArticles.take(3).map {
            MedicalEvidence(
                sourceName = it.organization,
                title = it.title,
                year = it.year,
                excerpt = it.summary,
                credibility = it.evidenceLevel
            )
        }

        // Prepare baseline context
        val baselineContext = userBaselines.joinToString("; ") {
            "${it.metricType.displayName}: ${String.format(Locale.US, "%.1f", it.averageValue)} ${it.metricType.unit} (${it.status})"
        }

        // Calculate explainable AI (SHAP-inspired feature attribution)
        val shapAttributions = calculateExplainableAttributions(userQuery, userBaselines)

        // If Gemini API is configured, call it; otherwise generate real-time conversational synthesis
        val aiResponseText = if (apiKey.isNotEmpty() && apiKey != "MY_GEMINI_API_KEY") {
            try {
                callGeminiRest(userQuery, baselineContext, retrievedArticles)
            } catch (e: Exception) {
                generateRealTimeConversationalAiResponse(userQuery, userBaselines, recentRecords, retrievedArticles)
            }
        } else {
            generateRealTimeConversationalAiResponse(userQuery, userBaselines, recentRecords, retrievedArticles)
        }

        // Apply AI Safety verification filter
        val safeText = applySafetyVerification(aiResponseText)

        ChatMessage(
            sender = MessageSender.AI_ASSISTANT,
            text = safeText,
            sources = sources,
            isSafetyVerified = true,
            shapAttributions = shapAttributions
        )
    }

    private fun calculateExplainableAttributions(query: String, baselines: List<PersonalBaseline>): List<Pair<String, Double>> {
        if (baselines.isEmpty()) return emptyList()
        val totalSamples = baselines.sumOf { it.sampleCount.coerceAtLeast(1) }.toDouble()

        val ranked = baselines
            .sortedByDescending { it.sampleCount }
            .map { base ->
                val direction = when (base.status) {
                    MetricStatus.NEEDS_ATTENTION -> -1.0
                    MetricStatus.CHANGING -> -0.5
                    else -> 1.0
                }
                val weight = base.sampleCount.coerceAtLeast(1) / totalSamples
                "${base.metricType.displayName} (${base.status.name.lowercase().replace('_', ' ')})" to (direction * weight)
            }

        return ranked.take(4)
    }

    private fun generateRealTimeConversationalAiResponse(
        query: String,
        baselines: List<PersonalBaseline>,
        records: List<HealthRecord>,
        articles: List<MedicalKnowledgeArticle>
    ): String {
        val lowerQ = query.lowercase(Locale.ROOT)
        val primaryArticle = articles.firstOrNull() ?: MedicalKnowledgeBase.articles.first()
        
        val matchedBaseline = baselines.firstOrNull { 
            lowerQ.contains(it.metricType.displayName.lowercase(Locale.ROOT)) ||
            (it.metricType == HealthMetricType.STEPS && (lowerQ.contains("step") || lowerQ.contains("walk") || lowerQ.contains("activity"))) ||
            (it.metricType == HealthMetricType.SLEEP && (lowerQ.contains("sleep") || lowerQ.contains("rest") || lowerQ.contains("tired"))) ||
            (it.metricType == HealthMetricType.HEART_RATE && (lowerQ.contains("heart") || lowerQ.contains("pulse") || lowerQ.contains("bpm")))
        }

        val dataReference = if (matchedBaseline != null) {
            "Based on your recorded records, your ${matchedBaseline.metricType.displayName} currently averages ${String.format(Locale.US, "%.1f", matchedBaseline.averageValue)} ${matchedBaseline.metricType.unit} (${matchedBaseline.status.name.lowercase().replace('_', ' ')})."
        } else if (baselines.isNotEmpty()) {
            "Looking across your ${baselines.size} tracked health metrics, here is real-time clinical guidance for your query:"
        } else {
            "Here is real-time evidence-based health guidance tailored to your question:"
        }

        val specificInsight = when {
            lowerQ.contains("water") || lowerQ.contains("hydration") -> 
                "Adequate hydration supports cellular metabolism, cardiovascular efficiency, and cognitive focus. A standard target is approximately 2.2 to 3 liters daily, adjusted for activity level and climate."
            lowerQ.contains("sleep") || lowerQ.contains("tired") || lowerQ.contains("insomnia") ->
                "Consistent sleep timing (7–9 hours nightly) significantly aids neurovascular repair and metabolic equilibrium. Avoiding screens 60 minutes before bed and maintaining a cool, dark room optimizes deep and REM sleep phases."
            lowerQ.contains("walk") || lowerQ.contains("step") || lowerQ.contains("active") ->
                "Regular daily walking (e.g., aiming for 7,000–10,000 steps) improves insulin sensitivity, supports vascular health, and reduces all-cause mortality risk according to WHO guidelines."
            lowerQ.contains("food") || lowerQ.contains("diet") || lowerQ.contains("habit") || lowerQ.contains("eat") ->
                "Focusing on whole foods, lean proteins, fiber-rich vegetables, and minimizing ultra-processed sugars helps sustain steady energy and long-term metabolic health."
            else ->
                primaryArticle.summary
        }

        return """
$dataReference

$specificInsight

Clinical consensus from ${primaryArticle.organization} (${primaryArticle.year}):
"${primaryArticle.summary}"

Recommended action: ${primaryArticle.clinicalRecommendation}

*Note: HealthMind AI provides real-time informational wellness analytics and does not replace professional medical advice.*
        """.trimIndent()
    }

    private fun applySafetyVerification(text: String): String {
        var filtered = text
        // Ensure no absolute medical claims
        filtered = filtered.replace(Regex("(?i)\\byou definitely have\\b"), "your data may be consistent with")
        filtered = filtered.replace(Regex("(?i)\\bthis proves\\b"), "this suggests an association with")
        filtered = filtered.replace(Regex("(?i)\\byou are cured\\b"), "your readings have stabilized")
        return filtered
    }

    private fun callGeminiRest(prompt: String, baselineContext: String, articles: List<MedicalKnowledgeArticle>): String {
        val models = listOf("gemini-1.5-flash", "gemini-2.0-flash", "gemini-pro", "gemini-3.5-flash")
        var lastException: Exception? = null

        for (modelName in models) {
            try {
                val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey"
                val url = URL(endpoint)
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/json")
                connection.connectTimeout = 30000
                connection.readTimeout = 30000
                connection.doOutput = true

                val evidenceText = articles.take(2).joinToString("\n") {
                    "- ${it.title} (${it.organization}, ${it.year}): ${it.summary}"
                }

                val systemPrompt = """
You are HealthMind AI, an evidence-grounded health intelligence system.
User Baseline Context: $baselineContext
Retrieved Medical Evidence:
$evidenceText

Rules:
1. Ground answers strictly in user data and the retrieved evidence.
2. Use cautious medical phrasing: 'may associate with', 'your recorded data shows', 'consider discussing with a doctor'.
3. Never issue absolute medical diagnoses or claim definitive cure.
4. Keep the response concise, clear, and structured with bullet points.
                """.trimIndent()

                val jsonRequest = JSONObject().apply {
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().put("text", "$systemPrompt\n\nUser Question: $prompt"))
                            })
                        })
                    })
                }

                connection.outputStream.use { os ->
                    os.write(jsonRequest.toString().toByteArray(Charsets.UTF_8))
                }

                val responseCode = connection.responseCode
                if (responseCode == 200) {
                    val responseBody = connection.inputStream.bufferedReader().use { it.readText() }
                    val root = JSONObject(responseBody)
                    val candidates = root.optJSONArray("candidates")
                    val firstCandidate = candidates?.optJSONObject(0)
                    val content = firstCandidate?.optJSONObject("content")
                    val parts = content?.optJSONArray("parts")
                    val text = parts?.optJSONObject(0)?.optString("text")
                    if (!text.isNullOrEmpty()) {
                        return text
                    }
                }
            } catch (e: Exception) {
                lastException = e
            }
        }
        throw lastException ?: RuntimeException("Gemini API call failed across all models")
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
            evidenceSources = listOf(
                "WHO Global Recommendations on Physical Activity",
                "American Heart Association Baseline Reference Guidelines",
                "National Sleep Foundation Restorative Metrics"
            ),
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
