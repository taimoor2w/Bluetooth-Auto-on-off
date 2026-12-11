package com.bluetoothautooff.app.domain.util

import android.os.Build
import com.bluetoothautooff.app.domain.model.ErrorCategory

/**
 * Provides Android OS and OEM compatibility metadata plus structured shell/binder error diagnosis.
 */
object DeviceCompatInfo {

    fun currentDeviceSummary(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return "$manufacturer $model (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})"
    }

    fun isAndroid13OrNewer(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= 33

    fun isXiaomiFamily(manufacturer: String = Build.MANUFACTURER.orEmpty()): Boolean {
        val normalized = manufacturer.lowercase()
        return normalized.contains("xiaomi") ||
            normalized.contains("redmi") ||
            normalized.contains("poco")
    }

    fun isOppoRealmeOnePlus(manufacturer: String = Build.MANUFACTURER.orEmpty()): Boolean {
        val normalized = manufacturer.lowercase()
        return normalized.contains("oppo") ||
            normalized.contains("realme") ||
            normalized.contains("oneplus")
    }

    fun isSamsung(manufacturer: String = Build.MANUFACTURER.orEmpty()): Boolean =
        manufacturer.lowercase().contains("samsung")

    fun oemReliabilityAdvice(manufacturer: String = Build.MANUFACTURER.orEmpty()): List<String> {
        val advice = mutableListOf<String>()
        when {
            isXiaomiFamily(manufacturer) -> {
                advice += "MIUI / HyperOS: Enable Autostart for Bluetooth Auto-Off and set Battery Saver to 'No restrictions'."
                advice += "For Shizuku ADB control on Xiaomi/Redmi/POCO, enable 'USB debugging (Security settings)' in Developer Options."
            }
            isOppoRealmeOnePlus(manufacturer) -> {
                advice += "ColorOS / OxygenOS / Realme UI: Allow background activity & disable 'Freeze when in background'."
                advice += "For Shizuku control, enable 'Disable permission monitoring' in Developer Options if shell commands are rejected."
            }
            isSamsung(manufacturer) -> {
                advice += "Samsung One UI: Add Bluetooth Auto-Off to 'Never sleeping apps' under Device Care -> Battery -> Background usage limits."
                advice += "One UI 5+ (Android 13+) restricts non-privileged Bluetooth toggles; use Shizuku or Root."
            }
            else -> {
                advice += "Grant Unrestricted battery usage and Alarms & reminders permission for reliable execution during Doze."
            }
        }
        return advice
    }
}

/**
 * Maps raw shell outputs and exceptions into meaningful [ErrorCategory] and user hints.
 */
object BluetoothErrorMapper {

    data class MappedError(
        val category: ErrorCategory,
        val userMessage: String,
        val actionableHint: String
    )

    fun classifyShellOrBinderFailure(
        rawOutput: String,
        sdkInt: Int = Build.VERSION.SDK_INT,
        manufacturer: String = Build.MANUFACTURER.orEmpty()
    ): MappedError {
        val lower = rawOutput.lowercase()

        return when {
            lower.contains("foreground user") || lower.contains("checkifcallerisforegrounduser") -> MappedError(
                category = ErrorCategory.OEM_RESTRICTION,
                userMessage = "System blocked Bluetooth change because caller is not in the foreground user context.",
                actionableHint = if (sdkInt >= 33) {
                    "Android ${sdkIntToName(sdkInt)} restricts shell (UID 2000) Bluetooth state changes on this build. Use Root (su) or Shizuku started via Root."
                } else {
                    "Try again while unlocked or configure Root execution."
                }
            )

            lower.contains("bluetooth_connect") ||
                lower.contains("securityexception") ||
                lower.contains("permission denial") ||
                lower.contains("not allowed to") -> {
                val oemHint = when {
                    DeviceCompatInfo.isXiaomiFamily(manufacturer) ->
                        "On Xiaomi/HyperOS, enable 'USB debugging (Security settings)' in Developer Options, or grant Nearby Devices permission."
                    DeviceCompatInfo.isOppoRealmeOnePlus(manufacturer) ->
                        "On Oppo/Realme/OnePlus, enable 'Disable permission monitoring' in Developer Options."
                    else ->
                        "Ensure Nearby Devices permission is granted, or on Android 14–16 use Root/system privileges if the ROM blocks shell UID 2000."
                }
                MappedError(
                    category = if (DeviceCompatInfo.isXiaomiFamily(manufacturer) || DeviceCompatInfo.isOppoRealmeOnePlus(manufacturer)) {
                        ErrorCategory.OEM_RESTRICTION
                    } else {
                        ErrorCategory.PERMISSION_DENIED
                    },
                    userMessage = "Bluetooth permission or security policy rejected the privileged call.",
                    actionableHint = oemHint
                )
            }

            lower.contains("unknown command") || lower.contains("can't find service") || lower.contains("not found") -> MappedError(
                category = ErrorCategory.UNSUPPORTED_ANDROID_VERSION,
                userMessage = "This Android build does not support the attempted Bluetooth shell command.",
                actionableHint = "The selector will try alternative strategies or fallback providers."
            )

            lower.contains("deadobject") || lower.contains("binder") && lower.contains("dead") -> MappedError(
                category = ErrorCategory.SHIZUKU_NOT_RUNNING,
                userMessage = "Shizuku service disconnected before completing the operation.",
                actionableHint = "Re-open Shizuku to verify it is running and retry."
            )

            else -> MappedError(
                category = ErrorCategory.BLUETOOTH_OPERATION_REJECTED,
                userMessage = "Bluetooth deactivation command was rejected by the device.",
                actionableHint = "Inspect Execution Logs for technical stderr/output and verify your execution method permissions."
            )
        }
    }

    private fun sdkIntToName(sdkInt: Int): String = when (sdkInt) {
        33 -> "13"
        34 -> "14"
        35 -> "15"
        36 -> "16"
        else -> "API $sdkInt"
    }
}
