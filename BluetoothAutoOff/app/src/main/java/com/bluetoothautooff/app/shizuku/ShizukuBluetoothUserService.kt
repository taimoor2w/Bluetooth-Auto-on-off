package com.bluetoothautooff.app.shizuku

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.AttributionSource
import android.content.Context
import android.os.Build
import android.os.IBinder
import android.os.Process as AndroidProcess
import android.provider.Settings
import androidx.annotation.Keep
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService running in a separate process (UID 2000 shell or UID 0 root).
 * Kept self-contained with zero dependency on app UI or DataStore state.
 */
@Keep
class ShizukuBluetoothUserService : IBluetoothControlService.Stub {

    private var serviceContext: Context? = null

    @Keep
    constructor()

    @Keep
    constructor(context: Context?) {
        this.serviceContext = context
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun getProcessUid(): Int = AndroidProcess.myUid()

    override fun getBluetoothEnabledState(): Int {
        val ctx = serviceContext
        if (ctx != null) {
            try {
                val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
                if (adapter != null) {
                    return when (adapter.state) {
                        BluetoothAdapter.STATE_ON, BluetoothAdapter.STATE_TURNING_ON -> 1
                        BluetoothAdapter.STATE_OFF -> 0
                        else -> if (adapter.isEnabled) 1 else 0
                    }
                }
            } catch (_: SecurityException) {
                // Fall back to Settings.Global or shell check below
            } catch (_: Throwable) {
                // Fall back below
            }

            val globalValue = runCatching {
                Settings.Global.getInt(ctx.contentResolver, Settings.Global.BLUETOOTH_ON, -1)
            }.getOrDefault(-1)
            if (globalValue == 0 || globalValue == 1) {
                return globalValue
            }
        }

        val shellCheck = runShellCommand("settings get global bluetooth_on")
        val trimmed = shellCheck.output.trim()
        return when (trimmed) {
            "0" -> 0
            "1" -> 1
            else -> -1
        }
    }

    override fun disableBluetooth(): String {
        val uid = AndroidProcess.myUid()
        val logs = mutableListOf<String>()

        if (getBluetoothEnabledState() == 0) {
            return buildResponse(
                success = true,
                alreadyDisabled = true,
                strategy = "precheck",
                uid = uid,
                diagnostics = "Bluetooth already off inside privileged service."
            )
        }

        // Strategy 1: cmd bluetooth_manager disable (Android 11+ / API 30+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val res = runShellCommand("cmd bluetooth_manager disable")
            logs += "cmd_bluetooth_manager(exit=${res.exitCode}): ${res.output.ifBlank { "<empty>" }}"
            if (awaitDisabledBrief()) {
                return buildResponse(
                    success = true,
                    alreadyDisabled = false,
                    strategy = "cmd_bluetooth_manager",
                    uid = uid,
                    diagnostics = logs.joinToString(" | ")
                )
            }
        }

        // Strategy 2: svc bluetooth disable (Android 8–16 fallback)
        val svcRes = runShellCommand("svc bluetooth disable")
        logs += "svc_bluetooth(exit=${svcRes.exitCode}): ${svcRes.output.ifBlank { "<empty>" }}"
        if (awaitDisabledBrief()) {
            return buildResponse(
                success = true,
                alreadyDisabled = false,
                strategy = "svc_bluetooth",
                uid = uid,
                diagnostics = logs.joinToString(" | ")
            )
        }

        // Strategy 3: Direct IBluetoothManager Binder reflection with version-matched signature
        val binderAttempt = tryDirectBinderDisable(uid)
        logs += "binder_reflection: $binderAttempt"
        if (awaitDisabledBrief()) {
            return buildResponse(
                success = true,
                alreadyDisabled = false,
                strategy = "binder_reflection",
                uid = uid,
                diagnostics = logs.joinToString(" | ")
            )
        }

        // Strategy 4: Root-backed Shizuku fallback (UID 0 only)
        if (uid == 0) {
            val settingsRes = runShellCommand("settings put global bluetooth_on 0")
            logs += "settings_put(exit=${settingsRes.exitCode}): ${settingsRes.output.ifBlank { "<empty>" }}"
            if (awaitDisabledBrief()) {
                return buildResponse(
                    success = true,
                    alreadyDisabled = false,
                    strategy = "settings_global_root",
                    uid = uid,
                    diagnostics = logs.joinToString(" | ")
                )
            }
        }

        return buildResponse(
            success = false,
            alreadyDisabled = false,
            strategy = "none",
            uid = uid,
            diagnostics = logs.joinToString(" | ")
        )
    }

    private fun awaitDisabledBrief(): Boolean {
        repeat(10) {
            if (getBluetoothEnabledState() == 0) {
                return true
            }
            try {
                Thread.sleep(150L)
            } catch (_: InterruptedException) {
                return getBluetoothEnabledState() == 0
            }
        }
        return getBluetoothEnabledState() == 0
    }

    @SuppressLint("PrivateApi", "NewApi")
    private fun tryDirectBinderDisable(uid: Int): String {
        return try {
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getMethod("getService", String::class.java)
            val rawBinder = getService.invoke(null, "bluetooth_manager") as? IBinder
                ?: return "bluetooth_manager service binder null"

            val stubClass = Class.forName("android.bluetooth.IBluetoothManager\$Stub")
            val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
            val manager = asInterface.invoke(null, rawBinder)
                ?: return "IBluetoothManager.Stub.asInterface returned null"

            val callerPkg = if (uid == 0) "root" else "com.android.shell"
            val methods = manager.javaClass.methods.filter { it.name == "disable" }
            if (methods.isEmpty()) {
                return "No disable() method found on IBluetoothManager"
            }

            // Try matching signatures by parameter types across Android 8–16
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val attrSource = AttributionSource.Builder(uid)
                    .setPackageName(callerPkg)
                    .build()

                val attrBoolMethod = methods.firstOrNull {
                    val p = it.parameterTypes
                    p.size == 2 && p[0] == AttributionSource::class.java && p[1] == Boolean::class.javaPrimitiveType
                }
                if (attrBoolMethod != null) {
                    val result = attrBoolMethod.invoke(manager, attrSource, true)
                    return "disable(AttributionSource, Boolean) -> $result"
                }

                val boolAttrMethod = methods.firstOrNull {
                    val p = it.parameterTypes
                    p.size == 2 && p[0] == Boolean::class.javaPrimitiveType && p[1] == AttributionSource::class.java
                }
                if (boolAttrMethod != null) {
                    val result = boolAttrMethod.invoke(manager, true, attrSource)
                    return "disable(Boolean, AttributionSource) -> $result"
                }
            }

            val pkgBoolMethod = methods.firstOrNull {
                val p = it.parameterTypes
                p.size == 2 && p[0] == String::class.java && p[1] == Boolean::class.javaPrimitiveType
            }
            if (pkgBoolMethod != null) {
                val result = pkgBoolMethod.invoke(manager, callerPkg, true)
                return "disable(String, Boolean) -> $result"
            }

            val boolOnlyMethod = methods.firstOrNull {
                val p = it.parameterTypes
                p.size == 1 && p[0] == Boolean::class.javaPrimitiveType
            }
            if (boolOnlyMethod != null) {
                val result = boolOnlyMethod.invoke(manager, true)
                return "disable(Boolean) -> $result"
            }

            "Unsupported disable() signature: ${methods.joinToString { it.parameterTypes.joinToString(",") { t -> t.simpleName } }}"
        } catch (t: Throwable) {
            val rootCause = t.cause ?: t
            "${rootCause.javaClass.simpleName}: ${rootCause.message ?: "unknown"}"
        }
    }

    private data class ShellCommandResult(
        val exitCode: Int,
        val output: String
    )

    private fun runShellCommand(command: String): ShellCommandResult {
        var process: Process? = null
        return try {
            process = ProcessBuilder("sh", "-c", command)
                .redirectErrorStream(true)
                .start()

            val outputBuilder = StringBuilder()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (outputBuilder.isNotEmpty()) outputBuilder.append('\n')
                    outputBuilder.append(line)
                    line = reader.readLine()
                }
            }

            val finished = process.waitFor(4, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                ShellCommandResult(-1, "Command timed out: $command")
            } else {
                ShellCommandResult(process.exitValue(), outputBuilder.toString().trim())
            }
        } catch (t: Throwable) {
            ShellCommandResult(-1, "${t.javaClass.simpleName}: ${t.message}")
        } finally {
            runCatching { process?.destroy() }
        }
    }

    private fun buildResponse(
        success: Boolean,
        alreadyDisabled: Boolean,
        strategy: String,
        uid: Int,
        diagnostics: String
    ): String {
        return JSONObject().apply {
            put("success", success)
            put("alreadyDisabled", alreadyDisabled)
            put("strategy", strategy)
            put("uid", uid)
            put("diagnostics", diagnostics)
        }.toString()
    }
}
