package com.example.sos

import android.app.Activity
import android.app.PendingIntent
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Looper
import android.provider.Settings
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.CancellationTokenSource
import com.example.data.local.SosHistoryEntity
import com.example.data.repository.HealthRepository
import com.example.domain.model.EmergencyContact
import com.example.domain.model.SosLocationPoint
import com.example.domain.model.SosSession
import com.example.firebase.FirestoreSyncManager
import com.google.android.gms.location.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class SosActivationState {
    IDLE,
    COUNTDOWN,
    ACTIVE,
    STOPPED
}

class SosManager(
    private val context: Context,
    private val repository: HealthRepository,
    private val scope: CoroutineScope
) {
    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)
    private val firestoreSync = FirestoreSyncManager(context)

    private val _activationState = MutableStateFlow(SosActivationState.IDLE)
    val activationState: StateFlow<SosActivationState> = _activationState.asStateFlow()

    private val _countdownRemaining = MutableStateFlow(5)
    val countdownRemaining: StateFlow<Int> = _countdownRemaining.asStateFlow()

    private val _currentSession = MutableStateFlow<SosSession?>(null)
    val currentSession: StateFlow<SosSession?> = _currentSession.asStateFlow()

    private val _locationHistory = MutableStateFlow<List<SosLocationPoint>>(emptyList())
    val locationHistory: StateFlow<List<SosLocationPoint>> = _locationHistory.asStateFlow()

    private val _locationStatusMessage = MutableStateFlow<String?>("Location ready")
    val locationStatusMessage: StateFlow<String?> = _locationStatusMessage.asStateFlow()

    private val _alertDeliveryStatus = MutableStateFlow<String?>(null)
    val alertDeliveryStatus: StateFlow<String?> = _alertDeliveryStatus.asStateFlow()

    private data class SmsBatch(
        val expectedParts: Int,
        val contactNamesByPhone: Map<String, String>,
        val message: String,
        var completedParts: Int = 0,
        val failedPhones: MutableSet<String> = mutableSetOf()
    )

    private val smsSentAction = "${context.packageName}.SOS_SMS_SENT"
    private val nextSmsRequestCode = AtomicInteger(10_000)
    private val pendingSmsBatches = ConcurrentHashMap<String, SmsBatch>()
    private val smsSentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val sessionId = intent?.getStringExtra(EXTRA_SMS_SESSION_ID) ?: return
            val phone = intent.getStringExtra(EXTRA_SMS_PHONE) ?: return
            recordSmsPartResult(sessionId, phone, resultCode == Activity.RESULT_OK)
        }
    }

    private var countdownJob: Job? = null
    private var locationCallback: LocationCallback? = null

    // Track real location values - never hardcoded
    private var realLatitude: Double? = null
    private var realLongitude: Double? = null
    private var realAccuracy: Float? = null
    private var realLocationTimestamp: Long? = null
    private var lastPreparedAlertMessage: String? = null
    private var lastPreparedAlertRecipients: List<String> = emptyList()

    init {
        activeInstance = this
        ContextCompat.registerReceiver(
            context.applicationContext,
            smsSentReceiver,
            IntentFilter(smsSentAction),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        requestSingleLocationUpdate()
    }

    fun hasLocationPermission(): Boolean {
        val fineLocation = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseLocation = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fineLocation || coarseLocation
    }

    fun createLocationSettingsIntent(): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @SuppressLint("MissingPermission")
    fun requestSingleLocationUpdate() {
        if (!hasLocationPermission()) {
            _locationStatusMessage.value = "Location permission required for SOS"
            return
        }

        try {
            fusedLocationClient.lastLocation.addOnSuccessListener { location: Location? ->
                if (location != null) {
                    updateLocationState(location.latitude, location.longitude, location.accuracy, timestamp = location.time)
                    _locationStatusMessage.value = "GPS Location Acquired (±${location.accuracy.toInt()}m)"
                } else {
                    _locationStatusMessage.value = "Awaiting GPS satellite fix"
                }
            }.addOnFailureListener {
                _locationStatusMessage.value = "Unable to get current location: ${it.message}"
            }
        } catch (e: Exception) {
            _locationStatusMessage.value = "Location error: ${e.message}"
        }
    }

    fun startCountdown(
        selectedContacts: List<EmergencyContact> = emptyList(),
        userName: String = "User"
    ) {
        if (_activationState.value != SosActivationState.IDLE) return

        if (!hasLocationPermission()) {
            _locationStatusMessage.value = "Live location cannot be shared until location permission is enabled."
            return
        }

        requestSingleLocationUpdate()
        _activationState.value = SosActivationState.COUNTDOWN
        _countdownRemaining.value = 5

        countdownJob?.cancel()
        countdownJob = scope.launch {
            for (i in 5 downTo 1) {
                _countdownRemaining.value = i
                delay(1000L)
            }
            activateSos(selectedContacts, userName)
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        _activationState.value = SosActivationState.IDLE
        _countdownRemaining.value = 5
    }

    @SuppressLint("MissingPermission")
    fun activateSos(
        selectedContacts: List<EmergencyContact> = emptyList(),
        userName: String = "User"
    ) {
        if (_activationState.value == SosActivationState.ACTIVE) return
        countdownJob?.cancel()
        _alertDeliveryStatus.value = "Preparing emergency alert…"

        // Generate cryptographically secure unguessable session token
        val secureRandom = SecureRandom()
        val randomBytes = ByteArray(16)
        secureRandom.nextBytes(randomBytes)
        val sessionToken = randomBytes.fold("") { str, it -> str + "%02x".format(it) }

        // Only generate a public tracking URL when a controlled base URL is
        // configured at build time. Never fabricate a domain.
        val trackingUrl = if (com.example.BuildConfig.TRACKING_BASE_URL.isNotBlank()) {
            "${com.example.BuildConfig.TRACKING_BASE_URL}/sos/$sessionToken"
        } else {
            ""
        }
        val sessionId = "sos_${System.currentTimeMillis()}_${sessionToken.take(8)}"

        val initialLat = realLatitude ?: 0.0
        val initialLng = realLongitude ?: 0.0
        val initialAcc = realAccuracy ?: 0f

        val session = SosSession(
            sessionId = sessionId,
            startTime = System.currentTimeMillis(),
            isActive = true,
            currentLatitude = initialLat,
            currentLongitude = initialLng,
            batteryLevel = getBatteryLevel(),
            networkStatus = getNetworkStatus(),
            contactsNotified = selectedContacts.map { it.name },
            trackingToken = trackingUrl
        )
        _currentSession.value = session
        _activationState.value = SosActivationState.ACTIVE

        if (realLatitude != null && realLongitude != null) {
            _locationHistory.value = listOf(
                SosLocationPoint(
                    latitude = realLatitude!!,
                    longitude = realLongitude!!,
                    accuracy = realAccuracy ?: 10f,
                    timestamp = System.currentTimeMillis()
                )
            )
        }

        // 1. Sync initial session to Firestore
        val currentUserId = (context.getSharedPreferences("healthmind_auth_prefs", Context.MODE_PRIVATE)
            .getString("user_uid", null)) ?: "user_${session.sessionId.takeLast(6)}"
        scope.launch {
            firestoreSync.publishSosSession(session, currentUserId)
        }

        // 2. Start the foreground SOS Location Tracking Service
        SosLocationService.start(context, session.sessionId, currentUserId)

        startRealTimeTracking()
        scope.launch {
            // Give the high-accuracy provider a short chance to acquire a current fix before
            // opening the message composer. The SOS session and tracking service start immediately.
            val freshLocation = currentLocationForSos()
            if (freshLocation != null && _currentSession.value?.sessionId == sessionId) {
                updateLocationState(
                    freshLocation.latitude,
                    freshLocation.longitude,
                    freshLocation.accuracy,
                    timestamp = freshLocation.time
                )
                _currentSession.value?.let { updatedSession ->
                    firestoreSync.publishSosSession(updatedSession, currentUserId)
                }
            }
            if (_activationState.value == SosActivationState.ACTIVE && _currentSession.value?.sessionId == sessionId) {
                broadcastSosAlert(selectedContacts, userName, trackingUrl)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRealTimeTracking() {
        if (!hasLocationPermission()) return

        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            7000L // 7 seconds interval
        ).setMinUpdateIntervalMillis(5000L).build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                updateLocationState(loc.latitude, loc.longitude, loc.accuracy, timestamp = loc.time)
            }
        }

        try {
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback!!,
                Looper.getMainLooper()
            )
        } catch (e: Exception) {
            _locationStatusMessage.value = "Tracking update error: ${e.message}"
        }
    }

    private fun broadcastSosAlert(
        contacts: List<EmergencyContact>,
        userName: String,
        trackingUrl: String
    ) {
        val alertTime = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date())
        val lat = realLatitude
        val lng = realLongitude
        val locationTime = realLocationTimestamp
        val locationLine = if (lat != null && lng != null && lat.isFinite() && lng.isFinite()) {
            val coordinates = String.format(Locale.US, "%.5f,%.5f", lat, lng)
            val mapLink = "https://maps.google.com/?q=$coordinates"
            val isRecent = locationTime != null && System.currentTimeMillis() - locationTime <= 120_000L
            if (isRecent) {
                "My location: $mapLink"
            } else {
                val fixTime = locationTime?.let {
                    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(it))
                } ?: "time unknown"
                "Last known location ($fixTime): $mapLink"
            }
        } else {
            "Location unavailable so far; SOS tracking is still active."
        }
        val alertMessage = buildString {
            append("SOS ALERT: $userName needs help. HealthMind AI SOS activated.\n")
            append(locationLine)
            append("\nAlert time: $alertTime")
            if (trackingUrl.isNotBlank()) append("\nLive tracking: $trackingUrl")
        }

        val recipients = contacts.mapNotNull { contact ->
            normalizeEmergencyPhone(contact.phone)?.let { it to contact.name }
        }.distinctBy { it.first }
        lastPreparedAlertMessage = alertMessage
        lastPreparedAlertRecipients = recipients.map { it.first }

        if (recipients.isEmpty()) {
            _alertDeliveryStatus.value = if (contacts.isEmpty()) {
                "No emergency contact is selected. Choose an app to share the alert."
            } else {
                "The selected contact number is invalid. Check the saved number, or share the alert manually."
            }
            openSosShareSheet(alertMessage)
            return
        }

        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            _alertDeliveryStatus.value = "Messages is open with the alert ready. Tap Send; HealthMind has not sent it yet."
            openSosMessageComposer(recipients.map { it.first }, alertMessage)
            return
        }

        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_MESSAGING)) {
            _alertDeliveryStatus.value = "This device can’t send SMS. Messages is open so you can send the alert manually."
            openSosMessageComposer(recipients.map { it.first }, alertMessage)
            return
        }

        sendEmergencySms(recipients, alertMessage, _currentSession.value?.sessionId ?: return)
    }

    private fun normalizeEmergencyPhone(value: String): String? {
        val trimmed = value.trim()
        val digits = trimmed.filter(Char::isDigit)
        if (digits.length !in 7..15) return null
        return when {
            trimmed.startsWith("00") -> "+${digits.drop(2)}"
            trimmed.startsWith("+") -> "+$digits"
            else -> digits
        }
    }

    fun retrySosAlertInMessages() {
        val message = lastPreparedAlertMessage ?: return
        if (lastPreparedAlertRecipients.isEmpty()) return
        _alertDeliveryStatus.value = "Messages is open with the alert ready. Tap Send to retry."
        openSosMessageComposer(lastPreparedAlertRecipients, message)
    }

    @SuppressLint("MissingPermission")
    private fun sendEmergencySms(
        recipients: List<Pair<String, String>>,
        message: String,
        sessionId: String
    ) {
        val smsManager = runCatching {
            context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
        }.getOrElse {
            _alertDeliveryStatus.value = "Couldn’t access the SMS service. Opening Messages to send the alert."
            openSosMessageComposer(recipients.map { it.first }, message)
            return
        }

        val recipientParts = recipients.mapNotNull { (phone, name) ->
            runCatching { Triple(phone, name, smsManager.divideMessage(message)) }.getOrNull()
        }
        if (recipientParts.isEmpty()) {
            _alertDeliveryStatus.value = "Couldn’t prepare the SMS. Opening Messages to send the alert."
            openSosMessageComposer(recipients.map { it.first }, message)
            return
        }

        val expectedParts = recipientParts.sumOf { it.third.size }
        val batch = SmsBatch(
            expectedParts = expectedParts,
            contactNamesByPhone = recipientParts.associate { it.first to it.second },
            message = message
        )
        pendingSmsBatches[sessionId] = batch
        _alertDeliveryStatus.value = "Sending SOS SMS to ${recipientParts.size} saved contact(s)…"

        val pendingIntentFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        recipientParts.forEach { (phone, _, parts) ->
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            parts.forEach {
                val sentIntent = Intent(smsSentAction)
                    .setPackage(context.packageName)
                    .putExtra(EXTRA_SMS_SESSION_ID, sessionId)
                    .putExtra(EXTRA_SMS_PHONE, phone)
                sentIntents += PendingIntent.getBroadcast(
                    context.applicationContext,
                    nextSmsRequestCode.incrementAndGet(),
                    sentIntent,
                    pendingIntentFlags
                )
            }

            try {
                smsManager.sendMultipartTextMessage(phone, null, parts, sentIntents, null)
            } catch (_: Exception) {
                repeat(parts.size) { recordSmsPartResult(sessionId, phone, success = false) }
            }
        }

        scope.launch {
            delay(45_000L)
            if (pendingSmsBatches.remove(sessionId) == null) return@launch
            _alertDeliveryStatus.value = "Android did not confirm SMS submission. Check Messages before retrying to avoid a duplicate alert."
        }
    }

    private fun recordSmsPartResult(sessionId: String, phone: String, success: Boolean) {
        val batch = pendingSmsBatches[sessionId] ?: return
        var completed = false
        var failedPhones = emptyList<String>()
        synchronized(batch) {
            batch.completedParts++
            if (!success) batch.failedPhones += phone
            completed = batch.completedParts >= batch.expectedParts
            if (completed) failedPhones = batch.failedPhones.toList()
        }
        if (!completed) return

        pendingSmsBatches.remove(sessionId)
        if (failedPhones.isEmpty()) {
            _alertDeliveryStatus.value = "SMS accepted by Android for ${batch.contactNamesByPhone.size} contact(s). Carrier delivery is not confirmed."
        } else {
            val failedNames = failedPhones.mapNotNull(batch.contactNamesByPhone::get)
            val failedLabel = failedNames.takeIf { it.isNotEmpty() }?.joinToString() ?: "a contact"
            _alertDeliveryStatus.value = "SMS could not be submitted for $failedLabel. Opening Messages so you can retry."
            openSosMessageComposer(failedPhones, batch.message)
        }
    }

    private fun openSosShareSheet(alertMessage: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, alertMessage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share Emergency SOS Alert").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }

    private fun openSosMessageComposer(phoneNumbers: List<String>, alertMessage: String) {
        if (phoneNumbers.isEmpty()) {
            openSosShareSheet(alertMessage)
            return
        }
        val smsIntent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:" + phoneNumbers.distinct().joinToString(";"))
            putExtra("sms_body", alertMessage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(smsIntent) }
            .onFailure { openSosShareSheet(alertMessage) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocationForSos(): Location? {
        if (!hasLocationPermission()) return null
        val cancellationTokenSource = CancellationTokenSource()
        return try {
            withTimeoutOrNull(2_500L) {
                fusedLocationClient.getCurrentLocation(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    cancellationTokenSource.token
                ).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            cancellationTokenSource.cancel()
        }
    }

    private fun updateLocationState(
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        battery: Int = getBatteryLevel(),
        network: String = getNetworkStatus(),
        timestamp: Long = System.currentTimeMillis()
    ) {
        realLatitude = latitude
        realLongitude = longitude
        realAccuracy = accuracy
        realLocationTimestamp = timestamp.takeIf { it > 0L } ?: System.currentTimeMillis()
        _locationHistory.value = _locationHistory.value + SosLocationPoint(
            latitude = latitude,
            longitude = longitude,
            accuracy = accuracy,
            timestamp = realLocationTimestamp!!
        )
        _currentSession.value = _currentSession.value?.copy(
            currentLatitude = latitude,
            currentLongitude = longitude,
            batteryLevel = battery,
            networkStatus = network
        )
    }

    fun stopSos() {
        locationCallback?.let {
            fusedLocationClient.removeLocationUpdates(it)
        }
        locationCallback = null

        // Stop foreground location service
        SosLocationService.stop(context)

        val session = _currentSession.value
        if (session != null) {
            firestoreSync.terminateSosSession(session.sessionId)
            val endTime = System.currentTimeMillis()
            scope.launch {
                repository.addSosHistory(
                    SosHistoryEntity(
                        id = session.sessionId,
                        startTime = session.startTime,
                        endTime = endTime,
                        lastLatitude = session.currentLatitude,
                        lastLongitude = session.currentLongitude,
                        contactsNotifiedCount = session.contactsNotified.size,
                        trackingUrl = session.trackingToken
                    )
                )
            }
        }

        countdownJob?.cancel()
        _activationState.value = SosActivationState.IDLE
        _currentSession.value = null
        _locationHistory.value = emptyList()
        _alertDeliveryStatus.value = null
    }

    fun handleServiceLocationUpdate(
        lat: Double,
        lng: Double,
        accuracy: Float,
        battery: Int,
        network: String
    ) {
        updateLocationState(lat, lng, accuracy, battery, network)
    }

    private fun getBatteryLevel(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        return bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 85
    }

    private fun getNetworkStatus(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(network)
        return when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi Connected"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile Data / GPS Active"
            else -> "Offline / Local Mode"
        }
    }

    companion object {
        private const val EXTRA_SMS_SESSION_ID = "sos_sms_session_id"
        private const val EXTRA_SMS_PHONE = "sos_sms_phone"

        private var activeInstance: SosManager? = null

        fun updateLiveLocationFromService(
            latitude: Double,
            longitude: Double,
            accuracy: Float,
            battery: Int,
            network: String
        ) {
            activeInstance?.handleServiceLocationUpdate(latitude, longitude, accuracy, battery, network)
        }
    }
}
