package com.bluetoothautooff.app.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager as AndroidNotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.bluetoothautooff.app.MainActivity
import com.bluetoothautooff.app.R
import com.bluetoothautooff.app.domain.model.AppSettings
import com.bluetoothautooff.app.domain.model.ExecutionOutcome
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.receiver.TimerExpirationReceiver
import java.util.Locale

/**
 * Manages notification channels, ongoing timer notifications, and execution outcome alerts.
 */
class NotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_TIMER_COUNTDOWN = "timer_countdown"
        const val CHANNEL_EXECUTION_ALERTS = "execution_alerts"
        const val CHANNEL_SCHEDULES = "schedule_alerts"

        const val COUNTDOWN_NOTIFICATION_ID = 7001
        private const val OUTCOME_NOTIFICATION_ID_BASE = 7100
    }

    private val systemManager: AndroidNotificationManager =
        context.getSystemService(AndroidNotificationManager::class.java)

    fun ensureChannels() {
        val timerChannel = NotificationChannel(
            CHANNEL_TIMER_COUNTDOWN,
            context.getString(R.string.channel_timer_name),
            AndroidNotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_timer_desc)
            setShowBadge(false)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_EXECUTION_ALERTS,
            context.getString(R.string.channel_alerts_name),
            AndroidNotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_alerts_desc)
        }

        val schedulesChannel = NotificationChannel(
            CHANNEL_SCHEDULES,
            context.getString(R.string.channel_schedules_name),
            AndroidNotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_schedules_desc)
        }

        systemManager.createNotificationChannels(
            listOf(timerChannel, alertsChannel, schedulesChannel)
        )
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun buildCountdownNotification(
        targetEndEpochMillis: Long?,
        pausedRemainingMillis: Long?
    ): Notification {
        ensureChannels()

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            100,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelPendingIntent = buildReceiverActionIntent(
            action = TimerExpirationReceiver.ACTION_CANCEL_TIMER,
            requestCode = 101
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_TIMER_COUNTDOWN)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(contentPendingIntent)
            .addAction(0, "Cancel", cancelPendingIntent)

        if (pausedRemainingMillis != null) {
            val formatted = formatDuration(pausedRemainingMillis)
            val resumePendingIntent = buildReceiverActionIntent(
                action = TimerExpirationReceiver.ACTION_RESUME_TIMER,
                requestCode = 102
            )
            builder
                .setContentTitle("Bluetooth Auto-Off (Paused)")
                .setContentText("Remaining: $formatted")
                .setUsesChronometer(false)
                .addAction(0, "Resume", resumePendingIntent)
        } else {
            val endMillis = targetEndEpochMillis ?: System.currentTimeMillis()
            val pausePendingIntent = buildReceiverActionIntent(
                action = TimerExpirationReceiver.ACTION_PAUSE_TIMER,
                requestCode = 103
            )
            builder
                .setContentTitle("Bluetooth Auto-Off Active")
                .setContentText("Bluetooth will turn off when countdown completes")
                .setWhen(endMillis)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .addAction(0, "Pause", pausePendingIntent)
        }

        return builder.build()
    }

    fun notifyExecutionOutcome(
        outcome: ExecutionOutcome,
        triggerSource: TriggerSource,
        scheduleLabel: String?,
        settings: AppSettings
    ) {
        if (!hasNotificationPermission()) return
        ensureChannels()

        val openAppIntent = PendingIntent.getActivity(
            context,
            200,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        when (outcome) {
            is ExecutionOutcome.Success -> {
                if (!settings.notifyOnSuccess) return
                val title = if (scheduleLabel != null) {
                    "Bluetooth Turned Off ($scheduleLabel)"
                } else {
                    "Bluetooth Turned Off"
                }
                val notification = NotificationCompat.Builder(context, CHANNEL_SCHEDULES)
                    .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                    .setContentTitle(title)
                    .setContentText("${outcome.methodUsed.shortName} • ${triggerSource.displayLabel}")
                    .setStyle(NotificationCompat.BigTextStyle().bigText(outcome.message))
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent)
                    .build()
                systemManager.notify(OUTCOME_NOTIFICATION_ID_BASE + 1, notification)
            }

            is ExecutionOutcome.AlreadyDisabled -> {
                if (!settings.notifyOnSuccess) return
                val notification = NotificationCompat.Builder(context, CHANNEL_SCHEDULES)
                    .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                    .setContentTitle("Bluetooth Already Off")
                    .setContentText(outcome.message)
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent)
                    .build()
                systemManager.notify(OUTCOME_NOTIFICATION_ID_BASE + 2, notification)
            }

            is ExecutionOutcome.Failure -> {
                if (!settings.notifyOnFailure) return
                val btSettingsIntent = PendingIntent.getActivity(
                    context,
                    201,
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val title = if (scheduleLabel != null) {
                    "Bluetooth Off Failed ($scheduleLabel)"
                } else {
                    "Failed to Disable Bluetooth"
                }
                val body = "${outcome.userMessage}\n${outcome.actionableHint}"
                val notification = NotificationCompat.Builder(context, CHANNEL_EXECUTION_ALERTS)
                    .setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle(title)
                    .setContentText(outcome.userMessage)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setContentIntent(openAppIntent)
                    .addAction(0, "Bluetooth Settings", btSettingsIntent)
                    .build()
                systemManager.notify(OUTCOME_NOTIFICATION_ID_BASE + 3, notification)
            }
        }
    }

    private fun buildReceiverActionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, TimerExpirationReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
