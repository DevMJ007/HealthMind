package com.example.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "healthmind_settings")

data class HealthGoals(
    val dailySteps: Float = 10000f,
    val sleepHours: Float = 8f,
    val hydrationMl: Float = 2500f
)

data class NotificationPrefs(
    val healthSummaries: Boolean = true,
    val healthReminders: Boolean = false,
    val goalReminders: Boolean = false,
    val sosStatus: Boolean = true
)

/**
 * Local persistence for global app preferences. Theme, units, sync and
 * notification preferences are device-local; they are intentionally not
 * tied to a Firebase UID so a fresh install behaves predictably.
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val UNITS = stringPreferencesKey("units")
        val AUTO_SYNC = booleanPreferencesKey("auto_sync")
        val GOAL_STEPS = floatPreferencesKey("goal_steps")
        val GOAL_SLEEP = floatPreferencesKey("goal_sleep")
        val GOAL_HYDRATION = floatPreferencesKey("goal_hydration")
        val NOTIF_SUMMARIES = booleanPreferencesKey("notif_summaries")
        val NOTIF_REMINDERS = booleanPreferencesKey("notif_reminders")
        val NOTIF_GOALS = booleanPreferencesKey("notif_goals")
        val NOTIF_SOS = booleanPreferencesKey("notif_sos")
    }

    val themeMode: Flow<AppThemeMode> = context.dataStore.data.map { prefs ->
        AppThemeMode.fromName(prefs[Keys.THEME])
    }

    val units: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[Keys.UNITS] ?: "metric"
    }

    val autoSync: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.AUTO_SYNC] ?: true
    }

    val goals: Flow<HealthGoals> = context.dataStore.data.map { prefs ->
        HealthGoals(
            dailySteps = prefs[Keys.GOAL_STEPS] ?: 10000f,
            sleepHours = prefs[Keys.GOAL_SLEEP] ?: 8f,
            hydrationMl = prefs[Keys.GOAL_HYDRATION] ?: 2500f
        )
    }

    val notificationPrefs: Flow<NotificationPrefs> = context.dataStore.data.map { prefs ->
        NotificationPrefs(
            healthSummaries = prefs[Keys.NOTIF_SUMMARIES] ?: true,
            healthReminders = prefs[Keys.NOTIF_REMINDERS] ?: false,
            goalReminders = prefs[Keys.NOTIF_GOALS] ?: false,
            sosStatus = prefs[Keys.NOTIF_SOS] ?: true
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setUnits(units: String) {
        context.dataStore.edit { it[Keys.UNITS] = units }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC] = enabled }
    }

    suspend fun setGoals(goals: HealthGoals) {
        context.dataStore.edit {
            it[Keys.GOAL_STEPS] = goals.dailySteps
            it[Keys.GOAL_SLEEP] = goals.sleepHours
            it[Keys.GOAL_HYDRATION] = goals.hydrationMl
        }
    }

    suspend fun setNotificationPrefs(prefs: NotificationPrefs) {
        context.dataStore.edit {
            it[Keys.NOTIF_SUMMARIES] = prefs.healthSummaries
            it[Keys.NOTIF_REMINDERS] = prefs.healthReminders
            it[Keys.NOTIF_GOALS] = prefs.goalReminders
            it[Keys.NOTIF_SOS] = prefs.sosStatus
        }
    }
}