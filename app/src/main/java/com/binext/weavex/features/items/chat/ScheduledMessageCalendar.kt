package com.binext.weavex.features.items.chat

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 独立日历计算，便于测试闰年、大小月、时区和同日去重。 */
internal object ScheduledMessageCalendar {
    fun next(
        after: Long,
        hour: Int,
        minute: Int,
        period: String,
        weekdays: Set<Int>,
        monthDays: Set<Int>,
        lastDay: Boolean,
        dates: Set<String>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        if (hour !in 0..23 || minute !in 0..59) return -1
        val time = LocalTime.of(hour, minute)
        val today = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        fun at(date: LocalDate) = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        if (period == "DATES") {
            return dates.mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
                .distinct().sorted().asSequence().map(::at).firstOrNull { it > after } ?: -1
        }
        if (period == "WEEKLY" && weekdays.none { it in 1..7 }) return -1
        if (period == "MONTHLY" && !lastDay && monthDays.none { it in 1..31 }) return -1
        for (offset in 0L..370L) {
            val date = today.plusDays(offset)
            val matches = when (period) {
                "DAILY" -> true
                "WEEKLY" -> date.dayOfWeek.value in weekdays
                "MONTHLY" -> date.dayOfMonth in monthDays || (lastDay && date.dayOfMonth == date.lengthOfMonth())
                else -> false
            }
            if (matches && at(date) > after) return at(date)
        }
        return -1
    }
}
