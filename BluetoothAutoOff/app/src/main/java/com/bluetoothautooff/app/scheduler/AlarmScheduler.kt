package com.bluetoothautooff.app.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.bluetoothautooff.app.receiver.TimerExpirationReceiver

data class AlarmScheduleResult(
    val exactScheduled: Boolean,
    val triggerAtMillis: Long
)

interface AlarmScheduler {
    fun canScheduleExactAlarms(): Boolean
    fun scheduleTimerAlarm(triggerAtMillis: Long): AlarmScheduleResult
    fun cancelTimerAlarm()
    fun scheduleTaskAlarm(scheduleId: String, triggerAtMillis: Long): AlarmScheduleResult
    fun cancelTaskAlarm(scheduleId: String)
}

/**
 * Schedules and cancels Doze-resilient alarms via Android AlarmManager.
 */
class AndroidAlarmScheduler(private val context: Context) : AlarmScheduler {

    companion object {
        const val ACTION_TIMER_EXPIRED = "com.bluetoothautooff.app.ACTION_TIMER_EXPIRED"
        const val ACTION_SCHEDULE_EXPIRED = "com.bluetoothautooff.app.ACTION_SCHEDULE_EXPIRED"
        const val EXTRA_SCHEDULE_ID = "extra_schedule_id"
        private const val TIMER_REQUEST_CODE = 1001
    }

    private val alarmManager: AlarmManager =
        context.getSystemService(AlarmManager::class.java)

    override fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override fun scheduleTimerAlarm(triggerAtMillis: Long): AlarmScheduleResult {
        val pendingIntent = buildTimerPendingIntent(PendingIntent.FLAG_UPDATE_CURRENT)
            ?: return AlarmScheduleResult(exactScheduled = false, triggerAtMillis = triggerAtMillis)
        return scheduleRtcWakeup(triggerAtMillis, pendingIntent)
    }

    override fun cancelTimerAlarm() {
        val pendingIntent = buildTimerPendingIntent(PendingIntent.FLAG_NO_CREATE) ?: return
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    override fun scheduleTaskAlarm(scheduleId: String, triggerAtMillis: Long): AlarmScheduleResult {
        val pendingIntent = buildSchedulePendingIntent(scheduleId, PendingIntent.FLAG_UPDATE_CURRENT)
            ?: return AlarmScheduleResult(exactScheduled = false, triggerAtMillis = triggerAtMillis)
        return scheduleRtcWakeup(triggerAtMillis, pendingIntent)
    }

    override fun cancelTaskAlarm(scheduleId: String) {
        val pendingIntent = buildSchedulePendingIntent(scheduleId, PendingIntent.FLAG_NO_CREATE) ?: return
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun scheduleRtcWakeup(
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ): AlarmScheduleResult {
        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 500L)
        if (canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    safeTrigger,
                    pendingIntent
                )
                return AlarmScheduleResult(exactScheduled = true, triggerAtMillis = safeTrigger)
            } catch (_: SecurityException) {
                // Fall back to inexact Doze-aware wakeup if permission was revoked concurrently
            }
        }
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            safeTrigger,
            pendingIntent
        )
        return AlarmScheduleResult(exactScheduled = false, triggerAtMillis = safeTrigger)
    }

    private fun buildTimerPendingIntent(baseFlags: Int): PendingIntent? {
        val intent = Intent(context, TimerExpirationReceiver::class.java).apply {
            action = ACTION_TIMER_EXPIRED
        }
        return PendingIntent.getBroadcast(
            context,
            TIMER_REQUEST_CODE,
            intent,
            baseFlags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildSchedulePendingIntent(scheduleId: String, baseFlags: Int): PendingIntent? {
        val intent = Intent(context, TimerExpirationReceiver::class.java).apply {
            action = ACTION_SCHEDULE_EXPIRED
            data = Uri.parse("bluetoothautooff://schedule/$scheduleId")
            putExtra(EXTRA_SCHEDULE_ID, scheduleId)
        }
        val requestCode = 20_000 + (scheduleId.hashCode() and 0x0FFF_FFFF)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            baseFlags or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
