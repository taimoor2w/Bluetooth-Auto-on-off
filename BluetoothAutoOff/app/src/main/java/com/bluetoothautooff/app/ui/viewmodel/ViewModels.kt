package com.bluetoothautooff.app.ui.viewmodel

import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.bluetoothautooff.app.bluetooth.BluetoothStateManager
import com.bluetoothautooff.app.data.ExecutionHistoryRepository
import com.bluetoothautooff.app.data.SettingsRepository
import com.bluetoothautooff.app.di.AppContainer
import com.bluetoothautooff.app.domain.model.AppSettings
import com.bluetoothautooff.app.domain.model.BluetoothSchedule
import com.bluetoothautooff.app.domain.model.BluetoothStateSnapshot
import com.bluetoothautooff.app.domain.model.ExecutionLogEntry
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.ExecutionPreferenceMode
import com.bluetoothautooff.app.domain.model.LogOutcomeStatus
import com.bluetoothautooff.app.domain.model.PersistedTimerState
import com.bluetoothautooff.app.domain.model.ProviderAvailability
import com.bluetoothautooff.app.domain.model.ThemeMode
import com.bluetoothautooff.app.domain.model.TimerStatus
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.execution.ExecutionProviderSelector
import com.bluetoothautooff.app.execution.ResolvedProviderPreview
import com.bluetoothautooff.app.execution.RootBluetoothProvider
import com.bluetoothautooff.app.notification.NotificationManager
import com.bluetoothautooff.app.scheduler.AlarmScheduler
import com.bluetoothautooff.app.scheduler.ScheduleManager
import com.bluetoothautooff.app.scheduler.TimerManager
import com.bluetoothautooff.app.shizuku.ShizukuManager
import com.bluetoothautooff.app.shizuku.ShizukuStatusSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SystemHealthSnapshot(
    val hasBluetoothConnectPermission: Boolean = true,
    val hasNotificationPermission: Boolean = true,
    val canScheduleExactAlarms: Boolean = true,
    val isIgnoringBatteryOptimizations: Boolean = true
)

data class TimerUiState(
    val bluetoothState: BluetoothStateSnapshot,
    val timerState: PersistedTimerState = PersistedTimerState(),
    val remainingMillis: Long = 15 * 60_000L,
    val progressFraction: Float = 1f,
    val customDurationMinutes: Int = 20,
    val nextSchedule: BluetoothSchedule? = null,
    val activeProvider: ResolvedProviderPreview = ResolvedProviderPreview(
        activeMethod = null,
        statusLabel = "Checking…",
        detail = "",
        isReady = false
    ),
    val systemHealth: SystemHealthSnapshot = SystemHealthSnapshot(),
    val isExecutingManual: Boolean = false
)

class TimerViewModel(
    private val appContext: Context,
    private val bluetoothStateManager: BluetoothStateManager,
    private val timerManager: TimerManager,
    private val scheduleManager: ScheduleManager,
    private val settingsRepository: SettingsRepository,
    private val executionSelector: ExecutionProviderSelector,
    private val alarmScheduler: AlarmScheduler,
    private val notificationManager: NotificationManager,
    private val shizukuManager: ShizukuManager
) : ViewModel() {

    private val nowTicker = MutableStateFlow(System.currentTimeMillis())
    private val systemHealthFlow = MutableStateFlow(readSystemHealth())
    private val providerPreviewFlow = MutableStateFlow(
        ResolvedProviderPreview(null, "Checking…", "", false)
    )
    private val isExecutingManual = MutableStateFlow(false)

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val uiMessages = _uiMessages.asSharedFlow()

    private val timerAndScheduleFlow = combine(
        bluetoothStateManager.stateFlow,
        timerManager.timerStateFlow,
        nowTicker,
        settingsRepository.settingsFlow,
        scheduleManager.nextScheduledActionFlow
    ) { btState, timerState, now, settings, nextSchedule ->
        Triple(btState, timerState, Triple(now, settings, nextSchedule))
    }

    private val statusExtrasFlow = combine(
        providerPreviewFlow,
        systemHealthFlow,
        isExecutingManual
    ) { preview, health, executing ->
        Triple(preview, health, executing)
    }

    val uiState: StateFlow<TimerUiState> = combine(
        timerAndScheduleFlow,
        statusExtrasFlow
    ) { left, right ->
        val btState = left.first
        val timerState = left.second
        val (now, settings, nextSchedule) = left.third
        val (preview, health, executing) = right

        val total = timerState.totalDurationMillis.coerceAtLeast(1_000L)
        val remaining = when (timerState.status) {
            TimerStatus.IDLE -> timerState.selectedDurationMinutes * 60_000L
            TimerStatus.RUNNING -> (timerState.targetEndEpochMillis - now).coerceAtLeast(0L)
            TimerStatus.PAUSED -> timerState.remainingMillisWhenPaused.coerceAtLeast(0L)
        }
        val progress = when (timerState.status) {
            TimerStatus.IDLE -> 1f
            TimerStatus.RUNNING, TimerStatus.PAUSED -> (remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

        TimerUiState(
            bluetoothState = btState,
            timerState = timerState,
            remainingMillis = remaining,
            progressFraction = progress,
            customDurationMinutes = settings.customDurationMinutes,
            nextSchedule = nextSchedule,
            activeProvider = preview,
            systemHealth = health,
            isExecutingManual = executing
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TimerUiState(bluetoothState = bluetoothStateManager.getCurrentSnapshot())
    )

    init {
        startCountdownTicker()
        refreshEnvironmentStatus()
        viewModelScope.launch {
            shizukuManager.statusFlow.collect {
                refreshProviderPreview()
            }
        }
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect {
                refreshProviderPreview()
            }
        }
    }

    private fun startCountdownTicker() {
        viewModelScope.launch {
            var overdueHandledForTarget = 0L
            while (true) {
                val now = System.currentTimeMillis()
                nowTicker.value = now
                val currentTimer = uiState.value.timerState
                if (currentTimer.status == TimerStatus.RUNNING &&
                    currentTimer.targetEndEpochMillis > 0L &&
                    now - currentTimer.targetEndEpochMillis >= 1_800L &&
                    overdueHandledForTarget != currentTimer.targetEndEpochMillis
                ) {
                    // Foreground fallback if exact alarm is delayed while screen is open
                    overdueHandledForTarget = currentTimer.targetEndEpochMillis
                    val outcome = timerManager.onTimerExpired(TriggerSource.TIMER)
                    emitOutcomeMessage(outcome)
                }
                delay(250L)
            }
        }
    }

    fun refreshEnvironmentStatus() {
        bluetoothStateManager.refresh()
        shizukuManager.refreshStatus()
        systemHealthFlow.value = readSystemHealth()
        refreshProviderPreview()
    }

    private fun refreshProviderPreview() {
        viewModelScope.launch {
            providerPreviewFlow.value = executionSelector.previewActiveMethod()
        }
    }

    fun selectDuration(minutes: Int) {
        viewModelScope.launch {
            timerManager.selectDuration(minutes)
        }
    }

    fun setCustomDurationAndSelect(minutes: Int) {
        val clamped = minutes.coerceIn(TimerManager.MIN_DURATION_MINUTES, TimerManager.MAX_DURATION_MINUTES)
        viewModelScope.launch {
            settingsRepository.setCustomDurationMinutes(clamped)
            timerManager.selectDuration(clamped)
        }
    }

    fun startTimer() {
        viewModelScope.launch {
            val result = timerManager.startTimer()
            if (!result.exactScheduled) {
                _uiMessages.tryEmit(
                    "Timer started using inexact Doze alarm. Grant 'Alarms & reminders' for exact timing."
                )
            }
            refreshEnvironmentStatus()
        }
    }

    fun pauseTimer() {
        viewModelScope.launch {
            timerManager.pauseTimer()
        }
    }

    fun resumeTimer() {
        viewModelScope.launch {
            timerManager.resumeTimer()
            refreshEnvironmentStatus()
        }
    }

    fun cancelTimer() {
        viewModelScope.launch {
            timerManager.cancelTimer()
        }
    }

    fun resetTimer() {
        viewModelScope.launch {
            timerManager.resetTimer()
        }
    }

    fun disableBluetoothNow() {
        if (isExecutingManual.value) return
        viewModelScope.launch {
            isExecutingManual.value = true
            try {
                val outcome = executionSelector.disableBluetooth(TriggerSource.MANUAL)
                emitOutcomeMessage(outcome)
                val settings = settingsRepository.settingsFlow.first()
                notificationManager.notifyExecutionOutcome(outcome, TriggerSource.MANUAL, null, settings)
                refreshEnvironmentStatus()
            } finally {
                isExecutingManual.value = false
            }
        }
    }

    private fun emitOutcomeMessage(outcome: ExecutionOutcome) {
        when (outcome) {
            is ExecutionOutcome.Success -> _uiMessages.tryEmit(outcome.message)
            is ExecutionOutcome.AlreadyDisabled -> _uiMessages.tryEmit(outcome.message)
            is ExecutionOutcome.Failure -> _uiMessages.tryEmit("${outcome.userMessage} ${outcome.actionableHint}")
        }
    }

    private fun readSystemHealth(): SystemHealthSnapshot {
        val pm = appContext.getSystemService(PowerManager::class.java)
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: true
        return SystemHealthSnapshot(
            hasBluetoothConnectPermission = bluetoothStateManager.hasBluetoothConnectPermission(),
            hasNotificationPermission = notificationManager.hasNotificationPermission(),
            canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
            isIgnoringBatteryOptimizations = ignoringBattery
        )
    }
}

class SchedulesViewModel(
    private val scheduleManager: ScheduleManager,
    private val alarmScheduler: AlarmScheduler
) : ViewModel() {

    val schedules: StateFlow<List<BluetoothSchedule>> = scheduleManager.schedulesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private val _canScheduleExactAlarms = MutableStateFlow(alarmScheduler.canScheduleExactAlarms())
    val canScheduleExactAlarms: StateFlow<Boolean> = _canScheduleExactAlarms.asStateFlow()

    fun refreshAlarmPermission() {
        _canScheduleExactAlarms.value = alarmScheduler.canScheduleExactAlarms()
    }

    fun saveSchedule(
        id: String?,
        label: String,
        hour: Int,
        minute: Int,
        repeatDaysIso: List<Int>,
        enabled: Boolean = true
    ) {
        viewModelScope.launch {
            scheduleManager.saveSchedule(
                id = id,
                label = label,
                hour = hour,
                minute = minute,
                repeatDaysIso = repeatDaysIso,
                enabled = enabled
            )
            refreshAlarmPermission()
        }
    }

    fun toggleSchedule(scheduleId: String, enabled: Boolean) {
        viewModelScope.launch {
            scheduleManager.setScheduleEnabled(scheduleId, enabled)
            refreshAlarmPermission()
        }
    }

    fun deleteSchedule(scheduleId: String) {
        viewModelScope.launch {
            scheduleManager.deleteSchedule(scheduleId)
        }
    }
}

data class ExecutionPrefsUiState(
    val settings: AppSettings = AppSettings(),
    val shizukuStatus: ShizukuStatusSnapshot = ShizukuStatusSnapshot(),
    val availabilities: Map<ExecutionMethod, ProviderAvailability> = emptyMap(),
    val systemHealth: SystemHealthSnapshot = SystemHealthSnapshot(),
    val rootBinaryPath: String? = null,
    val rootTestFeedback: String? = null,
    val shizukuTestFeedback: String? = null,
    val isTesting: Boolean = false
)

class ExecutionAndShizukuViewModel(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val shizukuManager: ShizukuManager,
    private val executionSelector: ExecutionProviderSelector,
    private val rootProvider: RootBluetoothProvider,
    private val bluetoothStateManager: BluetoothStateManager,
    private val alarmScheduler: AlarmScheduler,
    private val notificationManager: NotificationManager
) : ViewModel() {

    private val availabilitiesFlow = MutableStateFlow<Map<ExecutionMethod, ProviderAvailability>>(emptyMap())
    private val rootTestFeedback = MutableStateFlow<String?>(null)
    private val shizukuTestFeedback = MutableStateFlow<String?>(null)
    private val isTesting = MutableStateFlow(false)
    private val systemHealthFlow = MutableStateFlow(readHealth())

    private val corePrefsFlow = combine(
        settingsRepository.settingsFlow,
        shizukuManager.statusFlow,
        availabilitiesFlow,
        systemHealthFlow
    ) { settings, shizuku, avail, health ->
        Pair(Pair(settings, shizuku), Pair(avail, health))
    }

    private val feedbackFlow = combine(
        rootTestFeedback,
        shizukuTestFeedback,
        isTesting
    ) { rootFb, shizukuFb, testing ->
        Triple(rootFb, shizukuFb, testing)
    }

    val uiState: StateFlow<ExecutionPrefsUiState> = combine(
        corePrefsFlow,
        feedbackFlow
    ) { core, feedback ->
        val (settings, shizuku) = core.first
        val (avail, health) = core.second
        val (rootFb, shizukuFb, testing) = feedback

        ExecutionPrefsUiState(
            settings = settings,
            shizukuStatus = shizuku,
            availabilities = avail,
            systemHealth = health,
            rootBinaryPath = rootProvider.findSuBinary(),
            rootTestFeedback = rootFb,
            shizukuTestFeedback = shizukuFb,
            isTesting = testing
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ExecutionPrefsUiState()
    )

    init {
        refreshAll()
        viewModelScope.launch {
            shizukuManager.statusFlow.collect { refreshAvailabilities() }
        }
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { refreshAvailabilities() }
        }
    }

    fun refreshAll() {
        shizukuManager.refreshStatus()
        bluetoothStateManager.refresh()
        systemHealthFlow.value = readHealth()
        refreshAvailabilities()
    }

    private fun refreshAvailabilities() {
        viewModelScope.launch {
            availabilitiesFlow.value = executionSelector.getAllAvailabilities()
        }
    }

    fun requestShizukuPermission() {
        val requested = shizukuManager.requestPermission()
        if (!requested) {
            shizukuTestFeedback.value = "Shizuku service is not running yet. Start Shizuku first."
        }
        refreshAll()
    }

    fun testShizukuServiceConnection() {
        if (isTesting.value) return
        viewModelScope.launch {
            isTesting.value = true
            try {
                val result = shizukuManager.withBoundService { service ->
                    val uid = service.processUid
                    val bt = service.bluetoothEnabledState
                    val stateText = when (bt) {
                        1 -> "ON"
                        0 -> "OFF"
                        else -> "Unknown"
                    }
                    "UserService bound cleanly! Running as UID $uid (Bluetooth state seen: $stateText)."
                }
                shizukuTestFeedback.value = result.getOrElse {
                    "Service test failed: ${it.localizedMessage}"
                }
                refreshAll()
            } finally {
                isTesting.value = false
            }
        }
    }

    fun testRootAccess() {
        if (isTesting.value) return
        viewModelScope.launch {
            isTesting.value = true
            try {
                val (granted, detail) = rootProvider.testRootAuthorization()
                rootTestFeedback.value = if (granted) {
                    "Success: $detail"
                } else {
                    "Failed: $detail"
                }
                refreshAll()
            } finally {
                isTesting.value = false
            }
        }
    }

    fun runDisableVerificationTest() {
        if (isTesting.value) return
        viewModelScope.launch {
            isTesting.value = true
            try {
                val outcome = executionSelector.disableBluetooth(TriggerSource.MANUAL, "Diagnostic Test")
                val msg = when (outcome) {
                    is ExecutionOutcome.Success -> outcome.message
                    is ExecutionOutcome.AlreadyDisabled -> outcome.message
                    is ExecutionOutcome.Failure -> "${outcome.userMessage} — ${outcome.actionableHint}"
                }
                shizukuTestFeedback.value = msg
                refreshAll()
            } finally {
                isTesting.value = false
            }
        }
    }

    fun setPreferenceMode(mode: ExecutionPreferenceMode) {
        viewModelScope.launch { settingsRepository.setPreferenceMode(mode) }
    }

    fun setAllowFallback(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAllowFallback(enabled) }
    }

    fun setRootEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setRootEnabled(enabled) }
    }

    private fun readHealth(): SystemHealthSnapshot {
        val pm = appContext.getSystemService(PowerManager::class.java)
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: true
        return SystemHealthSnapshot(
            hasBluetoothConnectPermission = bluetoothStateManager.hasBluetoothConnectPermission(),
            hasNotificationPermission = notificationManager.hasNotificationPermission(),
            canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
            isIgnoringBatteryOptimizations = ignoringBattery
        )
    }
}

enum class HistoryFilter(val label: String) {
    ALL("All"),
    SUCCESS("Success"),
    ALREADY_DISABLED("Already Off"),
    FAILED("Failed"),
    MISSED("Missed")
}

class HistoryViewModel(
    private val historyRepository: ExecutionHistoryRepository
) : ViewModel() {

    private val _selectedFilter = MutableStateFlow(HistoryFilter.ALL)
    val selectedFilter: StateFlow<HistoryFilter> = _selectedFilter.asStateFlow()

    val allLogs: StateFlow<List<ExecutionLogEntry>> = historyRepository.logsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val filteredLogs: StateFlow<List<ExecutionLogEntry>> = combine(
        allLogs,
        _selectedFilter
    ) { logs, filter ->
        when (filter) {
            HistoryFilter.ALL -> logs
            HistoryFilter.SUCCESS -> logs.filter { it.outcomeStatus == LogOutcomeStatus.SUCCESS }
            HistoryFilter.ALREADY_DISABLED -> logs.filter { it.outcomeStatus == LogOutcomeStatus.ALREADY_DISABLED }
            HistoryFilter.FAILED -> logs.filter { it.outcomeStatus == LogOutcomeStatus.FAILED }
            HistoryFilter.MISSED -> logs.filter { it.outcomeStatus == LogOutcomeStatus.MISSED }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    fun setFilter(filter: HistoryFilter) {
        _selectedFilter.value = filter
    }

    fun clearLogs() {
        viewModelScope.launch { historyRepository.clearLogs() }
    }

    fun buildDiagnosticsReport(): String =
        historyRepository.formatDiagnosticsReport(allLogs.value)
}

class SettingsViewModel(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val alarmScheduler: AlarmScheduler,
    private val notificationManager: NotificationManager,
    private val bluetoothStateManager: BluetoothStateManager
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), AppSettings())

    private val _systemHealth = MutableStateFlow(readHealth())
    val systemHealth: StateFlow<SystemHealthSnapshot> = _systemHealth.asStateFlow()

    fun refreshHealth() {
        _systemHealth.value = readHealth()
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    }

    fun setShowPersistentNotification(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowPersistentNotification(enabled) }
    }

    fun setNotifyOnSuccess(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setNotifyOnSuccess(enabled) }
    }

    fun setNotifyOnFailure(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setNotifyOnFailure(enabled) }
    }

    fun setExecuteMissedOnBoot(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setExecuteMissedOnBoot(enabled) }
    }

    private fun readHealth(): SystemHealthSnapshot {
        val pm = appContext.getSystemService(PowerManager::class.java)
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: true
        return SystemHealthSnapshot(
            hasBluetoothConnectPermission = bluetoothStateManager.hasBluetoothConnectPermission(),
            hasNotificationPermission = notificationManager.hasNotificationPermission(),
            canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
            isIgnoringBatteryOptimizations = ignoringBattery
        )
    }
}

class AppViewModelFactory(
    private val context: Context,
    private val container: AppContainer
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(TimerViewModel::class.java) -> TimerViewModel(
                appContext = context.applicationContext,
                bluetoothStateManager = container.bluetoothStateManager,
                timerManager = container.timerManager,
                scheduleManager = container.scheduleManager,
                settingsRepository = container.settingsRepository,
                executionSelector = container.executionProviderSelector,
                alarmScheduler = container.alarmScheduler,
                notificationManager = container.notificationManager,
                shizukuManager = container.shizukuManager
            ) as T

            modelClass.isAssignableFrom(SchedulesViewModel::class.java) -> SchedulesViewModel(
                scheduleManager = container.scheduleManager,
                alarmScheduler = container.alarmScheduler
            ) as T

            modelClass.isAssignableFrom(ExecutionAndShizukuViewModel::class.java) -> ExecutionAndShizukuViewModel(
                appContext = context.applicationContext,
                settingsRepository = container.settingsRepository,
                shizukuManager = container.shizukuManager,
                executionSelector = container.executionProviderSelector,
                rootProvider = container.rootProvider,
                bluetoothStateManager = container.bluetoothStateManager,
                alarmScheduler = container.alarmScheduler,
                notificationManager = container.notificationManager
            ) as T

            modelClass.isAssignableFrom(HistoryViewModel::class.java) -> HistoryViewModel(
                historyRepository = container.historyRepository
            ) as T

            modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
                appContext = context.applicationContext,
                settingsRepository = container.settingsRepository,
                alarmScheduler = container.alarmScheduler,
                notificationManager = container.notificationManager,
                bluetoothStateManager = container.bluetoothStateManager
            ) as T

            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
