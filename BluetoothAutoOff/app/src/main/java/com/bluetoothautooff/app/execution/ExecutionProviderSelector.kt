package com.bluetoothautooff.app.execution

import android.os.Build
import com.bluetoothautooff.app.bluetooth.BluetoothStateManager
import com.bluetoothautooff.app.data.ExecutionHistoryRepository
import com.bluetoothautooff.app.data.SettingsRepository
import com.bluetoothautooff.app.domain.model.AppSettings
import com.bluetoothautooff.app.domain.model.ErrorCategory
import com.bluetoothautooff.app.domain.model.ExecutionAttemptResult
import com.bluetoothautooff.app.domain.model.ExecutionLogEntry
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.ExecutionPreferenceMode
import com.bluetoothautooff.app.domain.model.LogOutcomeStatus
import com.bluetoothautooff.app.domain.model.ProviderAvailability
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.domain.util.DeviceCompatInfo
import kotlinx.coroutines.flow.first
import java.util.UUID

data class ResolvedProviderPreview(
    val activeMethod: ExecutionMethod?,
    val statusLabel: String,
    val detail: String,
    val isReady: Boolean
)

/**
 * Evaluates available execution providers, selects the highest-priority authorized method
 * for the current Android version and user preferences, verifies Bluetooth deactivation,
 * falls back cleanly when permitted, and logs every execution attempt.
 */
class ExecutionProviderSelector(
    private val bluetoothStateManager: BluetoothStateManager,
    private val nativeProvider: BluetoothExecutionProvider,
    private val shizukuProvider: BluetoothExecutionProvider,
    private val rootProvider: BluetoothExecutionProvider,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: ExecutionHistoryRepository,
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) : BluetoothActionExecutor {

    private val providerMap: Map<ExecutionMethod, BluetoothExecutionProvider> = mapOf(
        ExecutionMethod.NATIVE to nativeProvider,
        ExecutionMethod.SHIZUKU to shizukuProvider,
        ExecutionMethod.ROOT to rootProvider
    )

    suspend fun getAllAvailabilities(): Map<ExecutionMethod, ProviderAvailability> {
        return mapOf(
            ExecutionMethod.NATIVE to nativeProvider.checkAvailability(),
            ExecutionMethod.SHIZUKU to shizukuProvider.checkAvailability(),
            ExecutionMethod.ROOT to rootProvider.checkAvailability()
        )
    }

    suspend fun previewActiveMethod(): ResolvedProviderPreview {
        val settings = settingsRepository.settingsFlow.first()
        val ordered = resolveOrderedMethods(settings)
        val availabilities = getAllAvailabilities()

        for (method in ordered) {
            val availability = availabilities[method]
            if (availability is ProviderAvailability.Available) {
                return ResolvedProviderPreview(
                    activeMethod = method,
                    statusLabel = "${method.shortName} (Ready)",
                    detail = availability.detail,
                    isReady = true
                )
            }
        }

        val primary = ordered.firstOrNull()
        val primaryAvail = primary?.let { availabilities[it] } as? ProviderAvailability.Unavailable
        return ResolvedProviderPreview(
            activeMethod = primary,
            statusLabel = "Setup Required",
            detail = primaryAvail?.reason ?: "No authorized Bluetooth control method is currently available.",
            isReady = false
        )
    }

    override suspend fun disableBluetooth(
        triggerSource: TriggerSource,
        scheduleLabel: String?
    ): ExecutionOutcome {
        val initialSnapshot = bluetoothStateManager.getCurrentSnapshot()
        if (initialSnapshot.isDefinitelyOff) {
            val msg = "Bluetooth is already off; no deactivation needed."
            recordLog(
                triggerSource = triggerSource,
                scheduleLabel = scheduleLabel,
                selectedMethod = null,
                attemptedMethods = emptyList(),
                status = LogOutcomeStatus.ALREADY_DISABLED,
                errorCategory = ErrorCategory.BLUETOOTH_ALREADY_DISABLED,
                summary = msg,
                technicalDetails = initialSnapshot.statusMessage
            )
            return ExecutionOutcome.AlreadyDisabled(msg)
        }

        val settings = settingsRepository.settingsFlow.first()
        val orderedMethods = resolveOrderedMethods(settings)
        val attempts = mutableListOf<ExecutionAttemptResult>()

        for (method in orderedMethods) {
            val provider = providerMap[method] ?: continue
            val availability = provider.checkAvailability()
            if (availability is ProviderAvailability.Unavailable) {
                attempts += ExecutionAttemptResult(
                    method = method,
                    commandDispatched = false,
                    verifiedOff = false,
                    errorCategory = availability.category,
                    message = availability.reason,
                    technicalDetails = availability.actionHint
                )
                continue
            }

            val result = provider.disableBluetooth()
            attempts += result

            if (result.alreadyDisabled) {
                recordLog(
                    triggerSource = triggerSource,
                    scheduleLabel = scheduleLabel,
                    selectedMethod = method.displayName,
                    attemptedMethods = attempts.map { it.method.shortName },
                    status = LogOutcomeStatus.ALREADY_DISABLED,
                    errorCategory = ErrorCategory.BLUETOOTH_ALREADY_DISABLED,
                    summary = result.message,
                    technicalDetails = formatAttemptDiagnostics(attempts)
                )
                return ExecutionOutcome.AlreadyDisabled(result.message)
            }

            if (result.verifiedOff) {
                recordLog(
                    triggerSource = triggerSource,
                    scheduleLabel = scheduleLabel,
                    selectedMethod = method.displayName,
                    attemptedMethods = attempts.map { it.method.shortName },
                    status = LogOutcomeStatus.SUCCESS,
                    errorCategory = ErrorCategory.NONE,
                    summary = result.message,
                    technicalDetails = formatAttemptDiagnostics(attempts)
                )
                return ExecutionOutcome.Success(
                    methodUsed = method,
                    attempts = attempts,
                    message = result.message
                )
            }
        }

        val primaryFailure = attempts.firstOrNull {
            it.commandDispatched && !it.verifiedOff
        } ?: attempts.firstOrNull {
            it.errorCategory != ErrorCategory.UNSUPPORTED_ANDROID_VERSION
        } ?: attempts.firstOrNull()

        val primaryCategory = primaryFailure?.errorCategory ?: ErrorCategory.UNEXPECTED_ERROR
        val userMsg = primaryFailure?.message
            ?: "No authorized execution method could disable Bluetooth."
        val hint = primaryFailure?.technicalDetails
            ?: "Configure Shizuku (Android 13+) or enable Root support in Execution Preferences."

        recordLog(
            triggerSource = triggerSource,
            scheduleLabel = scheduleLabel,
            selectedMethod = primaryFailure?.method?.displayName,
            attemptedMethods = attempts.map { it.method.shortName },
            status = LogOutcomeStatus.FAILED,
            errorCategory = primaryCategory,
            summary = userMsg,
            technicalDetails = formatAttemptDiagnostics(attempts)
        )

        return ExecutionOutcome.Failure(
            primaryCategory = primaryCategory,
            attempts = attempts,
            userMessage = userMsg,
            actionableHint = hint
        )
    }

    fun resolveOrderedMethods(settings: AppSettings): List<ExecutionMethod> {
        val sdk = sdkIntProvider()
        val includeRoot = settings.rootEnabled

        val autoOrder = buildList {
            if (sdk < Build.VERSION_CODES.TIRAMISU) {
                add(ExecutionMethod.NATIVE)
                add(ExecutionMethod.SHIZUKU)
                if (includeRoot) add(ExecutionMethod.ROOT)
            } else {
                add(ExecutionMethod.SHIZUKU)
                if (includeRoot) add(ExecutionMethod.ROOT)
                add(ExecutionMethod.NATIVE)
            }
        }

        if (settings.preferenceMode == ExecutionPreferenceMode.AUTO) {
            return autoOrder
        }

        val preferred = when (settings.preferenceMode) {
            ExecutionPreferenceMode.PREFER_NATIVE -> ExecutionMethod.NATIVE
            ExecutionPreferenceMode.PREFER_SHIZUKU -> ExecutionMethod.SHIZUKU
            ExecutionPreferenceMode.PREFER_ROOT -> ExecutionMethod.ROOT
            ExecutionPreferenceMode.AUTO -> ExecutionMethod.NATIVE
        }

        if (!settings.allowFallback) {
            return listOf(preferred)
        }

        return buildList {
            add(preferred)
            autoOrder.forEach { candidate ->
                if (candidate != preferred) add(candidate)
            }
        }
    }

    private fun formatAttemptDiagnostics(attempts: List<ExecutionAttemptResult>): String {
        if (attempts.isEmpty()) return "No providers attempted."
        return attempts.joinToString("\n") { attempt ->
            "[${attempt.method.shortName}] verifiedOff=${attempt.verifiedOff}, category=${attempt.errorCategory.name}: ${attempt.message}" +
                (attempt.technicalDetails?.let { " | $it" } ?: "")
        }
    }

    private suspend fun recordLog(
        triggerSource: TriggerSource,
        scheduleLabel: String?,
        selectedMethod: String?,
        attemptedMethods: List<String>,
        status: LogOutcomeStatus,
        errorCategory: ErrorCategory,
        summary: String,
        technicalDetails: String?
    ) {
        historyRepository.appendLog(
            ExecutionLogEntry(
                id = UUID.randomUUID().toString(),
                timestampMillis = clockMillis(),
                triggerSource = triggerSource,
                scheduleLabel = scheduleLabel,
                selectedMethod = selectedMethod,
                attemptedMethods = attemptedMethods,
                outcomeStatus = status,
                errorCategory = errorCategory,
                summaryMessage = summary,
                technicalDetails = technicalDetails,
                deviceSummary = DeviceCompatInfo.currentDeviceSummary()
            )
        )
    }
}
