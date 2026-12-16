package com.clover.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

object CalendarEngine {

    /**
     * Builds a Sunday-first calendar grid for [yearMonth] with leading/trailing nulls to pad full weeks.
     */
    fun buildMonthGrid(yearMonth: YearMonth): List<LocalDate?> {
        val firstDay = yearMonth.atDay(1)
        val leadingBlanks = when (firstDay.dayOfWeek) {
            DayOfWeek.SUNDAY -> 0
            DayOfWeek.MONDAY -> 1
            DayOfWeek.TUESDAY -> 2
            DayOfWeek.WEDNESDAY -> 3
            DayOfWeek.THURSDAY -> 4
            DayOfWeek.FRIDAY -> 5
            DayOfWeek.SATURDAY -> 6
        }
        val daysInMonth = yearMonth.lengthOfMonth()
        val cells = ArrayList<LocalDate?>(leadingBlanks + daysInMonth + 6)
        repeat(leadingBlanks) { cells.add(null) }
        for (day in 1..daysInMonth) {
            cells.add(yearMonth.atDay(day))
        }
        while (cells.size % 7 != 0) {
            cells.add(null)
        }
        return cells
    }

    fun eventsForDate(events: List<CalendarEvent>, date: LocalDate): List<CalendarEvent> {
        val iso = date.toString()
        return events
            .filter { !it.deleted && it.eventDate == iso }
            .sortedWith(compareBy<CalendarEvent>({ it.eventTime != null }, { it.eventTime ?: "" }, { it.title }))
    }

    fun eventsByDateForMonth(
        events: List<CalendarEvent>,
        yearMonth: YearMonth
    ): Map<LocalDate, List<CalendarEvent>> {
        val prefix = yearMonth.toString() // yyyy-MM
        return events
            .filter { !it.deleted && it.eventDate.startsWith(prefix) }
            .mapNotNull { evt ->
                runCatching { LocalDate.parse(evt.eventDate) to evt }.getOrNull()
            }
            .groupBy({ it.first }, { it.second })
    }
}
