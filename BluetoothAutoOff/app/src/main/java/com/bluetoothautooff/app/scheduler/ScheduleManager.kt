package com.bluetoothautooff.app.scheduler

import com.bluetoothautooff.app.data.ExecutionHistoryRepository
import com.bluetoothautooff.app.data.ScheduleRepository
import com.bluetoothautooff.app.data.SettingsRepository
import com.bluetoothautooff.app.domain.model.BluetoothSchedule
import com.bluetoothautooff.app.domain.model.ErrorCategory
import com.bluetoothautooff.app.domain.model.ExecutionLogEntry
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.LogOutcomeStatus
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.domain.util.DeviceCompatInfo
import com.bluetoothautooff.app.execution.BluetoothActionExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.UUID

/**
 * Manages persisted exact-time and recurring Bluetooth deactivation schedules.
 */
class ScheduleManager(
    private val scheduleRepository: ScheduleRepository,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: ExecutionHistoryRepository,
    private val alarmScheduler: AlarmScheduler,
    private val bluetoothActionExecutor: BluetoothActionExecutor,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) {
    private val scheduleMutex = Mutex()

    val schedulesFlow: Flow<List<BluetoothSchedule>> = scheduleRepository.schedulesFlow

    val nextScheduledActionFlow: Flow<BluetoothSchedule?> = schedulesFlow.map { schedules ->
        schedules
            .filter { it.enabled && it.nextTriggerEpochMillis != null }
            .minByOrNull { it.nextTriggerEpochMillis ?: Long.MAX_VALUE }
    }

    suspend fun saveSchedule(
        id: String? = null,
        label: String,
        hour: Int,
        minute: Int,
        repeatDaysIso: List<Int>,
        enabled: Boolean = true
    ): BluetoothSchedule = scheduleMutex.withLock {
        val scheduleId = id ?: UUID.randomUUID().toString()
        val existing = id?.let { scheduleRepository.getScheduleById(it) }
        val now = clockMillis()

        val draft = BluetoothSchedule(
            id = scheduleId,
            label = label.trim().ifBlank { "Scheduled Bluetooth Off" },
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            repeatDaysIso = repeatDaysIso.distinct().sorted(),
            enabled = enabled,
            lastExecutedEpochMillis = existing?.lastExecutedEpochMillis,
            lastStatusMessage = existing?.lastStatusMessage,
            createdAtEpochMillis = existing?.createdAtEpochMillis ?: now
        )

        val nextTrigger = ScheduleTimeCalculator.computeNextTriggerMillis(
            schedule = draft,
            nowMillis = now,
            zoneId = zoneIdProvider()
        )
        val finalized = draft.copy(nextTriggerEpochMillis = nextTrigger)
        scheduleRepository.upsertSchedule(finalized)

        if (finalized.enabled && nextTrigger != null) {
            alarmScheduler.scheduleTaskAlarm(finalized.id, nextTrigger)
        } else {
            alarmScheduler.cancelTaskAlarm(finalized.id)
        }
        finalized
    }

    suspend fun setScheduleEnabled(scheduleId: String, enabled: Boolean) = scheduleMutex.withLock {
        val existing = scheduleRepository.getScheduleById(scheduleId) ?: return@withLock
        val now = clockMillis()
        val updatedDraft = existing.copy(enabled = enabled)
        val nextTrigger = if (enabled) {
            ScheduleTimeCalculator.computeNextTriggerMillis(updatedDraft, now, zoneIdProvider())
        } else {
            null
        }
        val finalized = updatedDraft.copy(nextTriggerEpochMillis = nextTrigger)
        scheduleRepository.upsertSchedule(finalized)

        if (enabled && nextTrigger != null) {
            alarmScheduler.scheduleTaskAlarm(scheduleId, nextTrigger)
        } else {
            alarmScheduler.cancelTaskAlarm(scheduleId)
        }
    }

    suspend fun deleteSchedule(scheduleId: String) = scheduleMutex.withLock {
        alarmScheduler.cancelTaskAlarm(scheduleId)
        scheduleRepository.deleteSchedule(scheduleId)
    }

    suspend fun onScheduleTriggered(
        scheduleId: String,
        triggerSource: TriggerSource = TriggerSource.SCHEDULE
    ): Pair<BluetoothSchedule?, ExecutionOutcome?> {
        val schedule = scheduleMutex.withLock {
            val found = scheduleRepository.getScheduleById(scheduleId)
            if (found == null || !found.enabled) {
                alarmScheduler.cancelTaskAlarm(scheduleId)
                return@withLock null
            }
            found
        } ?: return null to null

        val outcome = bluetoothActionExecutor.disableBluetooth(triggerSource, schedule.label)
        val now = clockMillis()

        val statusSummary = when (outcome) {
            is ExecutionOutcome.Success -> "Off via ${outcome.methodUsed.shortName}"
            is ExecutionOutcome.AlreadyDisabled -> "Already off"
            is ExecutionOutcome.Failure -> "Failed: ${outcome.primaryCategory.label}"
        }

        val updated = scheduleMutex.withLock {
            val latest = scheduleRepository.getScheduleById(scheduleId) ?: schedule
            if (latest.isRecurring && latest.enabled) {
                val nextTrigger = ScheduleTimeCalculator.computeNextTriggerMillis(
                    schedule = latest,
                    nowMillis = now + 1_000L,
                    zoneId = zoneIdProvider()
                )
                val nextSchedule = latest.copy(
                    nextTriggerEpochMillis = nextTrigger,
                    lastExecutedEpochMillis = now,
                    lastStatusMessage = statusSummary
                )
                scheduleRepository.upsertSchedule(nextSchedule)
                if (nextTrigger != null) {
                    alarmScheduler.scheduleTaskAlarm(scheduleId, nextTrigger)
                }
                nextSchedule
            } else {
                alarmScheduler.cancelTaskAlarm(scheduleId)
                val completed = latest.copy(
                    enabled = false,
                    nextTriggerEpochMillis = null,
                    lastExecutedEpochMillis = now,
                    lastStatusMessage = statusSummary
                )
                scheduleRepository.upsertSchedule(completed)
                completed
            }
        }

        return updated to outcome
    }

    /**
     * Restores all enabled schedules after device reboot, package replacement,
     * system clock changes, or exact-alarm permission changes.
     */
    suspend fun restoreSchedulesAfterBootOrTimeChange(): List<Pair<BluetoothSchedule, ExecutionOutcome?>> {
        val results = mutableListOf<Pair<BluetoothSchedule, ExecutionOutcome?>>()
        val settings = settingsRepository.settingsFlow.first()
        val now = clockMillis()

        val allSchedules = scheduleRepository.getAllSchedules()
        for (schedule in allSchedules) {
            if (!schedule.enabled) {
                alarmScheduler.cancelTaskAlarm(schedule.id)
                continue
            }

            val scheduledAt = schedule.nextTriggerEpochMillis
            val missedDuringPowerOff = scheduledAt != null && scheduledAt <= now

            if (missedDuringPowerOff) {
                if (settings.executeMissedOnBoot) {
                    val (_, outcome) = onScheduleTriggered(schedule.id, TriggerSource.BOOT_RECOVERY)
                    val refreshed = scheduleRepository.getScheduleById(schedule.id) ?: schedule
                    results += refreshed to outcome
                    continue
                } else {
                    historyRepository.appendLog(
                        ExecutionLogEntry(
                            id = UUID.randomUUID().toString(),
                            timestampMillis = now,
                            triggerSource = TriggerSource.BOOT_RECOVERY,
                            scheduleLabel = schedule.label,
                            outcomeStatus = LogOutcomeStatus.MISSED,
                            errorCategory = ErrorCategory.BACKGROUND_RESTRICTION,
                            summaryMessage = "Schedule '${schedule.label}' passed while device was off or time changed.",
                            technicalDetails = "Scheduled epoch: $scheduledAt, restored at: $now",
                            deviceSummary = DeviceCompatInfo.currentDeviceSummary()
                        )
                    )
                }
            }

            if (schedule.isRecurring) {
                val nextTrigger = ScheduleTimeCalculator.computeNextTriggerMillis(
                    schedule = schedule,
                    nowMillis = now,
                    zoneId = zoneIdProvider()
                )
                val updated = schedule.copy(
                    nextTriggerEpochMillis = nextTrigger,
                    lastStatusMessage = if (missedDuringPowerOff) "Missed earlier slot; rescheduled" else schedule.lastStatusMessage
                )
                scheduleRepository.upsertSchedule(updated)
                if (nextTrigger != null) {
                    alarmScheduler.scheduleTaskAlarm(updated.id, nextTrigger)
                }
                results += updated to null
            } else if (scheduledAt != null && scheduledAt > now) {
                alarmScheduler.scheduleTaskAlarm(schedule.id, scheduledAt)
                results += schedule to null
            } else {
                // One-time schedule expired while off and executeMissedOnBoot is false
                val disabled = schedule.copy(
                    enabled = false,
                    nextTriggerEpochMillis = null,
                    lastStatusMessage = "Missed while device was off"
                )
                scheduleRepository.upsertSchedule(disabled)
                alarmScheduler.cancelTaskAlarm(schedule.id)
                results += disabled to null
            }
        }
        return results
    }
}
