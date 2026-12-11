package com.bluetoothautooff.app.scheduler

import com.bluetoothautooff.app.domain.model.BluetoothSchedule
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure date/time calculator for one-shot and recurring clock schedules.
 */
object ScheduleTimeCalculator {

    fun computeNextTriggerMillis(
        schedule: BluetoothSchedule,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (!schedule.enabled) return null
        val hour = schedule.hour.coerceIn(0, 23)
        val minute = schedule.minute.coerceIn(0, 59)

        val nowZoned = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
        val repeatDays = schedule.repeatDaysIso.toSet()

        if (repeatDays.isEmpty()) {
            var candidate = nowZoned
                .withHour(hour)
                .withMinute(minute)
                .withSecond(0)
                .withNano(0)
            if (candidate.toInstant().toEpochMilli() <= nowMillis) {
                candidate = candidate.plusDays(1)
            }
            return candidate.toInstant().toEpochMilli()
        }

        for (daysAhead in 0L..7L) {
            val candidate = nowZoned
                .plusDays(daysAhead)
                .withHour(hour)
                .withMinute(minute)
                .withSecond(0)
                .withNano(0)
            if (candidate.dayOfWeek.value in repeatDays &&
                candidate.toInstant().toEpochMilli() > nowMillis
            ) {
                return candidate.toInstant().toEpochMilli()
            }
        }
        return null
    }
}
