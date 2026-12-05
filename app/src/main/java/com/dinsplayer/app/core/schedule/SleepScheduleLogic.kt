package com.dinsplayer.app.core.schedule

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.util.Locale

internal val SLEEP_PRESET_MINUTES = listOf(15, 30, 45, 60, 90, 120)

internal enum class SleepOffAction(val key: String) {
    STOP_PLAYBACK("stop_playback"),
    CLOSE_APP("close_app");

    companion object {
        fun fromKey(raw: String?): SleepOffAction =
            entries.firstOrNull { it.key == raw } ?: CLOSE_APP
    }
}

internal enum class ScheduleMode(val key: String) {
    DAILY("daily"),
    WEEKDAYS("weekdays"),
    SPECIFIC_DATE("specific_date");

    companion object {
        fun fromKey(raw: String?): ScheduleMode =
            entries.firstOrNull { it.key == raw } ?: DAILY
    }
}

internal enum class ScheduleType(val key: String) {
    POWER_ON("on"),
    POWER_OFF("off"),
}

internal data class PowerScheduleConfig(
    val enabled: Boolean = false,
    val mode: ScheduleMode = ScheduleMode.DAILY,
    val hour: Int = 22,
    val minute: Int = 0,
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7),
    val year: Int = 0,
    val month: Int = 0,
    val dayOfMonth: Int = 0,
) {
    fun serialize(): String {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val daysCsv = daysOfWeek.filter { it in 1..7 }.sorted().joinToString(",")
        return "$enabled|${mode.key}|$safeHour|$safeMinute|$daysCsv|$year|$month|$dayOfMonth"
    }

    companion object {
        fun deserialize(
            raw: String?,
            defaultHour: Int = 22,
            defaultMinute: Int = 0,
        ): PowerScheduleConfig {
            if (raw.isNullOrBlank()) {
                return PowerScheduleConfig(hour = defaultHour, minute = defaultMinute)
            }
            val parts = raw.split("|")
            if (parts.size < 8) {
                return PowerScheduleConfig(hour = defaultHour, minute = defaultMinute)
            }
            val enabled = parts[0].toBooleanStrictOrNull() ?: false
            val mode = ScheduleMode.fromKey(parts[1])
            val hour = (parts[2].toIntOrNull() ?: defaultHour).coerceIn(0, 23)
            val minute = (parts[3].toIntOrNull() ?: defaultMinute).coerceIn(0, 59)
            val days = parts[4]
                .split(",")
                .mapNotNull { it.trim().toIntOrNull() }
                .filter { it in 1..7 }
                .toSet()
            val year = parts[5].toIntOrNull() ?: 0
            val month = parts[6].toIntOrNull() ?: 0
            val dayOfMonth = parts[7].toIntOrNull() ?: 0
            return PowerScheduleConfig(
                enabled = enabled,
                mode = mode,
                hour = hour,
                minute = minute,
                daysOfWeek = days,
                year = year,
                month = month,
                dayOfMonth = dayOfMonth,
            )
        }
    }
}

internal fun sanitizeCustomSleepMinutes(hours: Int, minutes: Int): Int {
    val safeHours = hours.coerceIn(0, 12)
    val safeMinutes = minutes.coerceIn(0, 59)
    val total = safeHours * 60 + safeMinutes
    return if (total <= 0) 0 else total
}

internal fun clampDayOfMonth(year: Int, month: Int, day: Int): Int {
    val safeYear = year.coerceIn(2024, 2100)
    val safeMonth = month.coerceIn(1, 12)
    val maxDay = YearMonth.of(safeYear, safeMonth).lengthOfMonth()
    return day.coerceIn(1, maxDay)
}

internal fun computeNextTriggerMillis(
    config: PowerScheduleConfig,
    now: ZonedDateTime,
): Long? {
    if (!config.enabled) return null
    val safeHour = config.hour.coerceIn(0, 23)
    val safeMinute = config.minute.coerceIn(0, 59)

    return when (config.mode) {
        ScheduleMode.DAILY -> {
            var candidate = now.toLocalDate().atTime(safeHour, safeMinute).atZone(now.zone)
            if (!candidate.isAfter(now)) {
                candidate = now.toLocalDate().plusDays(1).atTime(safeHour, safeMinute).atZone(now.zone)
            }
            candidate.toInstant().toEpochMilli()
        }
        ScheduleMode.WEEKDAYS -> {
            val validDays = config.daysOfWeek.filter { it in 1..7 }.toSet()
            if (validDays.isEmpty()) return null
            for (offset in 0L..7L) {
                val date = now.toLocalDate().plusDays(offset)
                if (date.dayOfWeek.value in validDays) {
                    val candidate = date.atTime(safeHour, safeMinute).atZone(now.zone)
                    if (candidate.isAfter(now)) {
                        return candidate.toInstant().toEpochMilli()
                    }
                }
            }
            null
        }
        ScheduleMode.SPECIFIC_DATE -> {
            if (config.year <= 0 || config.month !in 1..12 || config.dayOfMonth !in 1..31) {
                return null
            }
            val date = runCatching {
                LocalDate.of(config.year, config.month, config.dayOfMonth)
            }.getOrNull() ?: return null
            val candidate = date.atTime(safeHour, safeMinute).atZone(now.zone)
            if (candidate.isAfter(now)) candidate.toInstant().toEpochMilli() else null
        }
    }
}

internal fun formatRemainingMillis(remainingMs: Long): String {
    val totalSec = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
    val clampedSec = if (remainingMs <= 0L) 0L else totalSec
    val hours = clampedSec / 3600L
    val minutes = (clampedSec % 3600L) / 60L
    val seconds = clampedSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

internal fun formatTimeHm(hour: Int, minute: Int): String =
    String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

internal fun formatDateDmy(year: Int, month: Int, dayOfMonth: Int): String =
    String.format(Locale.US, "%02d/%02d/%04d", dayOfMonth.coerceIn(1, 31), month.coerceIn(1, 12), year)
