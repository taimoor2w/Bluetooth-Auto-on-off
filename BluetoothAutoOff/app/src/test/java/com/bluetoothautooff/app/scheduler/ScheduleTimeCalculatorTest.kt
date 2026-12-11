package com.bluetoothautooff.app.scheduler

import com.bluetoothautooff.app.domain.model.BluetoothSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleTimeCalculatorTest {

    private val utc = ZoneId.of("UTC")

    @Test
    fun `disabled schedule returns null`() {
        val now = ZonedDateTime.of(2026, 5, 10, 14, 0, 0, 0, utc).toInstant().toEpochMilli()
        val schedule = BluetoothSchedule(
            id = "s1",
            label = "Disabled",
            hour = 22,
            minute = 0,
            enabled = false
        )
        assertNull(ScheduleTimeCalculator.computeNextTriggerMillis(schedule, now, utc))
    }

    @Test
    fun `one-shot future time today schedules same day`() {
        val now = ZonedDateTime.of(2026, 5, 10, 14, 0, 0, 0, utc).toInstant().toEpochMilli()
        val schedule = BluetoothSchedule(
            id = "s2",
            label = "Tonight",
            hour = 22,
            minute = 30,
            enabled = true
        )
        val expected = ZonedDateTime.of(2026, 5, 10, 22, 30, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(expected, ScheduleTimeCalculator.computeNextTriggerMillis(schedule, now, utc))
    }

    @Test
    fun `one-shot past time today advances to tomorrow`() {
        val now = ZonedDateTime.of(2026, 5, 10, 23, 0, 0, 0, utc).toInstant().toEpochMilli()
        val schedule = BluetoothSchedule(
            id = "s3",
            label = "Night",
            hour = 22,
            minute = 30,
            enabled = true
        )
        val expected = ZonedDateTime.of(2026, 5, 11, 22, 30, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(expected, ScheduleTimeCalculator.computeNextTriggerMillis(schedule, now, utc))
    }

    @Test
    fun `recurring weekday schedule skips weekend to monday`() {
        // 2026-05-09 is Saturday
        val saturdayAfternoon = ZonedDateTime.of(2026, 5, 9, 15, 0, 0, 0, utc).toInstant().toEpochMilli()
        val weekdays = listOf(
            DayOfWeek.MONDAY.value,
            DayOfWeek.TUESDAY.value,
            DayOfWeek.WEDNESDAY.value,
            DayOfWeek.THURSDAY.value,
            DayOfWeek.FRIDAY.value
        )
        val schedule = BluetoothSchedule(
            id = "s4",
            label = "Weekdays",
            hour = 9,
            minute = 15,
            repeatDaysIso = weekdays,
            enabled = true
        )
        val expectedMonday = ZonedDateTime.of(2026, 5, 11, 9, 15, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(expectedMonday, ScheduleTimeCalculator.computeNextTriggerMillis(schedule, saturdayAfternoon, utc))
    }
}
