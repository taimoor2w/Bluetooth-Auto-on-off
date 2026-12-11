package com.bluetoothautooff.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bluetoothautooff.app.domain.model.AppSettings
import com.bluetoothautooff.app.domain.model.ExecutionPreferenceMode
import com.bluetoothautooff.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

interface SettingsRepository {
    val settingsFlow: Flow<AppSettings>

    suspend fun setPreferenceMode(mode: ExecutionPreferenceMode)
    suspend fun setAllowFallback(enabled: Boolean)
    suspend fun setRootEnabled(enabled: Boolean)
    suspend fun setShowPersistentNotification(enabled: Boolean)
    suspend fun setNotifyOnSuccess(enabled: Boolean)
    suspend fun setNotifyOnFailure(enabled: Boolean)
    suspend fun setExecuteMissedOnBoot(enabled: Boolean)
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setCustomDurationMinutes(minutes: Int)
}

class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>
) : SettingsRepository {

    constructor(context: Context) : this(context.settingsDataStore)

    private object Keys {
        val PREFERENCE_MODE = stringPreferencesKey("preference_mode")
        val ALLOW_FALLBACK = booleanPreferencesKey("allow_fallback")
        val ROOT_ENABLED = booleanPreferencesKey("root_enabled")
        val SHOW_PERSISTENT_NOTIFICATION = booleanPreferencesKey("show_persistent_notification")
        val NOTIFY_ON_SUCCESS = booleanPreferencesKey("notify_on_success")
        val NOTIFY_ON_FAILURE = booleanPreferencesKey("notify_on_failure")
        val EXECUTE_MISSED_ON_BOOT = booleanPreferencesKey("execute_missed_on_boot")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val CUSTOM_DURATION_MINUTES = intPreferencesKey("custom_duration_minutes")
    }

    override val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val modeName = prefs[Keys.PREFERENCE_MODE]
            val mode = runCatching {
                if (modeName != null) ExecutionPreferenceMode.valueOf(modeName)
                else ExecutionPreferenceMode.AUTO
            }.getOrDefault(ExecutionPreferenceMode.AUTO)

            val themeName = prefs[Keys.THEME_MODE]
            val theme = runCatching {
                if (themeName != null) ThemeMode.valueOf(themeName)
                else ThemeMode.SYSTEM
            }.getOrDefault(ThemeMode.SYSTEM)

            AppSettings(
                preferenceMode = mode,
                allowFallback = prefs[Keys.ALLOW_FALLBACK] ?: true,
                rootEnabled = prefs[Keys.ROOT_ENABLED] ?: false,
                showPersistentNotification = prefs[Keys.SHOW_PERSISTENT_NOTIFICATION] ?: true,
                notifyOnSuccess = prefs[Keys.NOTIFY_ON_SUCCESS] ?: true,
                notifyOnFailure = prefs[Keys.NOTIFY_ON_FAILURE] ?: true,
                executeMissedOnBoot = prefs[Keys.EXECUTE_MISSED_ON_BOOT] ?: false,
                themeMode = theme,
                dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
                customDurationMinutes = (prefs[Keys.CUSTOM_DURATION_MINUTES] ?: 20).coerceIn(1, 720)
            )
        }

    override suspend fun setPreferenceMode(mode: ExecutionPreferenceMode) {
        dataStore.edit { it[Keys.PREFERENCE_MODE] = mode.name }
    }

    override suspend fun setAllowFallback(enabled: Boolean) {
        dataStore.edit { it[Keys.ALLOW_FALLBACK] = enabled }
    }

    override suspend fun setRootEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ROOT_ENABLED] = enabled }
    }

    override suspend fun setShowPersistentNotification(enabled: Boolean) {
        dataStore.edit { it[Keys.SHOW_PERSISTENT_NOTIFICATION] = enabled }
    }

    override suspend fun setNotifyOnSuccess(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFY_ON_SUCCESS] = enabled }
    }

    override suspend fun setNotifyOnFailure(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFY_ON_FAILURE] = enabled }
    }

    override suspend fun setExecuteMissedOnBoot(enabled: Boolean) {
        dataStore.edit { it[Keys.EXECUTE_MISSED_ON_BOOT] = enabled }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setCustomDurationMinutes(minutes: Int) {
        dataStore.edit { it[Keys.CUSTOM_DURATION_MINUTES] = minutes.coerceIn(1, 720) }
    }
}
