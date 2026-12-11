package com.bluetoothautooff.app.domain.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek

enum class TimerStatus {
    IDLE,
    RUNNING,
    PAUSED
}

data class PersistedTimerState(
    val status: TimerStatus = TimerStatus.IDLE,
    val selectedDurationMinutes: Int = 15,
    val totalDurationMillis: Long = 15 * 60_000L,
    val targetEndEpochMillis: Long = 0L,
    val remainingMillisWhenPaused: Long = 0L,
    val startedAtEpochMillis: Long = 0L
)

enum class ThemeMode(val label: String) {
    SYSTEM("Follow System"),
    LIGHT("Light"),
    DARK("Dark")
}

data class AppSettings(
    val preferenceMode: ExecutionPreferenceMode = ExecutionPreferenceMode.AUTO,
    val allowFallback: Boolean = true,
    val rootEnabled: Boolean = false,
    val showPersistentNotification: Boolean = true,
    val notifyOnSuccess: Boolean = true,
    val notifyOnFailure: Boolean = true,
    val executeMissedOnBoot: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val customDurationMinutes: Int = 20
)

@Serializable
data class BluetoothSchedule(
    val id: String,
    val label: String,
    val hour: Int,
    val minute: Int,
    val repeatDaysIso: List<Int> = emptyList(),
    val enabled: Boolean = true,
    val nextTriggerEpochMillis: Long? = null,
    val lastExecutedEpochMillis: Long? = null,
    val lastStatusMessage: String? = null,
    val createdAtEpochMillis: Long = System.currentTimeMillis()
) {
    val isRecurring: Boolean
        get() = repeatDaysIso.isNotEmpty()

    fun repeatDaysOfWeek(): Set<DayOfWeek> =
        repeatDaysIso.mapNotNull { value ->
            runCatching { DayOfWeek.of(value) }.getOrNull()
        }.toSet()
}
