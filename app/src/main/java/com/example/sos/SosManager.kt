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
import com.example.data.local.SosHistoryEntity
import com.example.data.repository.HealthRepository
import com.example.domain.model.EmergencyContact
import com.example.domain.model.SosLocationPoint
import com.example.domain.model.SosSession
import com.example.firebase.FirestoreSyncManager
import com.google.android.gms.location.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.*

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

    private var countdownJob: Job? = null
    private var locationCallback: LocationCallback? = null

    // Track real location values - never hardcoded
    private var realLatitude: Double? = null
    private var realLongitude: Double? = null
    private var realAccuracy: Float? = null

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
                    realLatitude = location.latitude
                    realLongitude = location.longitude
                    realAccuracy = location.accuracy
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
        countdownJob?.cancel()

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
        broadcastSosAlert(selectedContacts, userName, trackingUrl)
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
                realLatitude = loc.latitude
                realLongitude = loc.longitude
                realAccuracy = loc.accuracy

                val point = SosLocationPoint(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    accuracy = loc.accuracy,
                    timestamp = System.currentTimeMillis()
                )
                _locationHistory.value = _locationHistory.value + point

                _currentSession.value = _currentSession.value?.copy(
                    currentLatitude = loc.latitude,
                    currentLongitude = loc.longitude,
                    batteryLevel = getBatteryLevel(),
                    networkStatus = getNetworkStatus()
                )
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
        val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
        val lat = realLatitude
        val lng = realLongitude
        val locationLine = if (lat != null && lng != null) {
            val acc = realAccuracy
            val accText = if (acc != null && acc > 0f) " (±${acc.toInt()} m)" else ""
            "Last known location: https://maps.google.com/?q=$lat,$lng$accText (at $timeFmt)"
        } else {
            "No GPS fix was available when the alert was triggered."
        }
        val linkLine = if (trackingUrl.isNotBlank()) {
            "Live tracking link: $trackingUrl"
        } else {
            "Live tracking links are not configured yet."
        }
        val alertMessage = "HEALTHMIND AI SOS ALERT: $userName has activated an emergency SOS alert. $linkLine $locationLine"

        val phoneNumbers = contacts.map { it.phone.filter { ch -> ch.isDigit() || ch == '+' } }.filter { it.isNotBlank() }
        if (phoneNumbers.isNotEmpty()) {
            val smsIntent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("smsto:" + phoneNumbers.joinToString(";"))
                putExtra("sms_body", alertMessage)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(smsIntent)
            } catch (e: Exception) {
                // Fallback to general share intent if default SMS app is not available
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, alertMessage)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(Intent.createChooser(shareIntent, "Share Emergency SOS Alert").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                } catch (ex: Exception) {
                    // Ignore
                }
            }
        }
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
    }

    fun handleServiceLocationUpdate(
        lat: Double,
        lng: Double,
        accuracy: Float,
        battery: Int,
        network: String
    ) {
        realLatitude = lat
        realLongitude = lng
        realAccuracy = accuracy

        val point = SosLocationPoint(
            latitude = lat,
            longitude = lng,
            accuracy = accuracy,
            timestamp = System.currentTimeMillis()
        )
        _locationHistory.value = _locationHistory.value + point

        _currentSession.value = _currentSession.value?.copy(
            currentLatitude = lat,
            currentLongitude = lng,
            batteryLevel = battery,
            networkStatus = network
        )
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
