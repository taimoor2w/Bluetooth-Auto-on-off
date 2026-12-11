package com.bluetoothautooff.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.bluetoothautooff.app.BluetoothAutoOffApp
import com.bluetoothautooff.app.domain.model.TriggerSource
import com.bluetoothautooff.app.scheduler.AndroidAlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Handles exact-alarm callbacks for countdown timers and scheduled tasks,
 * as well as notification action controls (Cancel / Pause / Resume).
 */
class TimerExpirationReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_CANCEL_TIMER = "com.bluetoothautooff.app.ACTION_CANCEL_TIMER"
        const val ACTION_PAUSE_TIMER = "com.bluetoothautooff.app.ACTION_PAUSE_TIMER"
        const val ACTION_RESUME_TIMER = "com.bluetoothautooff.app.ACTION_RESUME_TIMER"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? BluetoothAutoOffApp ?: return
        val container = app.container

        val pendingResult = goAsync()
        val powerManager = context.getSystemService(PowerManager::class.java)
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "BluetoothAutoOff:TimerExpirationWakeLock"
        )?.apply {
            setReferenceCounted(false)
            acquire(25_000L)
        }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    AndroidAlarmScheduler.ACTION_TIMER_EXPIRED -> {
                        val settings = container.settingsRepository.settingsFlow.first()
                        val outcome = container.timerManager.onTimerExpired(TriggerSource.TIMER)
                        container.notificationManager.notifyExecutionOutcome(
                            outcome = outcome,
                            triggerSource = TriggerSource.TIMER,
                            scheduleLabel = null,
                            settings = settings
                        )
                    }

                    AndroidAlarmScheduler.ACTION_SCHEDULE_EXPIRED -> {
                        val scheduleId = intent.getStringExtra(AndroidAlarmScheduler.EXTRA_SCHEDULE_ID)
                        if (!scheduleId.isNullOrBlank()) {
                            val settings = container.settingsRepository.settingsFlow.first()
                            val (schedule, outcome) = container.scheduleManager.onScheduleTriggered(scheduleId)
                            if (outcome != null) {
                                container.notificationManager.notifyExecutionOutcome(
                                    outcome = outcome,
                                    triggerSource = TriggerSource.SCHEDULE,
                                    scheduleLabel = schedule?.label,
                                    settings = settings
                                )
                            }
                        }
                    }

                    ACTION_CANCEL_TIMER -> container.timerManager.cancelTimer()
                    ACTION_PAUSE_TIMER -> container.timerManager.pauseTimer()
                    ACTION_RESUME_TIMER -> container.timerManager.resumeTimer()
                }
            } finally {
                if (wakeLock?.isHeld == true) {
                    runCatching { wakeLock.release() }
                }
                pendingResult.finish()
            }
        }
    }
}
