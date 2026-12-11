package com.bluetoothautooff.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bluetoothautooff.app.domain.model.BluetoothSchedule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

interface ScheduleRepository {
    val schedulesFlow: Flow<List<BluetoothSchedule>>

    suspend fun getAllSchedules(): List<BluetoothSchedule>
    suspend fun getScheduleById(scheduleId: String): BluetoothSchedule?
    suspend fun upsertSchedule(schedule: BluetoothSchedule)
    suspend fun deleteSchedule(scheduleId: String)
    suspend fun replaceAllSchedules(schedules: List<BluetoothSchedule>)
}

class DataStoreScheduleRepository(
    private val dataStore: DataStore<Preferences>
) : ScheduleRepository {

    constructor(context: Context) : this(context.schedulesDataStore)

    companion object {
        private val SCHEDULES_JSON_KEY = stringPreferencesKey("schedules_json")
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    override val schedulesFlow: Flow<List<BluetoothSchedule>> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val raw = prefs[SCHEDULES_JSON_KEY] ?: return@map emptyList()
            runCatching {
                json.decodeFromString<List<BluetoothSchedule>>(raw)
                    .sortedWith(compareBy<BluetoothSchedule> { it.hour }.thenBy { it.minute })
            }.getOrDefault(emptyList())
        }

    override suspend fun getAllSchedules(): List<BluetoothSchedule> = schedulesFlow.first()

    override suspend fun getScheduleById(scheduleId: String): BluetoothSchedule? =
        getAllSchedules().firstOrNull { it.id == scheduleId }

    override suspend fun upsertSchedule(schedule: BluetoothSchedule) {
        dataStore.edit { prefs ->
            val current = decode(prefs[SCHEDULES_JSON_KEY]).toMutableList()
            val index = current.indexOfFirst { it.id == schedule.id }
            if (index >= 0) {
                current[index] = schedule
            } else {
                current.add(schedule)
            }
            prefs[SCHEDULES_JSON_KEY] = json.encodeToString(current)
        }
    }

    override suspend fun deleteSchedule(scheduleId: String) {
        dataStore.edit { prefs ->
            val current = decode(prefs[SCHEDULES_JSON_KEY])
                .filterNot { it.id == scheduleId }
            prefs[SCHEDULES_JSON_KEY] = json.encodeToString(current)
        }
    }

    override suspend fun replaceAllSchedules(schedules: List<BluetoothSchedule>) {
        dataStore.edit { prefs ->
            prefs[SCHEDULES_JSON_KEY] = json.encodeToString(schedules)
        }
    }

    private fun decode(raw: String?): List<BluetoothSchedule> {
        if (raw == null) return emptyList()
        return runCatching { json.decodeFromString<List<BluetoothSchedule>>(raw) }
            .getOrDefault(emptyList())
    }
}
