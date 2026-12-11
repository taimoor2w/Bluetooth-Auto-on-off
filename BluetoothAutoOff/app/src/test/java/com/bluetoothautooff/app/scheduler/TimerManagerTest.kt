package com.bluetoothautooff.app.scheduler

import com.bluetoothautooff.app.domain.model.AppSettings
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.LogOutcomeStatus
import com.bluetoothautooff.app.domain.model.PersistedTimerState
import com.bluetoothautooff.app.domain.model.TimerStatus
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.execution.BluetoothActionExecutor
import com.bluetoothautooff.app.test.FakeAlarmScheduler
import com.bluetoothautooff.app.test.FakeExecutionHistoryRepository
import com.bluetoothautooff.app.test.FakeNotificationController
import com.bluetoothautooff.app.test.FakeSettingsRepository
import com.bluetoothautooff.app.test.FakeTimerRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerManagerTest {

    @Test
    fun `start pause resume and cancel lifecycle persists timestamps and updates alarms`() = runTest {
        var now = 1_000_000L
        val timerRepo = FakeTimerRepository()
        val alarmScheduler = FakeAlarmScheduler()
        val notificationController = FakeNotificationController()
        val executor = object : BluetoothActionExecutor {
            override suspend fun disableBluetooth(
                triggerSource: TriggerSource,
                scheduleLabel: String?
            ): ExecutionOutcome = ExecutionOutcome.Success(ExecutionMethod.SHIZUKU, emptyList(), "ok")
        }

        val manager = TimerManager(
            timerRepository = timerRepo,
            settingsRepository = FakeSettingsRepository(),
            historyRepository = FakeExecutionHistoryRepository(),
            alarmScheduler = alarmScheduler,
            bluetoothActionExecutor = executor,
            notificationController = notificationController,
            clockMillis = { now }
        )

        manager.startTimer(10)
        assertEquals(TimerStatus.RUNNING, timerRepo.getCurrent().status)
        assertEquals(1_000_000L + 600_000L, alarmScheduler.scheduledTimerTriggerAt)

        // Advance 4 minutes and pause -> 6 minutes remaining
        now += 240_000L
        manager.pauseTimer()
        assertEquals(TimerStatus.PAUSED, timerRepo.getCurrent().status)
        assertEquals(360_000L, timerRepo.getCurrent().remainingMillisWhenPaused)
        assertNull(alarmScheduler.scheduledTimerTriggerAt)

        // Resume 1 minute later -> target becomes now + 360_000
        now += 60_000L
        manager.resumeTimer()
        assertEquals(TimerStatus.RUNNING, timerRepo.getCurrent().status)
        assertEquals(now + 360_000L, alarmScheduler.scheduledTimerTriggerAt)

        // Cancel clears alarm and returns to IDLE
        manager.cancelTimer()
        assertEquals(TimerStatus.IDLE, timerRepo.getCurrent().status)
        assertNull(alarmScheduler.scheduledTimerTriggerAt)
        assertTrue(notificationController.stoppedCount >= 1)
    }

    @Test
    fun `restore after boot logs missed when timer expired during power off and auto execute disabled`() = runTest {
        val now = 2_000_000L
        val timerRepo = FakeTimerRepository(
            PersistedTimerState(
                status = TimerStatus.RUNNING,
                selectedDurationMinutes = 15,
                totalDurationMillis = 900_000L,
                targetEndEpochMillis = 1_500_000L,
                startedAtEpochMillis = 600_000L
            )
        )
        val history = FakeExecutionHistoryRepository()
        val executor = object : BluetoothActionExecutor {
            override suspend fun disableBluetooth(
                triggerSource: TriggerSource,
                scheduleLabel: String?
            ): ExecutionOutcome = throw AssertionError("Should not execute when executeMissedOnBoot is false")
        }

        val manager = TimerManager(
            timerRepository = timerRepo,
            settingsRepository = FakeSettingsRepository(AppSettings(executeMissedOnBoot = false)),
            historyRepository = history,
            alarmScheduler = FakeAlarmScheduler(),
            bluetoothActionExecutor = executor,
            notificationController = FakeNotificationController(),
            clockMillis = { now }
        )

        val outcome = manager.restoreAfterBootOrTimeChange()
        assertNull(outcome)
        assertEquals(TimerStatus.IDLE, timerRepo.getCurrent().status)
        assertEquals(LogOutcomeStatus.MISSED, history.entries.first().outcomeStatus)
    }
}
