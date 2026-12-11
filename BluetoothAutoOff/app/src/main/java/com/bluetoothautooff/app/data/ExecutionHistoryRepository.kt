package com.bluetoothautooff.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bluetoothautooff.app.domain.model.ExecutionLogEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

interface ExecutionHistoryRepository {
    val logsFlow: Flow<List<ExecutionLogEntry>>

    suspend fun appendLog(entry: ExecutionLogEntry)
    suspend fun clearLogs()
    fun formatDiagnosticsReport(logs: List<ExecutionLogEntry>): String
}

class DataStoreExecutionHistoryRepository(
    private val dataStore: DataStore<Preferences>
) : ExecutionHistoryRepository {

    constructor(context: Context) : this(context.historyDataStore)

    companion object {
        private const val MAX_LOG_ENTRIES = 200
        private val LOGS_JSON_KEY = stringPreferencesKey("execution_logs_json")
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    override val logsFlow: Flow<List<ExecutionLogEntry>> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val raw = prefs[LOGS_JSON_KEY] ?: return@map emptyList()
            runCatching {
                json.decodeFromString<List<ExecutionLogEntry>>(raw)
            }.getOrDefault(emptyList())
        }

    override suspend fun appendLog(entry: ExecutionLogEntry) {
        dataStore.edit { prefs ->
            val existing = prefs[LOGS_JSON_KEY]?.let { raw ->
                runCatching { json.decodeFromString<List<ExecutionLogEntry>>(raw) }.getOrNull()
            } ?: emptyList()

            val updated = (listOf(entry) + existing).take(MAX_LOG_ENTRIES)
            prefs[LOGS_JSON_KEY] = json.encodeToString(updated)
        }
    }

    override suspend fun clearLogs() {
        dataStore.edit { prefs ->
            prefs.remove(LOGS_JSON_KEY)
        }
    }

    override fun formatDiagnosticsReport(logs: List<ExecutionLogEntry>): String {
        if (logs.isEmpty()) return "Bluetooth Auto-Off Execution Report: No logs recorded."
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault())
        return buildString {
            appendLine("=== Bluetooth Auto-Off Execution Report ===")
            appendLine("Entries: ${logs.size}")
            appendLine()
            logs.take(50).forEach { entry ->
                val ts = formatter.format(Instant.ofEpochMilli(entry.timestampMillis))
                appendLine("[$ts] ${entry.outcomeStatus.name} | ${entry.triggerSource.displayLabel}")
                entry.scheduleLabel?.let { appendLine("  Schedule: $it") }
                appendLine("  Method: ${entry.selectedMethod ?: "N/A"} (Attempted: ${entry.attemptedMethods.joinToString()})")
                appendLine("  Category: ${entry.errorCategory.name}")
                appendLine("  Summary: ${entry.summaryMessage}")
                entry.technicalDetails?.let { appendLine("  Details: $it") }
                appendLine("  Device: ${entry.deviceSummary}")
                appendLine()
            }
        }
    }
}
