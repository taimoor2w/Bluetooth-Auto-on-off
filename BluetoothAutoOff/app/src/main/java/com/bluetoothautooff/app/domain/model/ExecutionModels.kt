package com.bluetoothautooff.app.domain.model

import kotlinx.serialization.Serializable

/**
 * Supported Bluetooth deactivation backends.
 */
enum class ExecutionMethod(val displayName: String, val shortName: String) {
    NATIVE("Native Android API", "Native API"),
    SHIZUKU("Shizuku Privileged Bridge", "Shizuku"),
    ROOT("Root Superuser (su)", "Root")
}

/**
 * User preference for selecting among execution providers.
 */
enum class ExecutionPreferenceMode(val title: String, val description: String) {
    AUTO(
        title = "Automatic (Recommended)",
        description = "Chooses the best available authorized method for your Android version."
    ),
    PREFER_NATIVE(
        title = "Prefer Native Android API",
        description = "Uses official BluetoothAdapter API (Android 8–12 only)."
    ),
    PREFER_SHIZUKU(
        title = "Prefer Shizuku",
        description = "Uses Shizuku privileged service (ideal for non-rooted Android 13+)."
    ),
    PREFER_ROOT(
        title = "Prefer Root (su)",
        description = "Uses superuser shell commands when root access is enabled."
    )
}

/**
 * Structured error categories for actionable user feedback and diagnostics.
 */
enum class ErrorCategory(val label: String) {
    NONE("Success"),
    SHIZUKU_NOT_INSTALLED("Shizuku Not Installed"),
    SHIZUKU_NOT_RUNNING("Shizuku Not Running"),
    PERMISSION_DENIED("Permission Denied"),
    UNSUPPORTED_ANDROID_VERSION("Unsupported Android Version"),
    BLUETOOTH_ALREADY_DISABLED("Bluetooth Already Off"),
    BLUETOOTH_OPERATION_REJECTED("Operation Rejected"),
    VERIFICATION_FAILED("Verification Failed"),
    OEM_RESTRICTION("Manufacturer Restriction"),
    ROOT_NOT_AVAILABLE("Root Unavailable"),
    BACKGROUND_RESTRICTION("Background Restriction"),
    UNEXPECTED_ERROR("Unexpected Error")
}

/**
 * Availability check result for an execution provider.
 */
sealed class ProviderAvailability {
    data class Available(
        val detail: String,
        val privilegeLabel: String? = null
    ) : ProviderAvailability()

    data class Unavailable(
        val category: ErrorCategory,
        val reason: String,
        val actionHint: String
    ) : ProviderAvailability()
}

/**
 * Outcome of trying one specific execution provider.
 */
data class ExecutionAttemptResult(
    val method: ExecutionMethod,
    val commandDispatched: Boolean,
    val verifiedOff: Boolean,
    val alreadyDisabled: Boolean = false,
    val errorCategory: ErrorCategory = ErrorCategory.NONE,
    val message: String,
    val technicalDetails: String? = null
)

/**
 * Aggregated result from [com.bluetoothautooff.app.execution.ExecutionProviderSelector].
 */
sealed class ExecutionOutcome {
    data class Success(
        val methodUsed: ExecutionMethod,
        val attempts: List<ExecutionAttemptResult>,
        val message: String
    ) : ExecutionOutcome()

    data class AlreadyDisabled(
        val message: String
    ) : ExecutionOutcome()

    data class Failure(
        val primaryCategory: ErrorCategory,
        val attempts: List<ExecutionAttemptResult>,
        val userMessage: String,
        val actionableHint: String
    ) : ExecutionOutcome()
}

enum class TriggerSource(val displayLabel: String) {
    MANUAL("Manual Action"),
    TIMER("Countdown Timer"),
    SCHEDULE("Scheduled Time"),
    BOOT_RECOVERY("Boot Recovery")
}

@Serializable
enum class LogOutcomeStatus {
    SUCCESS,
    ALREADY_DISABLED,
    FAILED,
    MISSED
}

/**
 * Persisted execution audit entry shown in Execution History & Logs.
 */
@Serializable
data class ExecutionLogEntry(
    val id: String,
    val timestampMillis: Long,
    val triggerSource: TriggerSource,
    val scheduleLabel: String? = null,
    val selectedMethod: String? = null,
    val attemptedMethods: List<String> = emptyList(),
    val outcomeStatus: LogOutcomeStatus,
    val errorCategory: ErrorCategory = ErrorCategory.NONE,
    val summaryMessage: String,
    val technicalDetails: String? = null,
    val deviceSummary: String
)
