package com.example.healthconnect

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.annotation.Keep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Reads the device TYPE_STEP_COUNTER sensor when available.
 * The sensor reports a cumulative count since boot; daily totals use a persisted baseline.
 */
@Keep
class StepCounterSensorBridge(private val context: Context) {

    enum class StepDataSource {
        NONE,
        DEVICE_SENSOR,
        HEALTH_CONNECT
    }

    private val sensorManager: SensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val stepCounterSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    private val prefs: SharedPreferences =
        context.getSharedPreferences("healthmind_sensor_steps", Context.MODE_PRIVATE)

    private val _dailySteps = MutableStateFlow(0L)
    val dailyStepsFlow: StateFlow<Long> = _dailySteps.asStateFlow()

    private val _lastUpdateTime = MutableStateFlow(0L)
    val lastUpdateTime: StateFlow<Long> = _lastUpdateTime.asStateFlow()

    private val _trackingAvailable = MutableStateFlow(stepCounterSensor != null)
    val trackingAvailable: StateFlow<Boolean> = _trackingAvailable.asStateFlow()

    private val _activeSource = MutableStateFlow(StepDataSource.NONE)
    val activeSource: StateFlow<StepDataSource> = _activeSource.asStateFlow()

    private var isRegistered = false

    private val stepListener: SensorEventListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

        override fun onSensorChanged(event: SensorEvent) {
            if (event.values.isEmpty()) return
            val cumulative = event.values[0].toLong()
            ensureDailyBaseline(cumulative)
            val baseline = prefs.getLong("daily_step_baseline", cumulative)
            val daily = (cumulative - baseline).coerceAtLeast(0L)
            prefs.edit().putLong("sensor_cumulative", cumulative).apply()
            _dailySteps.value = daily
            _lastUpdateTime.value = System.currentTimeMillis()
            if (_activeSource.value != StepDataSource.HEALTH_CONNECT) {
                _activeSource.value = StepDataSource.DEVICE_SENSOR
            }
        }
    }

    val isSensorAvailable: Boolean get() = stepCounterSensor != null

    fun startTracking() {
        if (stepCounterSensor == null) {
            _trackingAvailable.value = false
            return
        }
        val cumulative = prefs.getLong("sensor_cumulative", -1L)
        if (cumulative >= 0) {
            ensureDailyBaseline(cumulative)
            val baseline = prefs.getLong("daily_step_baseline", cumulative)
            _dailySteps.value = (cumulative - baseline).coerceAtLeast(0L)
        }
        if (!isRegistered) {
            sensorManager.registerListener(stepListener, stepCounterSensor, SensorManager.SENSOR_DELAY_UI)
            isRegistered = true
        }
    }

    fun stopTracking() {
        if (isRegistered) {
            sensorManager.unregisterListener(stepListener)
            isRegistered = false
        }
    }

    /** Prefer Health Connect total when provided; never add both sources. */
    fun publishAuthoritativeDailySteps(total: Long, source: StepDataSource) {
        if (total <= 0) return
        _dailySteps.value = total
        _activeSource.value = source
        _lastUpdateTime.value = System.currentTimeMillis()
    }

    fun clearAuthoritativeOverride() {
        if (_activeSource.value == StepDataSource.HEALTH_CONNECT) {
            _activeSource.value = if (isSensorAvailable) StepDataSource.DEVICE_SENSOR else StepDataSource.NONE
        }
    }

    fun currentDailySteps(): Long = _dailySteps.value

    private fun ensureDailyBaseline(currentCumulative: Long) {
        val zone = ZoneId.systemDefault()
        val todayStart = ZonedDateTime.now(zone).truncatedTo(ChronoUnit.DAYS).toInstant().toEpochMilli()
        val lastDay = prefs.getLong("daily_reset_day", 0L)
        val lastBaseline = prefs.getLong("daily_step_baseline", currentCumulative)

        if (lastDay != todayStart) {
            prefs.edit()
                .putLong("daily_reset_day", todayStart)
                .putLong("daily_step_baseline", currentCumulative)
                .apply()
            return
        }

        // Reboot detection: cumulative dropped below baseline
        if (currentCumulative < lastBaseline) {
            prefs.edit().putLong("daily_step_baseline", currentCumulative).apply()
        }
    }
}
