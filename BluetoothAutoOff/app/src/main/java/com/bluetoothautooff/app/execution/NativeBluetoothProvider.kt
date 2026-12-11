package com.bluetoothautooff.app.execution

import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import com.bluetoothautooff.app.bluetooth.BluetoothStateManager
import com.bluetoothautooff.app.domain.model.ErrorCategory
import com.bluetoothautooff.app.domain.model.ExecutionAttemptResult
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ProviderAvailability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Method A: Official Android BluetoothAdapter API provider.
 * Works on Android 8.0–12 (API 26–32) with appropriate permissions, and explicitly
 * respects Android 13+ (API 33+) restrictions where BluetoothAdapter.disable() is blocked.
 */
class NativeBluetoothProvider(
    private val context: Context,
    private val bluetoothStateManager: BluetoothStateManager,
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }
) : BluetoothExecutionProvider {

    override val method: ExecutionMethod = ExecutionMethod.NATIVE
    override val displayName: String = ExecutionMethod.NATIVE.displayName

    override suspend fun checkAvailability(): ProviderAvailability {
        val snapshot = bluetoothStateManager.getCurrentSnapshot()
        if (!snapshot.adapterSupported) {
            return ProviderAvailability.Unavailable(
                category = ErrorCategory.UNEXPECTED_ERROR,
                reason = "This device does not expose a Bluetooth adapter.",
                actionHint = "Bluetooth hardware was not detected."
            )
        }

        val sdk = sdkIntProvider()
        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            return ProviderAvailability.Unavailable(
                category = ErrorCategory.UNSUPPORTED_ANDROID_VERSION,
                reason = "Android 13+ (API $sdk) blocks regular apps from programmatically disabling Bluetooth.",
                actionHint = "Enable Shizuku (recommended without root) or Root support for automatic disabling."
            )
        }

        if (sdk >= Build.VERSION_CODES.S && !bluetoothStateManager.hasBluetoothConnectPermission()) {
            return ProviderAvailability.Unavailable(
                category = ErrorCategory.PERMISSION_DENIED,
                reason = "Nearby Devices (BLUETOOTH_CONNECT) permission is not granted.",
                actionHint = "Grant Nearby Devices permission in the Permissions tab or app settings."
            )
        }

        if (sdk <= Build.VERSION_CODES.R && !bluetoothStateManager.hasLegacyBluetoothAdminPermission()) {
            return ProviderAvailability.Unavailable(
                category = ErrorCategory.PERMISSION_DENIED,
                reason = "BLUETOOTH_ADMIN permission is unavailable.",
                actionHint = "Reinstall or check app permissions in system settings."
            )
        }

        return ProviderAvailability.Available(
            detail = "Official BluetoothAdapter API is permitted on Android API $sdk.",
            privilegeLabel = "Standard App API"
        )
    }

    override suspend fun disableBluetooth(): ExecutionAttemptResult = withContext(Dispatchers.IO) {
        val initialSnapshot = bluetoothStateManager.getCurrentSnapshot()
        if (initialSnapshot.isDefinitelyOff) {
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

        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = ErrorCategory.UNEXPECTED_ERROR,
                message = "BluetoothAdapter instance is null."
            )

        val apiCallAccepted = try {
            @Suppress("DEPRECATION")
            adapter.disable()
        } catch (se: SecurityException) {
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = ErrorCategory.PERMISSION_DENIED,
                message = "Native Bluetooth API threw SecurityException.",
                technicalDetails = se.localizedMessage
            )
        } catch (t: Throwable) {
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = ErrorCategory.UNEXPECTED_ERROR,
                message = "Native Bluetooth API failed unexpectedly.",
                technicalDetails = t.localizedMessage
            )
        }

        if (!apiCallAccepted) {
            val postState = bluetoothStateManager.getCurrentSnapshot()
            if (postState.isDefinitelyOff) {
                return@withContext ExecutionAttemptResult(
                    method = method,
                    commandDispatched = true,
                    verifiedOff = true,
                    message = "Bluetooth verified off via Native API."
                )
            }
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = ErrorCategory.BLUETOOTH_OPERATION_REJECTED,
                message = "BluetoothAdapter.disable() returned false.",
                technicalDetails = "OEM policy or OS restrictions rejected the call on API ${sdkIntProvider()}."
            )
        }

        val verifiedOff = bluetoothStateManager.awaitBluetoothOff(timeoutMillis = 4_500L)
        if (verifiedOff) {
            ExecutionAttemptResult(
                method = method,
                commandDispatched = true,
                verifiedOff = true,
                message = "Bluetooth disabled and verified off via Native Android API."
            )
        } else {
            val current = bluetoothStateManager.getCurrentSnapshot()
            ExecutionAttemptResult(
                method = method,
                commandDispatched = true,
                verifiedOff = false,
                errorCategory = ErrorCategory.VERIFICATION_FAILED,
                message = "Native API call was accepted, but Bluetooth remained ${current.state.label}.",
                technicalDetails = "Post-state verification failed after 4.5s timeout."
            )
        }
    }
}
