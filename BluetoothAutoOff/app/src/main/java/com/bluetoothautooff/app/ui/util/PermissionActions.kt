package com.bluetoothautooff.app.ui.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.bluetoothautooff.app.shizuku.ShizukuManager

object PermissionActions {

    fun openExactAlarmSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        }
        startSafely(context, intent) {
            openAppDetails(context)
        }
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationRequest(context: Context) {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        startSafely(context, intent) {
            startSafely(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) {
                openAppDetails(context)
            }
        }
    }

    fun openAppDetails(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        startSafely(context, intent)
    }

    fun openDeveloperOptions(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        startSafely(context, intent) {
            startSafely(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openBluetoothSettings(context: Context) {
        startSafely(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    fun openShizukuOrDownload(context: Context) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(ShizukuManager.SHIZUKU_PACKAGE_NAME)
        if (launchIntent != null) {
            startSafely(context, launchIntent)
            return
        }
        val playIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=${ShizukuManager.SHIZUKU_PACKAGE_NAME}")
        )
        startSafely(context, playIntent) {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://github.com/RikkaApps/Shizuku/releases")
            )
            startSafely(context, webIntent)
        }
    }

    private fun startSafely(
        context: Context,
        intent: Intent,
        onFallback: (() -> Unit)? = null
    ) {
        val launched = runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!launched) {
            onFallback?.invoke()
        }
    }
}
