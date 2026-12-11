package com.bluetoothautooff.app.execution

import android.os.Build
import com.bluetoothautooff.app.bluetooth.BluetoothStateManager
import com.bluetoothautooff.app.data.SettingsRepository
import com.bluetoothautooff.app.domain.model.ErrorCategory
import com.bluetoothautooff.app.domain.model.ExecutionAttemptResult
import com.bluetoothautooff.app.domain.model.ExecutionMethod
import com.bluetoothautooff.app.domain.model.ProviderAvailability
import com.bluetoothautooff.app.domain.util.BluetoothErrorMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Method C: Optional root execution provider using su.
 * Passively inspects su binary presence unless root mode is explicitly enabled or tested.
 */
class RootBluetoothProvider(
    private val settingsRepository: SettingsRepository,
    private val bluetoothStateManager: BluetoothStateManager,
    private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }
) : BluetoothExecutionProvider {

    override val method: ExecutionMethod = ExecutionMethod.ROOT
    override val displayName: String = ExecutionMethod.ROOT.displayName

    companion object {
        private val SU_CANDIDATE_PATHS = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/vendor/bin/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su"
        )
    }

    fun findSuBinary(): String? {
        SU_CANDIDATE_PATHS.firstOrNull { path ->
            runCatching {
                val f = File(path)
                f.exists() && f.canExecute()
            }.getOrDefault(false)
        }?.let { return it }

        val pathEnv = System.getenv("PATH").orEmpty()
        for (dir in pathEnv.split(File.pathSeparatorChar)) {
            if (dir.isBlank()) continue
            val candidate = File(dir, "su")
            if (runCatching { candidate.exists() && candidate.canExecute() }.getOrDefault(false)) {
                return candidate.absolutePath
            }
        }
        return null
    }

    /**
     * Explicitly invokes `su -c id` to verify root authorization with the root manager.
     */
    suspend fun testRootAuthorization(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val suPath = findSuBinary()
            ?: return@withContext false to "No su binary detected on this device."
        val res = runSuCommand(suPath, "id")
        val granted = res.exitCode == 0 && res.output.contains("uid=0")
        val detail = if (granted) {
            "Root verified ($suPath): ${res.output}"
        } else {
            "Root check failed (exit=${res.exitCode}): ${res.output.ifBlank { "Access denied or timed out" }}"
        }
        granted to detail
    }

    override suspend fun checkAvailability(): ProviderAvailability = withContext(Dispatchers.IO) {
        val settings = settingsRepository.settingsFlow.first()
        if (!settings.rootEnabled) {
            return@withContext ProviderAvailability.Unavailable(
                category = ErrorCategory.ROOT_NOT_AVAILABLE,
                reason = "Optional Root execution is disabled in preferences.",
                actionHint = "Enable 'Allow Root Support' in Execution Preferences if your device is rooted."
            )
        }

        val suPath = findSuBinary()
            ?: return@withContext ProviderAvailability.Unavailable(
                category = ErrorCategory.ROOT_NOT_AVAILABLE,
                reason = "Root superuser binary (su) was not found on this device.",
                actionHint = "Root access is unavailable; use Shizuku instead."
            )

        ProviderAvailability.Available(
            detail = "Root binary ready at $suPath (will verify UID 0 on execution).",
            privilegeLabel = "Superuser (UID 0)"
        )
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

        val suPath = findSuBinary()
            ?: return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = ErrorCategory.ROOT_NOT_AVAILABLE,
                message = "Root binary disappeared or is not executable."
            )

        val (rootGranted, authDetail) = testRootAuthorization()
        if (!rootGranted) {
            return@withContext ExecutionAttemptResult(
                method = method,
                commandDispatched = false,
                verifiedOff = false,
                errorCategory = ErrorCategory.PERMISSION_DENIED,
                message = "Superuser access was denied or unavailable.",
                technicalDetails = authDetail
            )
        }

        val logs = mutableListOf(authDetail)
        val commands = buildList {
            if (sdkIntProvider() >= Build.VERSION_CODES.Q) {
                add("cmd_bluetooth_manager" to "cmd bluetooth_manager disable")
            }
            add("svc_bluetooth" to "svc bluetooth disable")
            add("settings_global" to "settings put global bluetooth_on 0")
        }

        for ((label, cmd) in commands) {
            val res = runSuCommand(suPath, cmd)
            logs += "$label(exit=${res.exitCode}): ${res.output.ifBlank { "<empty>" }}"
            if (bluetoothStateManager.awaitBluetoothOff(timeoutMillis = 2_500L)) {
                return@withContext ExecutionAttemptResult(
                    method = method,
                    commandDispatched = true,
                    verifiedOff = true,
                    message = "Bluetooth disabled and verified off via Root ($label).",
                    technicalDetails = logs.joinToString(" | ")
                )
            }
        }

        val combined = logs.joinToString(" | ")
        val mapped = BluetoothErrorMapper.classifyShellOrBinderFailure(combined, sdkIntProvider())
        ExecutionAttemptResult(
            method = method,
            commandDispatched = true,
            verifiedOff = false,
            errorCategory = if (mapped.category == ErrorCategory.BLUETOOTH_OPERATION_REJECTED) {
                ErrorCategory.VERIFICATION_FAILED
            } else {
                mapped.category
            },
            message = "Root commands completed, but Bluetooth remained ON after verification.",
            technicalDetails = combined
        )
    }

    private data class SuCommandResult(
        val exitCode: Int,
        val output: String
    )

    private fun runSuCommand(suBinary: String, command: String): SuCommandResult {
        var process: Process? = null
        return try {
            process = ProcessBuilder(suBinary, "-c", command)
                .redirectErrorStream(true)
                .start()

            val sb = StringBuilder()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (sb.isNotEmpty()) sb.append('\n')
                    sb.append(line)
                    line = reader.readLine()
                }
            }

            val completed = process.waitFor(5, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                SuCommandResult(-1, "Root command timed out: $command")
            } else {
                SuCommandResult(process.exitValue(), sb.toString().trim())
            }
        } catch (t: Throwable) {
            SuCommandResult(-1, "${t.javaClass.simpleName}: ${t.message}")
        } finally {
            runCatching { process?.destroy() }
        }
    }
}
