package com.bluetoothautooff.app.scheduler

import com.bluetoothautooff.app.data.ExecutionHistoryRepository
import com.bluetoothautooff.app.data.SettingsRepository
import com.bluetoothautooff.app.data.TimerRepository
import com.bluetoothautooff.app.domain.model.ErrorCategory
import com.bluetoothautooff.app.domain.model.ExecutionLogEntry
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.LogOutcomeStatus
import com.bluetoothautooff.app.domain.model.PersistedTimerState
import com.bluetoothautooff.app.domain.model.TimerStatus
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.domain.util.DeviceCompatInfo
import com.bluetoothautooff.app.execution.BluetoothActionExecutor
import com.bluetoothautooff.app.notification.CountdownNotificationController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Manages timer persistence, exact-alarm scheduling, pause/resume, reset/cancel,
 * and boot/process recovery independently of Bluetooth execution details.
 */
class TimerManager(
    private val timerRepository: TimerRepository,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: ExecutionHistoryRepository,
    private val alarmScheduler: AlarmScheduler,
    private val bluetoothActionExecutor: BluetoothActionExecutor,
    private val notificationController: CountdownNotificationController,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        val PREDEFINED_DURATIONS_MINUTES = listOf(5, 10, 15, 30, 45, 60)
        const val MIN_DURATION_MINUTES = 1
        const val MAX_DURATION_MINUTES = 720
    }

    private val executionMutex = Mutex()

    val timerStateFlow: Flow<PersistedTimerState> = timerRepository.timerStateFlow

    suspend fun selectDuration(minutes: Int) {
        val clamped = minutes.coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES)
        val current = timerRepository.getCurrent()
        if (current.status == TimerStatus.IDLE) {
            timerRepository.save(
                current.copy(
                    selectedDurationMinutes = clamped,
                    totalDurationMillis = clamped * 60_000L
                )
            )
        } else {
            timerRepository.save(current.copy(selectedDurationMinutes = clamped))
        }
    }

    suspend fun startTimer(durationMinutes: Int? = null): AlarmScheduleResult = executionMutex.withLock {
        val current = timerRepository.getCurrent()
        val chosenMinutes = (durationMinutes ?: current.selectedDurationMinutes)
            .coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES)
        val totalMillis = chosenMinutes * 60_000L
        val now = clockMillis()
        val targetEnd = now + totalMillis

        val newState = PersistedTimerState(
            status = TimerStatus.RUNNING,
            selectedDurationMinutes = chosenMinutes,
            totalDurationMillis = totalMillis,
            targetEndEpochMillis = targetEnd,
            remainingMillisWhenPaused = 0L,
            startedAtEpochMillis = now
        )
        timerRepository.save(newState)
        val alarmResult = alarmScheduler.scheduleTimerAlarm(targetEnd)

        val settings = settingsRepository.settingsFlow.first()
        if (settings.showPersistentNotification) {
            notificationController.onTimerStartedOrResumed(targetEnd, totalMillis)
        }
        alarmResult
    }

    suspend fun pauseTimer() = executionMutex.withLock {
        val current = timerRepository.getCurrent()
        if (current.status != TimerStatus.RUNNING) return@withLock

        val remaining = (current.targetEndEpochMillis - clockMillis()).coerceAtLeast(1_000L)
        alarmScheduler.cancelTimerAlarm()
        timerRepository.save(
            current.copy(
                status = TimerStatus.PAUSED,
                targetEndEpochMillis = 0L,
                remainingMillisWhenPaused = remaining
            )
        )

        val settings = settingsRepository.settingsFlow.first()
        if (settings.showPersistentNotification) {
            notificationController.onTimerPaused(remaining)
        }
    }

    suspend fun resumeTimer(): AlarmScheduleResult? = executionMutex.withLock {
        val current = timerRepository.getCurrent()
        if (current.status != TimerStatus.PAUSED) return@withLock null

        val remaining = current.remainingMillisWhenPaused.coerceAtLeast(1_000L)
        val now = clockMillis()
        val targetEnd = now + remaining
        val total = current.totalDurationMillis.coerceAtLeast(remaining)

        timerRepository.save(
            current.copy(
                status = TimerStatus.RUNNING,
                targetEndEpochMillis = targetEnd,
                remainingMillisWhenPaused = 0L,
                totalDurationMillis = total
            )
        )
        val alarmResult = alarmScheduler.scheduleTimerAlarm(targetEnd)

        val settings = settingsRepository.settingsFlow.first()
        if (settings.showPersistentNotification) {
            notificationController.onTimerStartedOrResumed(targetEnd, total)
        }
        alarmResult
    }

    suspend fun cancelTimer() = executionMutex.withLock {
        val current = timerRepository.getCurrent()
        alarmScheduler.cancelTimerAlarm()
        notificationController.onTimerStopped()
        timerRepository.save(
            PersistedTimerState(
                status = TimerStatus.IDLE,
                selectedDurationMinutes = current.selectedDurationMinutes,
                totalDurationMillis = current.selectedDurationMinutes * 60_000L
            )
        )
    }

    /**
     * Resets the timer back to the full selected duration:
     * - If running: restarts immediately from the full duration.
     * - If paused: returns to idle at the full selected duration.
     * - If idle: ensures remaining/total state matches selectedDurationMinutes.
     */
    suspend fun resetTimer() = executionMutex.withLock {
        val current = timerRepository.getCurrent()
        val minutes = current.selectedDurationMinutes.coerceIn(MIN_DURATION_MINUTES, MAX_DURATION_MINUTES)
        val totalMillis = minutes * 60_000L

        alarmScheduler.cancelTimerAlarm()
        if (current.status == TimerStatus.RUNNING) {
            val now = clockMillis()
            val targetEnd = now + totalMillis
            timerRepository.save(
                PersistedTimerState(
                    status = TimerStatus.RUNNING,
                    selectedDurationMinutes = minutes,
                    totalDurationMillis = totalMillis,
                    targetEndEpochMillis = targetEnd,
                    remainingMillisWhenPaused = 0L,
                    startedAtEpochMillis = now
                )
            )
            alarmScheduler.scheduleTimerAlarm(targetEnd)
            val settings = settingsRepository.settingsFlow.first()
            if (settings.showPersistentNotification) {
                notificationController.onTimerStartedOrResumed(targetEnd, totalMillis)
            }
        } else {
            notificationController.onTimerStopped()
            timerRepository.save(
                PersistedTimerState(
                    status = TimerStatus.IDLE,
                    selectedDurationMinutes = minutes,
                    totalDurationMillis = totalMillis
                )
            )
        }
    }

    suspend fun onTimerExpired(triggerSource: TriggerSource = TriggerSource.TIMER): ExecutionOutcome {
        val shouldExecute = executionMutex.withLock {
            val current = timerRepository.getCurrent()
            if (current.status != TimerStatus.RUNNING && triggerSource == TriggerSource.TIMER) {
                return@withLock false
            }
            alarmScheduler.cancelTimerAlarm()
            notificationController.onTimerStopped()
            timerRepository.save(
                PersistedTimerState(
                    status = TimerStatus.IDLE,
                    selectedDurationMinutes = current.selectedDurationMinutes,
                    totalDurationMillis = current.selectedDurationMinutes * 60_000L
                )
            )
            true
        }

        if (!shouldExecute) {
            return ExecutionOutcome.AlreadyDisabled("Timer was already cancelled or completed.")
        }
        return bluetoothActionExecutor.disableBluetooth(triggerSource)
    }

    /**
     * Restores active timers after device reboot, package update, or clock changes.
     */
    suspend fun restoreAfterBootOrTimeChange(): ExecutionOutcome? {
        val current = timerRepository.getCurrent()
        if (current.status != TimerStatus.RUNNING) {
            if (current.status == TimerStatus.PAUSED) {
                val settings = settingsRepository.settingsFlow.first()
                if (settings.showPersistentNotification) {
                    notificationController.onTimerPaused(current.remainingMillisWhenPaused)
                }
            }
            return null
        }

        val now = clockMillis()
        if (current.targetEndEpochMillis > now) {
            alarmScheduler.scheduleTimerAlarm(current.targetEndEpochMillis)
            val settings = settingsRepository.settingsFlow.first()
            if (settings.showPersistentNotification) {
                notificationController.onTimerStartedOrResumed(
                    current.targetEndEpochMillis,
                    current.totalDurationMillis
                )
            }
            return null
        }

        // Timer expired while device was powered off
        val settings = settingsRepository.settingsFlow.first()
        return if (settings.executeMissedOnBoot) {
            onTimerExpired(TriggerSource.BOOT_RECOVERY)
        } else {
            executionMutex.withLock {
                alarmScheduler.cancelTimerAlarm()
                notificationController.onTimerStopped()
                timerRepository.save(
                    PersistedTimerState(
                        status = TimerStatus.IDLE,
                        selectedDurationMinutes = current.selectedDurationMinutes,
                        totalDurationMillis = current.selectedDurationMinutes * 60_000L
                    )
                )
            }
            historyRepository.appendLog(
                ExecutionLogEntry(
                    id = UUID.randomUUID().toString(),
                    timestampMillis = now,
                    triggerSource = TriggerSource.BOOT_RECOVERY,
                    outcomeStatus = LogOutcomeStatus.MISSED,
                    errorCategory = ErrorCategory.BACKGROUND_RESTRICTION,
                    summaryMessage = "Countdown timer expired while the device was turned off.",
                    technicalDetails = "Target timestamp (${current.targetEndEpochMillis}) elapsed before boot completed.",
                    deviceSummary = DeviceCompatInfo.currentDeviceSummary()
                )
            )
            null
        }
    }
}
