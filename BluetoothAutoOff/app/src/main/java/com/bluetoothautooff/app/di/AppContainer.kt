package com.bluetoothautooff.app.di

import android.content.Context
import com.bluetoothautooff.app.bluetooth.BluetoothStateManager
import com.bluetoothautooff.app.data.DataStoreExecutionHistoryRepository
import com.bluetoothautooff.app.data.DataStoreScheduleRepository
import com.bluetoothautooff.app.data.DataStoreSettingsRepository
import com.bluetoothautooff.app.data.DataStoreTimerRepository
import com.bluetoothautooff.app.data.ExecutionHistoryRepository
import com.bluetoothautooff.app.data.ScheduleRepository
import com.bluetoothautooff.app.data.SettingsRepository
import com.bluetoothautooff.app.data.TimerRepository
import com.bluetoothautooff.app.execution.ExecutionProviderSelector
import com.bluetoothautooff.app.execution.NativeBluetoothProvider
import com.bluetoothautooff.app.execution.RootBluetoothProvider
import com.bluetoothautooff.app.execution.ShizukuBluetoothProvider
import com.bluetoothautooff.app.notification.NotificationManager
import com.bluetoothautooff.app.scheduler.AlarmScheduler
import com.bluetoothautooff.app.scheduler.AndroidAlarmScheduler
import com.bluetoothautooff.app.scheduler.ScheduleManager
import com.bluetoothautooff.app.scheduler.TimerManager
import com.bluetoothautooff.app.service.CountdownForegroundService
import com.bluetoothautooff.app.shizuku.ShizukuManager

/**
 * Application dependency container wired lazily without annotation-processor overhead.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(appContext)
    }

    val timerRepository: TimerRepository by lazy {
        DataStoreTimerRepository(appContext)
    }

    val scheduleRepository: ScheduleRepository by lazy {
        DataStoreScheduleRepository(appContext)
    }

    val historyRepository: ExecutionHistoryRepository by lazy {
        DataStoreExecutionHistoryRepository(appContext)
    }

    val bluetoothStateManager: BluetoothStateManager by lazy {
        BluetoothStateManager(appContext)
    }

    val shizukuManager: ShizukuManager by lazy {
        ShizukuManager(appContext)
    }

    val nativeProvider: NativeBluetoothProvider by lazy {
        NativeBluetoothProvider(appContext, bluetoothStateManager)
    }

    val shizukuProvider: ShizukuBluetoothProvider by lazy {
        ShizukuBluetoothProvider(shizukuManager, bluetoothStateManager)
    }

    val rootProvider: RootBluetoothProvider by lazy {
        RootBluetoothProvider(settingsRepository, bluetoothStateManager)
    }

    val executionProviderSelector: ExecutionProviderSelector by lazy {
        ExecutionProviderSelector(
            bluetoothStateManager = bluetoothStateManager,
            nativeProvider = nativeProvider,
            shizukuProvider = shizukuProvider,
            rootProvider = rootProvider,
            settingsRepository = settingsRepository,
            historyRepository = historyRepository
        )
    }

    val alarmScheduler: AlarmScheduler by lazy {
        AndroidAlarmScheduler(appContext)
    }

    val notificationManager: NotificationManager by lazy {
        NotificationManager(appContext)
    }

    val timerManager: TimerManager by lazy {
        TimerManager(
            timerRepository = timerRepository,
            settingsRepository = settingsRepository,
            historyRepository = historyRepository,
            alarmScheduler = alarmScheduler,
            bluetoothActionExecutor = executionProviderSelector,
            notificationController = CountdownForegroundService.createController(appContext)
        )
    }

    val scheduleManager: ScheduleManager by lazy {
        ScheduleManager(
            scheduleRepository = scheduleRepository,
            settingsRepository = settingsRepository,
            historyRepository = historyRepository,
            alarmScheduler = alarmScheduler,
            bluetoothActionExecutor = executionProviderSelector
        )
    }
}
