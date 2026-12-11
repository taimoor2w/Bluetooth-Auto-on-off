package com.bluetoothautooff.app.test

import com.bluetoothautooff.app.data.ExecutionHistoryRepository
import com.bluetoothautooff.app.data.ScheduleRepository
import com.bluetoothautooff.app.data.SettingsRepository
import com.bluetoothautooff.app.data.TimerRepository
import com.bluetoothautooff.app.domain.model.AppSettings
import com.bluetoothautooff.app.domain.model.BluetoothSchedule
import com.bluetoothautooff.app.domain.model.ExecutionLogEntry
import com.bluetoothautooff.app.domain.model.ExecutionPreferenceMode
import com.bluetoothautooff.app.domain.model.PersistedTimerState
import com.bluetoothautooff.app.domain.model.ThemeMode
import com.bluetoothautooff.app.notification.CountdownNotificationController
import com.bluetoothautooff.app.scheduler.AlarmScheduleResult
import com.bluetoothautooff.app.scheduler.AlarmScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class FakeSettingsRepository(
    initial: AppSettings = AppSettings()
) : SettingsRepository {
    private val state = MutableStateFlow(initial)
    override val settingsFlow: Flow<AppSettings> = state.asStateFlow()

    override suspend fun setPreferenceMode(mode: ExecutionPreferenceMode) {
        state.update { it.copy(preferenceMode = mode) }
    }

    override suspend fun setAllowFallback(enabled: Boolean) {
        state.update { it.copy(allowFallback = enabled) }
    }

    override suspend fun setRootEnabled(enabled: Boolean) {
        state.update { it.copy(rootEnabled = enabled) }
    }

    override suspend fun setShowPersistentNotification(enabled: Boolean) {
        state.update { it.copy(showPersistentNotification = enabled) }
    }

    override suspend fun setNotifyOnSuccess(enabled: Boolean) {
        state.update { it.copy(notifyOnSuccess = enabled) }
    }

    override suspend fun setNotifyOnFailure(enabled: Boolean) {
        state.update { it.copy(notifyOnFailure = enabled) }
    }

    override suspend fun setExecuteMissedOnBoot(enabled: Boolean) {
        state.update { it.copy(executeMissedOnBoot = enabled) }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        state.update { it.copy(themeMode = mode) }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        state.update { it.copy(dynamicColor = enabled) }
    }

    override suspend fun setCustomDurationMinutes(minutes: Int) {
        state.update { it.copy(customDurationMinutes = minutes) }
    }
}

class FakeTimerRepository(
    initial: PersistedTimerState = PersistedTimerState()
) : TimerRepository {
    private val state = MutableStateFlow(initial)
    override val timerStateFlow: Flow<PersistedTimerState> = state.asStateFlow()

    override suspend fun getCurrent(): PersistedTimerState = state.value

    override suspend fun save(state: PersistedTimerState) {
        this.state.value = state
    }
}

class FakeScheduleRepository : ScheduleRepository {
    private val schedules = MutableStateFlow<List<BluetoothSchedule>>(emptyList())
    override val schedulesFlow: Flow<List<BluetoothSchedule>> = schedules.asStateFlow()

    override suspend fun getAllSchedules(): List<BluetoothSchedule> = schedules.value

    override suspend fun getScheduleById(scheduleId: String): BluetoothSchedule? =
        schedules.value.firstOrNull { it.id == scheduleId }

    override suspend fun upsertSchedule(schedule: BluetoothSchedule) {
        schedules.update { current ->
            val list = current.toMutableList()
            val idx = list.indexOfFirst { it.id == schedule.id }
            if (idx >= 0) list[idx] = schedule else list.add(schedule)
            list
        }
    }

    override suspend fun deleteSchedule(scheduleId: String) {
        schedules.update { current -> current.filterNot { it.id == scheduleId } }
    }

    override suspend fun replaceAllSchedules(schedules: List<BluetoothSchedule>) {
        this.schedules.value = schedules
    }
}

class FakeExecutionHistoryRepository : ExecutionHistoryRepository {
    private val logs = MutableStateFlow<List<ExecutionLogEntry>>(emptyList())
    override val logsFlow: Flow<List<ExecutionLogEntry>> = logs.asStateFlow()

    val entries: List<ExecutionLogEntry>
        get() = logs.value

    override suspend fun appendLog(entry: ExecutionLogEntry) {
        logs.update { listOf(entry) + it }
    }

    override suspend fun clearLogs() {
        logs.value = emptyList()
    }

    override fun formatDiagnosticsReport(logs: List<ExecutionLogEntry>): String =
        logs.joinToString("\n") { "${it.outcomeStatus}: ${it.summaryMessage}" }
}

class FakeAlarmScheduler(
    var exactAllowed: Boolean = true
) : AlarmScheduler {
    var scheduledTimerTriggerAt: Long? = null
    val scheduledTasks = mutableMapOf<String, Long>()
    val cancelledTaskIds = mutableListOf<String>()

    override fun canScheduleExactAlarms(): Boolean = exactAllowed

    override fun scheduleTimerAlarm(triggerAtMillis: Long): AlarmScheduleResult {
        scheduledTimerTriggerAt = triggerAtMillis
        return AlarmScheduleResult(exactScheduled = exactAllowed, triggerAtMillis = triggerAtMillis)
    }

    override fun cancelTimerAlarm() {
        scheduledTimerTriggerAt = null
    }

    override fun scheduleTaskAlarm(scheduleId: String, triggerAtMillis: Long): AlarmScheduleResult {
        scheduledTasks[scheduleId] = triggerAtMillis
        return AlarmScheduleResult(exactScheduled = exactAllowed, triggerAtMillis = triggerAtMillis)
    }

    override fun cancelTaskAlarm(scheduleId: String) {
        scheduledTasks.remove(scheduleId)
        cancelledTaskIds += scheduleId
    }
}

class FakeNotificationController : CountdownNotificationController {
    var activeTargetEnd: Long? = null
    var pausedRemaining: Long? = null
    var stoppedCount: Int = 0

    override fun onTimerStartedOrResumed(targetEndEpochMillis: Long, totalDurationMillis: Long) {
        activeTargetEnd = targetEndEpochMillis
        pausedRemaining = null
    }

    override fun onTimerPaused(remainingMillis: Long) {
        activeTargetEnd = null
        pausedRemaining = remainingMillis
    }

    override fun onTimerStopped() {
        activeTargetEnd = null
        pausedRemaining = null
        stoppedCount++
    }
}
