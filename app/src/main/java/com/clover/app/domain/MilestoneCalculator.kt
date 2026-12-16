package com.clover.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class MilestoneStatus(
    val milestone: Milestone,
    val nextOccurrence: LocalDate,
    val daysUntil: Long,
    val upcomingAnniversaryYear: Int?,
    val countdownBadge: String,
    val summaryLabel: String
)

object MilestoneCalculator {

    fun compute(milestone: Milestone, today: LocalDate = LocalDate.now()): MilestoneStatus {
        val baseDate = runCatching { LocalDate.parse(milestone.targetDate) }.getOrElse { today }

        val nextOccurrence: LocalDate
        val anniversaryYear: Int?

        if (milestone.repeatYearly) {
            var candidate = safeWithYear(baseDate, today.year)
            if (candidate.isBefore(today)) {
                candidate = safeWithYear(baseDate, today.year + 1)
            }
            nextOccurrence = candidate
            val years = candidate.year - baseDate.year
            anniversaryYear = if (years > 0) years else null
        } else {
            nextOccurrence = baseDate
            anniversaryYear = null
        }

        val daysUntil = ChronoUnit.DAYS.between(today, nextOccurrence)
        val badge = when {
            daysUntil == 0L -> "Today!"
            daysUntil == 1L -> "Tomorrow"
            daysUntil > 1L -> "${daysUntil}d"
            daysUntil == -1L -> "Yesterday"
            else -> "${-daysUntil}d ago"
        }

        val summary = when {
            daysUntil == 0L && anniversaryYear != null -> "Happy ${ordinal(anniversaryYear)} ${milestone.title}!"
            daysUntil == 0L -> "${milestone.title} is today!"
            daysUntil == 1L -> "1 day until ${milestone.title}"
            daysUntil > 1L && anniversaryYear != null -> "$daysUntil days until your ${ordinal(anniversaryYear)} ${milestone.title}"
            daysUntil > 1L -> "$daysUntil days until ${milestone.title}"
            else -> "${-daysUntil} days since ${milestone.title}"
        }

        return MilestoneStatus(
            milestone = milestone,
            nextOccurrence = nextOccurrence,
            daysUntil = daysUntil,
            upcomingAnniversaryYear = anniversaryYear,
            countdownBadge = badge,
            summaryLabel = summary
        )
    }

    fun nextUpcoming(milestones: List<Milestone>, today: LocalDate = LocalDate.now()): MilestoneStatus? {
        return milestones
            .filter { !it.deleted }
            .map { compute(it, today) }
            .filter { it.daysUntil >= 0L }
            .minByOrNull { it.daysUntil }
    }

    fun sortedStatuses(milestones: List<Milestone>, today: LocalDate = LocalDate.now()): List<MilestoneStatus> {
        val computed = milestones.filter { !it.deleted }.map { compute(it, today) }
        val upcoming = computed.filter { it.daysUntil >= 0L }.sortedBy { it.daysUntil }
        val past = computed.filter { it.daysUntil < 0L }.sortedByDescending { it.daysUntil }
        return upcoming + past
    }

    private fun safeWithYear(date: LocalDate, year: Int): LocalDate {
        return if (date.monthValue == 2 && date.dayOfMonth == 29 && !LocalDate.of(year, 1, 1).isLeapYear) {
            LocalDate.of(year, 2, 28)
        } else {
            date.withYear(year)
        }
    }

    private fun ordinal(n: Int): String {
        val mod100 = n % 100
        if (mod100 in 11..13) return "${n}th"
        return when (n % 10) {
            1 -> "${n}st"
            2 -> "${n}nd"
            3 -> "${n}rd"
            else -> "${n}th"
        }
    }
}
