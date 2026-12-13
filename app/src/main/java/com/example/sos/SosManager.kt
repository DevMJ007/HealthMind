package com.example.sos

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Looper
import android.provider.Settings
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.*

enum class SosActivationState {
    IDLE,
    COUNTDOWN,
    ACTIVE,
    STOPPED
}

data class SosSmsComposerRequest(
    val id: String,
    val recipients: List<String>,
    val message: String
)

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
    private val smsComposerChannel = Channel<SosSmsComposerRequest>(Channel.BUFFERED)
    val smsComposerRequests = smsComposerChannel.receiveAsFlow()

    private var countdownJob: Job? = null
    private var locationCallback: LocationCallback? = null

    // Track real location values - never hardcoded
    private var realLatitude: Double? = null
    private var realLongitude: Double? = null
    private var realAccuracy: Float? = null
    private var realLocationTimestamp: Long? = null
    private var lastPreparedAlertMessage: String? = null
    private var lastPreparedAlertRecipients: List<String> = emptyList()
    private var latestSmsRequestId: String? = null

    init {
        activeInstance = this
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

    fun notifyLocationPermissionRequired() {
        _locationStatusMessage.value = "Allow precise or approximate location to include your map link in the SOS text."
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
        if (!hasLocationPermission()) {
            notifyLocationPermissionRequired()
            _alertDeliveryStatus.value = "SOS was not started. Allow location access so the SMS can include your map link, then try again."
            return
        }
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
                    // Cloud persistence can remain pending while offline. It must not hold
                    // the user's SMS alert behind a Firestore acknowledgement.
                    scope.launch { firestoreSync.publishSosSession(updatedSession, currentUserId) }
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

        val composerOpened = openSosMessageComposer(recipients.map { it.first }, alertMessage)
        _alertDeliveryStatus.value = if (composerOpened) {
            "SMS is open with the SOS and map link addressed to your saved contact(s). Review it and tap Send."
        } else {
            "No SMS app could open. Your SOS tracking is active; use Open Messages to retry or share the alert manually."
        }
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
        val composerOpened = openSosMessageComposer(lastPreparedAlertRecipients, message)
        _alertDeliveryStatus.value = if (composerOpened) {
            "SMS is open with the SOS and map link ready. Tap Send to retry."
        } else {
            "No SMS app could open. Your SOS tracking is active; use Share to send the alert manually."
        }
    }

    fun onSmsComposerLaunchResult(requestId: String, openedRecipientCount: Int) {
        if (requestId != latestSmsRequestId) return
        _alertDeliveryStatus.value = when {
            openedRecipientCount <= 0 ->
                "No SMS app could open. SOS tracking is active; install or select a messaging app, then retry."
            openedRecipientCount < lastPreparedAlertRecipients.size ->
                "SMS opened for one saved contact. This messaging app did not accept the full recipient list; tap Send, then retry for the other contacts."
            else ->
                "SMS opened with the SOS alert and map link addressed to your saved contact(s). Review it and tap Send."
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

    private fun openSosMessageComposer(phoneNumbers: List<String>, alertMessage: String): Boolean {
        val recipients = phoneNumbers.mapNotNull(::normalizeEmergencyPhone).distinct()
        if (recipients.isEmpty()) return false
        val request = SosSmsComposerRequest(
            id = UUID.randomUUID().toString(),
            recipients = recipients,
            message = alertMessage
        )
        latestSmsRequestId = request.id
        _alertDeliveryStatus.value = "Opening your SMS app with the emergency alert…"
        scope.launch { smsComposerChannel.send(request) }
        return true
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
