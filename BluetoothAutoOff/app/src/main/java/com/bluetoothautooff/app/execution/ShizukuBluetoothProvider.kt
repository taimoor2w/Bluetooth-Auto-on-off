package com.bluetoothautooff.app.execution

import com.bluetoothautooff.app.bluetooth.BluetoothStateManager
import com.bluetoothautooff.app.domain.model.ErrorCategory
import com.bluetoothautooff.app.domain.model.ExecutionAttemptResult
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ProviderAvailability
import com.bluetoothautooff.app.domain.util.BluetoothErrorMapper
import com.bluetoothautooff.app.shizuku.ShizukuConnectionState
import com.bluetoothautooff.app.shizuku.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Method B: Shizuku privileged execution provider.
 * Binds a dedicated AIDL UserService running under Shizuku's UID (2000 shell or 0 root)
 * and always verifies the final OS Bluetooth state before reporting success.
 */
class ShizukuBluetoothProvider(
    private val shizukuManager: ShizukuManager,
    private val bluetoothStateManager: BluetoothStateManager
) : BluetoothExecutionProvider {

    override val method: ExecutionMethod = ExecutionMethod.SHIZUKU
    override val displayName: String = ExecutionMethod.SHIZUKU.displayName

    override suspend fun checkAvailability(): ProviderAvailability {
        val status = shizukuManager.refreshStatus()
        return when (status.connectionState) {
            ShizukuConnectionState.NOT_INSTALLED -> ProviderAvailability.Unavailable(
                category = ErrorCategory.SHIZUKU_NOT_INSTALLED,
                reason = "Shizuku is not installed on this device.",
                actionHint = "Install Shizuku and activate it via Wireless Debugging or ADB."
            )

            ShizukuConnectionState.NOT_RUNNING -> ProviderAvailability.Unavailable(
                category = ErrorCategory.SHIZUKU_NOT_RUNNING,
                reason = "Shizuku is installed but the Shizuku service is not running.",
                actionHint = "Open Shizuku and start the service via Wireless Debugging or ADB."
            )

            ShizukuConnectionState.PRE_V11_UNSUPPORTED -> ProviderAvailability.Unavailable(
                category = ErrorCategory.UNSUPPORTED_ANDROID_VERSION,
                reason = "Installed Shizuku version is older than v11 and unsupported.",
                actionHint = "Update Shizuku to the latest release."
            )

            ShizukuConnectionState.PERMISSION_REQUIRED -> ProviderAvailability.Unavailable(
                category = ErrorCategory.PERMISSION_DENIED,
                reason = "Bluetooth Auto-Off is not authorized in Shizuku.",
                actionHint = "Tap 'Authorize Shizuku' to grant permission."
            )

            ShizukuConnectionState.READY -> ProviderAvailability.Available(
                detail = "Shizuku binder is connected and authorized (${status.privilegeDescription}).",
                privilegeLabel = status.privilegeDescription
            )
        }
    }

    override suspend fun disableBluetooth(): ExecutionAttemptResult = withContext(Dispatchers.IO) {
        val initial = bluetoothStateManager.getCurrentSnapshot()
        if (initial.isDefinitelyOff) {
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = true,
                alreadyDisabled = true,
                errorCategory = ErrorCategory.BLUETOOTH_ALREADY_DISABLED,
                message = "Bluetooth is already turned off."
            )
        }

        val availability = checkAvailability()
        if (availability is ProviderAvailability.Unavailable) {
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = availability.category,
                message = availability.reason,
                technicalDetails = availability.actionHint
            )
        }

        val callResult = shizukuManager.withBoundService { service ->
            service.disableBluetooth()
        }

        val rawJson = callResult.getOrElse { error ->
            val mapped = BluetoothErrorMapper.classifyShellOrBinderFailure(error.message.orEmpty())
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = mapped.category,
                message = "Failed to execute via Shizuku UserService: ${mapped.userMessage}",
                technicalDetails = "${error.javaClass.simpleName}: ${error.message} | ${mapped.actionableHint}"
            )
        }

        val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
        val remoteReportedSuccess = parsed?.optBoolean("success", false) ?: false
        val remoteAlreadyDisabled = parsed?.optBoolean("alreadyDisabled", false) ?: false
        val strategy = parsed?.optString("strategy", "unknown") ?: "unknown"
        val uid = parsed?.optInt("uid", -1) ?: -1
        val diagnostics = parsed?.optString("diagnostics", rawJson) ?: rawJson

        if (remoteAlreadyDisabled && bluetoothStateManager.getCurrentSnapshot().isDefinitelyOff) {
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = true,
                alreadyDisabled = true,
                errorCategory = ErrorCategory.BLUETOOTH_ALREADY_DISABLED,
                message = "Bluetooth is already disabled.",
                technicalDetails = diagnostics
            )
        }

        // Independently verify from host app state manager AND privileged service state
        val verifiedOff = bluetoothStateManager.awaitBluetoothOff(timeoutMillis = 4_000L) ||
            checkPrivilegedOffFallback()

        if (verifiedOff) {
            ExecutionAttemptResult(
                method = method,
                commandDispatched = true,
                verifiedOff = true,
                message = "Bluetooth disabled and verified off via Shizuku ($strategy, UID $uid).",
                technicalDetails = diagnostics
            )
        } else {
            val mapped = BluetoothErrorMapper.classifyShellOrBinderFailure(diagnostics)
            val category = if (remoteReportedSuccess) {
                ErrorCategory.VERIFICATION_FAILED
            } else {
                mapped.category
            }
            val msg = if (remoteReportedSuccess) {
                "Shizuku command ran ($strategy) but Bluetooth remained ON after verification."
            } else {
                "${mapped.userMessage} (${mapped.actionableHint})"
            }
            ExecutionAttemptResult(
                method = method,
                commandDispatched = remoteReportedSuccess,
                verifiedOff = false,
                errorCategory = category,
                message = msg,
                technicalDetails = "UID=$uid | $diagnostics"
            )
        }
    }

    private suspend fun checkPrivilegedOffFallback(): Boolean {
        if (bluetoothStateManager.hasBluetoothConnectPermission()) {
            return bluetoothStateManager.getCurrentSnapshot().isDefinitelyOff
        }
        val state = shizukuManager.withBoundService { it.bluetoothEnabledState }.getOrNull()
        return state == 0
    }
}
