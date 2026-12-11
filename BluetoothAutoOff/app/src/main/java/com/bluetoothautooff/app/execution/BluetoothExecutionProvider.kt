package com.bluetoothautooff.app.execution

import com.bluetoothautooff.app.domain.model.ExecutionAttemptResult
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.ProviderAvailability
import com.bluetoothautooff.app.domain.model.TriggerSource

/**
 * Abstraction for a single Bluetooth deactivation mechanism (Native, Shizuku, or Root).
 */
interface BluetoothExecutionProvider {
    val method: ExecutionMethod
    val displayName: String

    suspend fun checkAvailability(): ProviderAvailability
    suspend fun disableBluetooth(): ExecutionAttemptResult
}

/**
 * Decoupled boundary used by TimerManager, ScheduleManager, Receivers, and UI
 * so timing/scheduling never depends directly on Native/Shizuku/Root details.
 */
interface BluetoothActionExecutor {
    suspend fun disableBluetooth(
        triggerSource: TriggerSource,
        scheduleLabel: String? = null
    ): ExecutionOutcome
}
