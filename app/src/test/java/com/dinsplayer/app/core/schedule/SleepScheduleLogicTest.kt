package com.dinsplayer.app.core.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SleepScheduleLogicTest {

    private val zone = ZoneId.of("Asia/Jakarta")

    @Test
    fun customSleepMinutesClampsBoundsAndRejectsZero() {
        assertEquals(0, sanitizeCustomSleepMinutes(0, 0))
        assertEquals(0, sanitizeCustomSleepMinutes(-2, -10))
        assertEquals(45, sanitizeCustomSleepMinutes(0, 45))
        assertEquals(135, sanitizeCustomSleepMinutes(2, 15))
        assertEquals(12 * 60 + 59, sanitizeCustomSleepMinutes(99, 99))
    }

    @Test
    fun configSerializeRoundTripsAndHandlesMalformedInput() {
        val original = PowerScheduleConfig(
            enabled = true,
            mode = ScheduleMode.WEEKDAYS,
            hour = 21,
            minute = 45,
            daysOfWeek = setOf(1, 3, 5, 7),
            year = 2026,
            month = 12,
            dayOfMonth = 25,
        )
        val restored = PowerScheduleConfig.deserialize(original.serialize())
        assertEquals(original, restored)

        val fallback = PowerScheduleConfig.deserialize("broken|raw", defaultHour = 7, defaultMinute = 30)
        assertEquals(false, fallback.enabled)
        assertEquals(7, fallback.hour)
        assertEquals(30, fallback.minute)
    }

    @Test
    fun dailySchedulePicksTodayIfFutureOrTomorrowIfPassed() {
        val now = ZonedDateTime.of(2026, 12, 1, 20, 0, 0, 0, zone)

        val laterToday = PowerScheduleConfig(enabled = true, mode = ScheduleMode.DAILY, hour = 22, minute = 30)
        assertEquals(
            ZonedDateTime.of(2026, 12, 1, 22, 30, 0, 0, zone).toInstant().toEpochMilli(),
            computeNextTriggerMillis(laterToday, now),
        )

        val alreadyPassed = PowerScheduleConfig(enabled = true, mode = ScheduleMode.DAILY, hour = 19, minute = 15)
        assertEquals(
            ZonedDateTime.of(2026, 12, 2, 19, 15, 0, 0, zone).toInstant().toEpochMilli(),
            computeNextTriggerMillis(alreadyPassed, now),
        )

        val disabled = laterToday.copy(enabled = false)
        assertNull(computeNextTriggerMillis(disabled, now))
    }

    @Test
    fun weekdayScheduleFindsNextMatchingDayAndRejectsEmptyDays() {
        // 2026-12-01 is Tuesday (dayOfWeek = 2)
        val tuesdayNight = ZonedDateTime.of(2026, 12, 1, 22, 0, 0, 0, zone)

        val emptyDays = PowerScheduleConfig(
            enabled = true,
            mode = ScheduleMode.WEEKDAYS,
            hour = 7,
            minute = 0,
            daysOfWeek = emptySet(),
        )
        assertNull(computeNextTriggerMillis(emptyDays, tuesdayNight))

        val monAndFri = PowerScheduleConfig(
            enabled = true,
            mode = ScheduleMode.WEEKDAYS,
            hour = 8,
            minute = 30,
            daysOfWeek = setOf(1, 5), // Monday & Friday
        )
        // Next matching from Tuesday Dec 1 is Friday Dec 4
        assertEquals(
            ZonedDateTime.of(2026, 12, 4, 8, 30, 0, 0, zone).toInstant().toEpochMilli(),
            computeNextTriggerMillis(monAndFri, tuesdayNight),
        )

        val tuesdaySameDay = PowerScheduleConfig(
            enabled = true,
            mode = ScheduleMode.WEEKDAYS,
            hour = 23,
            minute = 0,
            daysOfWeek = setOf(2),
        )
        assertEquals(
            ZonedDateTime.of(2026, 12, 1, 23, 0, 0, 0, zone).toInstant().toEpochMilli(),
            computeNextTriggerMillis(tuesdaySameDay, tuesdayNight),
        )
    }

    @Test
    fun specificDateRejectsPastAndInvalidCalendarDates() {
        val now = ZonedDateTime.of(2026, 12, 1, 19, 30, 0, 0, zone)

        val validFuture = PowerScheduleConfig(
            enabled = true,
            mode = ScheduleMode.SPECIFIC_DATE,
            hour = 9,
            minute = 0,
            year = 2026,
            month = 12,
            dayOfMonth = 25,
        )
        assertEquals(
            ZonedDateTime.of(2026, 12, 25, 9, 0, 0, 0, zone).toInstant().toEpochMilli(),
            computeNextTriggerMillis(validFuture, now),
        )

        val pastDate = validFuture.copy(dayOfMonth = 1, hour = 18)
        assertNull(computeNextTriggerMillis(pastDate, now))

        val invalidFeb30 = validFuture.copy(year = 2027, month = 2, dayOfMonth = 30)
        assertNull(computeNextTriggerMillis(invalidFeb30, now))
    }

    @Test
    fun clampDayOfMonthHandlesLeapYears() {
        assertEquals(29, clampDayOfMonth(2024, 2, 31))
        assertEquals(28, clampDayOfMonth(2026, 2, 31))
        assertEquals(30, clampDayOfMonth(2026, 4, 31))
        assertEquals(15, clampDayOfMonth(2026, 12, 15))
    }

    @Test
    fun remainingFormatterShowsMinutesAndHours() {
        assertEquals("00:00", formatRemainingMillis(0L))
        assertEquals("00:00", formatRemainingMillis(-5000L))
        assertEquals("05:00", formatRemainingMillis(5 * 60_000L))
        assertEquals("1:05:30", formatRemainingMillis((3600 + 5 * 60 + 30) * 1000L))
    }

    @Test
    fun dailyScheduleAcrossDstSpringForwardPreservesWallTimeNextDay() {
        val ny = ZoneId.of("America/New_York")
        // 2026-03-08 02:00 jumps to 03:00 EDT; a 02:30 daily schedule adjusts to 03:30 on gap day,
        // and once passed must schedule 02:30 the following day rather than shifting permanently to 03:30.
        val springDayAfterGap = ZonedDateTime.of(2026, 3, 8, 4, 0, 0, 0, ny)
        val config = PowerScheduleConfig(enabled = true, mode = ScheduleMode.DAILY, hour = 2, minute = 30)
        assertEquals(
            ZonedDateTime.of(2026, 3, 9, 2, 30, 0, 0, ny).toInstant().toEpochMilli(),
            computeNextTriggerMillis(config, springDayAfterGap),
        )
    }
}
