package com.bluetoothautooff.app.ui.util

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object Formatters {

    private val clockTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, h:mm a")
    private val logDateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm:ss")

    fun formatCountdown(millis: Long): String {
        val totalSeconds = ((millis + 999L) / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDurationLabel(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    fun formatClockTime(hour: Int, minute: Int): String {
        val localTime = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        return localTime.format(clockTimeFormatter)
    }

    fun formatEpochClockTime(epochMillis: Long): String {
        val instant = Instant.ofEpochMilli(epochMillis)
        return clockTimeFormatter.format(instant.atZone(ZoneId.systemDefault()))
    }

    fun formatEpochDateTime(epochMillis: Long): String {
        val instant = Instant.ofEpochMilli(epochMillis)
        return dateTimeFormatter.format(instant.atZone(ZoneId.systemDefault()))
    }

    fun formatLogTimestamp(epochMillis: Long): String {
        val instant = Instant.ofEpochMilli(epochMillis)
        return logDateTimeFormatter.format(instant.atZone(ZoneId.systemDefault()))
    }

    fun formatRepeatDays(daysIso: List<Int>): String {
        if (daysIso.isEmpty()) return "Once"
        val set = daysIso.toSet()
        if (set == setOf(1, 2, 3, 4, 5, 6, 7)) return "Every day"
        if (set == setOf(1, 2, 3, 4, 5)) return "Weekdays"
        if (set == setOf(6, 7)) return "Weekends"
        return daysIso.sorted().mapNotNull { value ->
            runCatching {
                DayOfWeek.of(value).getDisplayName(TextStyle.SHORT, Locale.getDefault())
            }.getOrNull()
        }.joinToString(", ")
    }
}
