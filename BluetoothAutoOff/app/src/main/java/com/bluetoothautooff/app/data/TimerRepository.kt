package com.bluetoothautooff.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bluetoothautooff.app.domain.model.PersistedTimerState
import com.bluetoothautooff.app.domain.model.TimerStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

interface TimerRepository {
    val timerStateFlow: Flow<PersistedTimerState>

    suspend fun getCurrent(): PersistedTimerState
    suspend fun save(state: PersistedTimerState)
}

class DataStoreTimerRepository(
    private val dataStore: DataStore<Preferences>
) : TimerRepository {

    constructor(context: Context) : this(context.timerDataStore)

    private object Keys {
        val STATUS = stringPreferencesKey("timer_status")
        val SELECTED_DURATION_MIN = intPreferencesKey("selected_duration_minutes")
        val TOTAL_DURATION_MS = longPreferencesKey("total_duration_millis")
        val TARGET_END_MS = longPreferencesKey("target_end_epoch_millis")
        val PAUSED_REMAINING_MS = longPreferencesKey("remaining_millis_when_paused")
        val STARTED_AT_MS = longPreferencesKey("started_at_epoch_millis")
    }

    override val timerStateFlow: Flow<PersistedTimerState> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val statusName = prefs[Keys.STATUS]
            val status = runCatching {
                if (statusName != null) TimerStatus.valueOf(statusName) else TimerStatus.IDLE
            }.getOrDefault(TimerStatus.IDLE)

            val selectedMinutes = (prefs[Keys.SELECTED_DURATION_MIN] ?: 15).coerceIn(1, 720)
            PersistedTimerState(
                status = status,
                selectedDurationMinutes = selectedMinutes,
                totalDurationMillis = prefs[Keys.TOTAL_DURATION_MS] ?: (selectedMinutes * 60_000L),
                targetEndEpochMillis = prefs[Keys.TARGET_END_MS] ?: 0L,
                remainingMillisWhenPaused = prefs[Keys.PAUSED_REMAINING_MS] ?: 0L,
                startedAtEpochMillis = prefs[Keys.STARTED_AT_MS] ?: 0L
            )
        }

    override suspend fun getCurrent(): PersistedTimerState = timerStateFlow.first()

    override suspend fun save(state: PersistedTimerState) {
        dataStore.edit { prefs ->
            prefs[Keys.STATUS] = state.status.name
            prefs[Keys.SELECTED_DURATION_MIN] = state.selectedDurationMinutes
            prefs[Keys.TOTAL_DURATION_MS] = state.totalDurationMillis
            prefs[Keys.TARGET_END_MS] = state.targetEndEpochMillis
            prefs[Keys.PAUSED_REMAINING_MS] = state.remainingMillisWhenPaused
            prefs[Keys.STARTED_AT_MS] = state.startedAtEpochMillis
        }
    }
}
