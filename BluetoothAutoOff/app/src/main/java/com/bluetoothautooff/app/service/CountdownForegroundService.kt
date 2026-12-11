package com.bluetoothautooff.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.bluetoothautooff.app.BluetoothAutoOffApp
import com.bluetoothautooff.app.notification.CountdownNotificationController
import com.bluetoothautooff.app.notification.NotificationManager

/**
 * Displays a persistent status-bar countdown notification while a timer is active.
 * Actual expiration relies on AlarmManager + DataStore so OS process kills cannot drop the timer.
 */
class CountdownForegroundService : Service() {

    companion object {
        private const val ACTION_SHOW_RUNNING = "com.bluetoothautooff.app.service.SHOW_RUNNING"
        private const val ACTION_SHOW_PAUSED = "com.bluetoothautooff.app.service.SHOW_PAUSED"
        private const val ACTION_STOP = "com.bluetoothautooff.app.service.STOP"

        private const val EXTRA_TARGET_END_MS = "extra_target_end_ms"
        private const val EXTRA_PAUSED_REMAINING_MS = "extra_paused_remaining_ms"

        fun createController(context: Context): CountdownNotificationController {
            val appContext = context.applicationContext
            return object : CountdownNotificationController {
                override fun onTimerStartedOrResumed(
                    targetEndEpochMillis: Long,
                    totalDurationMillis: Long
                ) {
                    val intent = Intent(appContext, CountdownForegroundService::class.java).apply {
                        action = ACTION_SHOW_RUNNING
                        putExtra(EXTRA_TARGET_END_MS, targetEndEpochMillis)
                    }
                    startSafely(appContext, intent)
                }

                override fun onTimerPaused(remainingMillis: Long) {
                    val intent = Intent(appContext, CountdownForegroundService::class.java).apply {
                        action = ACTION_SHOW_PAUSED
                        putExtra(EXTRA_PAUSED_REMAINING_MS, remainingMillis)
                    }
                    startSafely(appContext, intent)
                }

                override fun onTimerStopped() {
                    runCatching {
                        appContext.stopService(Intent(appContext, CountdownForegroundService::class.java))
                    }
                }
            }
        }

        private fun startSafely(context: Context, intent: Intent) {
            runCatching {
                context.startForegroundService(intent)
            }
        }
    }

    private lateinit var notificationManager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        val app = applicationContext as BluetoothAutoOffApp
        notificationManager = app.container.notificationManager
        notificationManager.ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SHOW_PAUSED -> {
                val remaining = intent.getLongExtra(EXTRA_PAUSED_REMAINING_MS, 0L)
                val notification = notificationManager.buildCountdownNotification(
                    targetEndEpochMillis = null,
                    pausedRemainingMillis = remaining
                )
                promoteToForeground(notification)
            }

            else -> {
                val targetEnd = intent?.getLongExtra(EXTRA_TARGET_END_MS, System.currentTimeMillis())
                    ?: System.currentTimeMillis()
                val notification = notificationManager.buildCountdownNotification(
                    targetEndEpochMillis = targetEnd,
                    pausedRemainingMillis = null
                )
                promoteToForeground(notification)
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun promoteToForeground(notification: android.app.Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(
                this,
                NotificationManager.COUNTDOWN_NOTIFICATION_ID,
                notification,
                fgsType
            )
        }.onFailure {
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
