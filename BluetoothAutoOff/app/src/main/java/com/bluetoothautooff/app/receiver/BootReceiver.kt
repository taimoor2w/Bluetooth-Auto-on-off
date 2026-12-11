package com.bluetoothautooff.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import com.bluetoothautooff.app.BluetoothAutoOffApp
import com.bluetoothautooff.app.domain.model.TriggerSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Restores active timers and scheduled Bluetooth auto-off tasks after device reboot,
 * package upgrade, system time/timezone changes, or exact-alarm permission changes.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
        )
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val app = context.applicationContext as? BluetoothAutoOffApp ?: return
        val container = app.container

        val pendingResult = goAsync()
        val powerManager = context.getSystemService(PowerManager::class.java)
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "BluetoothAutoOff:BootRestoreWakeLock"
        )?.apply {
            setReferenceCounted(false)
            acquire(20_000L)
        }

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = container.settingsRepository.settingsFlow.first()
                val timerOutcome = container.timerManager.restoreAfterBootOrTimeChange()
                if (timerOutcome != null) {
                    container.notificationManager.notifyExecutionOutcome(
                        outcome = timerOutcome,
                        triggerSource = TriggerSource.BOOT_RECOVERY,
                        scheduleLabel = null,
                        settings = settings
                    )
                }

                val scheduleRestores = container.scheduleManager.restoreSchedulesAfterBootOrTimeChange()
                for ((schedule, outcome) in scheduleRestores) {
                    if (outcome != null) {
                        container.notificationManager.notifyExecutionOutcome(
                            outcome = outcome,
                            triggerSource = TriggerSource.BOOT_RECOVERY,
                            scheduleLabel = schedule.label,
                            settings = settings
                        )
                    }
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
