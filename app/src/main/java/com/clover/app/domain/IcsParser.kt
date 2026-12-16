package com.clover.app.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.UUID

object IcsParser {

    private val basicDateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val basicDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val timeOutFmt = DateTimeFormatter.ofPattern("HH:mm")

    private data class ParsedDateTime(
        val sourceDate: LocalDate,
        val sourceTime: LocalTime?,
        val sourceZone: ZoneId?,
        val targetDate: LocalDate,
        val targetTime: String?
    ) {
        fun dateInZone(zone: ZoneId): LocalDate {
            val t = sourceTime ?: return sourceDate
            val src = sourceZone ?: return sourceDate
            return LocalDateTime.of(sourceDate, t).atZone(src).withZoneSameInstant(zone).toLocalDate()
        }
    }

    private data class RawVEvent(
        val uid: String?,
        val summary: String,
        val description: String,
        val start: ParsedDateTime,
        val rrule: String?,
        val exdates: List<ParsedDateTime>,
        val recurrenceId: ParsedDateTime?
    )

    fun exportEvents(events: List<CalendarEvent>, calendarName: String = "Clover Shared Calendar"): String {
        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCALENDAR")
        sb.appendLine("VERSION:2.0")
        sb.appendLine("PRODID:-//Clover//Couples Calendar 1.0//EN")
        sb.appendLine("X-WR-CALNAME:${escapeText(calendarName)}")

        events.filter { !it.deleted }.forEach { evt ->
            val date = runCatching { LocalDate.parse(evt.eventDate) }.getOrNull() ?: return@forEach
            sb.appendLine("BEGIN:VEVENT")
            sb.appendLine("UID:${evt.id}@clover.app")
            val parsedTime = evt.eventTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
            if (parsedTime != null) {
                val startDt = LocalDateTime.of(date, parsedTime)
                val endDt = startDt.plusHours(1)
                sb.appendLine("DTSTART:${startDt.format(basicDateTimeFmt)}")
                sb.appendLine("DTEND:${endDt.format(basicDateTimeFmt)}")
            } else {
                sb.appendLine("DTSTART;VALUE=DATE:${date.format(basicDateFmt)}")
                sb.appendLine("DTEND;VALUE=DATE:${date.plusDays(1).format(basicDateFmt)}")
            }
            sb.appendLine("SUMMARY:${escapeText(evt.title)}")
            if (evt.notes.isNotBlank()) {
                sb.appendLine("DESCRIPTION:${escapeText(evt.notes)}")
            }
            sb.appendLine("END:VEVENT")
        }

        sb.appendLine("END:VCALENDAR")
        return sb.toString()
    }

    fun importEvents(
        icsContent: String,
        coupleCode: String,
        targetZone: ZoneId = ZoneId.systemDefault(),
        referenceDate: LocalDate = LocalDate.now()
    ): List<CalendarEvent> {
        val unfolded = unfoldLines(icsContent)
        val rawEvents = mutableListOf<RawVEvent>()

        var inEvent = false
        var uid: String? = null
        var summary: String? = null
        var description = ""
        var parsedStart: ParsedDateTime? = null
        var rrule: String? = null
        var exdates = mutableListOf<ParsedDateTime>()
        var recurrenceId: ParsedDateTime? = null

        for (line in unfolded) {
            when {
                line.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    inEvent = true
                    uid = null
                    summary = null
                    description = ""
                    parsedStart = null
                    rrule = null
                    exdates = mutableListOf()
                    recurrenceId = null
                }
                line.equals("END:VEVENT", ignoreCase = true) -> {
                    if (inEvent && !summary.isNullOrBlank() && parsedStart != null) {
                        rawEvents.add(
                            RawVEvent(
                                uid = uid,
                                summary = unescapeText(summary!!),
                                description = unescapeText(description),
                                start = parsedStart!!,
                                rrule = rrule,
                                exdates = exdates.toList(),
                                recurrenceId = recurrenceId
                            )
                        )
                    }
                    inEvent = false
                }
                inEvent -> {
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val rawKey = line.substring(0, colon)
                        val keyUpper = rawKey.uppercase()
                        val valuePart = line.substring(colon + 1).trim()
                        when {
                            keyUpper == "UID" || keyUpper.startsWith("UID;") -> uid = valuePart
                            keyUpper == "SUMMARY" || keyUpper.startsWith("SUMMARY;") -> summary = valuePart
                            keyUpper == "DESCRIPTION" || keyUpper.startsWith("DESCRIPTION;") -> description = valuePart
                            keyUpper == "RRULE" || keyUpper.startsWith("RRULE;") -> rrule = valuePart
                            keyUpper == "DTSTART" || keyUpper.startsWith("DTSTART;") -> {
                                val tzid = extractTzid(rawKey)
                                parsedStart = parseDateTime(valuePart, tzid, targetZone)
                            }
                            keyUpper == "RECURRENCE-ID" || keyUpper.startsWith("RECURRENCE-ID;") -> {
                                val tzid = extractTzid(rawKey)
                                recurrenceId = parseDateTime(valuePart, tzid, targetZone)
                            }
                            keyUpper == "EXDATE" || keyUpper.startsWith("EXDATE;") -> {
                                val tzid = extractTzid(rawKey)
                                valuePart.split(",").forEach { token ->
                                    parseDateTime(token.trim(), tzid, targetZone)?.let { exdates.add(it) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Track RECURRENCE-ID overrides per UID so master series skip moved instances
        val overridesByUid: Map<String, List<ParsedDateTime>> = rawEvents
            .filter { it.uid != null && it.recurrenceId != null }
            .groupBy { it.uid!! }
            .mapValues { (_, list) -> list.mapNotNull { it.recurrenceId } }

        val result = mutableListOf<CalendarEvent>()
        for (raw in rawEvents) {
            val seriesZone = raw.start.sourceZone ?: targetZone
            val excludedDates = (raw.exdates + (raw.uid?.let { overridesByUid[it] }.orEmpty()))
                .map { it.dateInZone(seriesZone) }
                .toSet()
            val occurrences = if (raw.recurrenceId != null || raw.rrule.isNullOrBlank()) {
                listOf(raw.start.targetDate to raw.start.targetTime)
            } else {
                expandOccurrences(raw.start, raw.rrule, excludedDates, targetZone, referenceDate)
            }
            occurrences.forEach { (occDate, occTime) ->
                result.add(
                    CalendarEvent(
                        id = UUID.randomUUID().toString(),
                        coupleCode = coupleCode,
                        title = raw.summary,
                        eventDate = occDate.toString(),
                        eventTime = occTime,
                        notes = raw.description,
                        ownerTag = OwnerTag.BOTH
                    )
                )
            }
        }
        return result
    }

    private fun extractTzid(rawKey: String): String? {
        val parts = rawKey.split(";")
        for (part in parts) {
            val idx = part.indexOf('=')
            if (idx > 0 && part.substring(0, idx).equals("TZID", ignoreCase = true)) {
                return part.substring(idx + 1).trim().trim('"')
            }
        }
        return null
    }

    private fun parseDateTime(
        raw: String,
        tzid: String?,
        targetZone: ZoneId
    ): ParsedDateTime? {
        val trimmed = raw.trim()
        val isUtc = trimmed.endsWith("Z", ignoreCase = true)
        val clean = if (isUtc) trimmed.dropLast(1) else trimmed

        return if (clean.length >= 15 && clean[8] == 'T') {
            val localDt = runCatching { LocalDateTime.parse(clean.substring(0, 15), basicDateTimeFmt) }.getOrNull()
                ?: return null
            val sourceZone: ZoneId? = when {
                isUtc -> ZoneOffset.UTC
                !tzid.isNullOrBlank() -> runCatching { ZoneId.of(tzid) }.getOrDefault(targetZone)
                else -> null
            }
            val converted = if (sourceZone != null) {
                localDt.atZone(sourceZone).withZoneSameInstant(targetZone).toLocalDateTime()
            } else {
                localDt
            }
            ParsedDateTime(
                sourceDate = localDt.toLocalDate(),
                sourceTime = localDt.toLocalTime(),
                sourceZone = sourceZone,
                targetDate = converted.toLocalDate(),
                targetTime = converted.toLocalTime().format(timeOutFmt)
            )
        } else if (clean.length >= 8) {
            val d = runCatching { LocalDate.parse(clean.substring(0, 8), basicDateFmt) }.getOrNull()
                ?: return null
            ParsedDateTime(
                sourceDate = d,
                sourceTime = null,
                sourceZone = null,
                targetDate = d,
                targetTime = null
            )
        } else {
            null
        }
    }

    private fun convertOccurrence(
        sourceDate: LocalDate,
        start: ParsedDateTime,
        targetZone: ZoneId
    ): Pair<LocalDate, String?> {
        val t = start.sourceTime ?: return sourceDate to null
        val srcZone = start.sourceZone ?: return sourceDate to t.format(timeOutFmt)
        val converted = LocalDateTime.of(sourceDate, t).atZone(srcZone).withZoneSameInstant(targetZone).toLocalDateTime()
        return converted.toLocalDate() to converted.toLocalTime().format(timeOutFmt)
    }

    private fun occurrenceInstant(
        sourceDate: LocalDate,
        start: ParsedDateTime,
        targetZone: ZoneId
    ): Instant {
        val t = start.sourceTime ?: LocalTime.MIDNIGHT
        val z = start.sourceZone ?: targetZone
        return LocalDateTime.of(sourceDate, t).atZone(z).toInstant()
    }

    private fun parseUntil(rawUntil: String?): Pair<Instant?, LocalDate?> {
        if (rawUntil.isNullOrBlank()) return null to null
        val trimmed = rawUntil.trim()
        val isUtc = trimmed.endsWith("Z", ignoreCase = true)
        val clean = if (isUtc) trimmed.dropLast(1) else trimmed
        if (clean.length >= 15 && clean[8] == 'T') {
            val ldt = runCatching { LocalDateTime.parse(clean.substring(0, 15), basicDateTimeFmt) }.getOrNull()
            if (ldt != null) {
                val instant = if (isUtc) ldt.toInstant(ZoneOffset.UTC) else ldt.atZone(ZoneId.systemDefault()).toInstant()
                return instant to null
            }
        }
        val d = runCatching { LocalDate.parse(clean.take(8), basicDateFmt) }.getOrNull()
        return null to d
    }

    private fun parseByDay(raw: String?): Set<DayOfWeek> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(",").mapNotNull { token ->
            when (token.trim().takeLast(2)) {
                "MO" -> DayOfWeek.MONDAY
                "TU" -> DayOfWeek.TUESDAY
                "WE" -> DayOfWeek.WEDNESDAY
                "TH" -> DayOfWeek.THURSDAY
                "FR" -> DayOfWeek.FRIDAY
                "SA" -> DayOfWeek.SATURDAY
                "SU" -> DayOfWeek.SUNDAY
                else -> null
            }
        }.toSet()
    }

    private fun expandOccurrences(
        start: ParsedDateTime,
        rrule: String,
        excludedSourceDates: Set<LocalDate>,
        targetZone: ZoneId,
        referenceDate: LocalDate
    ): List<Pair<LocalDate, String?>> {
        val parts = rrule.split(";").mapNotNull { token ->
            val eq = token.indexOf('=')
            if (eq > 0) token.substring(0, eq).trim().uppercase() to token.substring(eq + 1).trim().uppercase() else null
        }.toMap()

        val freq = parts["FREQ"] ?: return listOf(start.targetDate to start.targetTime)
        val interval = parts["INTERVAL"]?.toLongOrNull()?.coerceIn(1L, 366L) ?: 1L
        val maxCount = parts["COUNT"]?.toIntOrNull()?.coerceAtLeast(1)
        val (untilInstant, untilDate) = parseUntil(parts["UNTIL"])
        val byDays = parseByDay(parts["BYDAY"])
        val horizonDate = referenceDate.plusYears(1)

        val out = mutableListOf<Pair<LocalDate, String?>>()
        var generated = 0
        val maxOutput = 52

        fun isPastUntil(candidate: LocalDate): Boolean {
            if (untilDate != null && candidate.isAfter(untilDate)) return true
            if (untilInstant != null && occurrenceInstant(candidate, start, targetZone).isAfter(untilInstant)) return true
            return candidate.isAfter(horizonDate)
        }

        fun maybeEmit(candidate: LocalDate): Boolean {
            if (isPastUntil(candidate)) return false
            generated++
            if (candidate !in excludedSourceDates) {
                val (tDate, tTime) = convertOccurrence(candidate, start, targetZone)
                if (!tDate.isBefore(referenceDate) || candidate == start.sourceDate) {
                    out.add(tDate to tTime)
                }
            }
            if (maxCount != null && generated >= maxCount) return false
            if (out.size >= maxOutput) return false
            return true
        }

        val anchor = start.sourceDate
        runCatching {
            when (freq) {
                "DAILY" -> {
                    val startStep = if (maxCount == null && anchor.isBefore(referenceDate)) {
                        val daysBetween = ChronoUnit.DAYS.between(anchor, referenceDate)
                        (daysBetween / interval).coerceAtLeast(0L)
                    } else 0L
                    var step = startStep
                    while (step - startStep < 2000L) {
                        val candidate = anchor.plusDays(step * interval)
                        if (!maybeEmit(candidate)) break
                        step++
                    }
                }
                "WEEKLY" -> {
                    val targetDays = byDays.ifEmpty { setOf(anchor.dayOfWeek) }
                    val wkst = parseByDay(parts["WKST"]).firstOrNull() ?: DayOfWeek.MONDAY
                    val anchorWeekStart = anchor.with(TemporalAdjusters.previousOrSame(wkst))
                    val startWeekStep = if (maxCount == null && anchor.isBefore(referenceDate)) {
                        val weeksBetween = ChronoUnit.WEEKS.between(anchorWeekStart, referenceDate)
                        (weeksBetween / interval).coerceAtLeast(0L)
                    } else 0L
                    var weekStep = startWeekStep
                    var stop = false
                    while (!stop && weekStep - startWeekStep < 1000L) {
                        val weekStart = anchorWeekStart.plusWeeks(weekStep * interval)
                        for (offset in 0L..6L) {
                            val candidate = weekStart.plusDays(offset)
                            if (candidate.dayOfWeek !in targetDays) continue
                            if (candidate.isBefore(anchor)) continue
                            if (!maybeEmit(candidate)) {
                                stop = true
                                break
                            }
                        }
                        weekStep++
                    }
                }
                "MONTHLY" -> {
                    val anchorYm = YearMonth.from(anchor)
                    val startStep = if (maxCount == null && anchor.isBefore(referenceDate)) {
                        val monthsBetween = ChronoUnit.MONTHS.between(anchorYm, YearMonth.from(referenceDate))
                        (monthsBetween / interval).coerceAtLeast(0L)
                    } else 0L
                    var step = startStep
                    while (step - startStep < 1000L) {
                        val ym = anchorYm.plusMonths(step * interval)
                        if (ym.atDay(1).isAfter(horizonDate)) break
                        if (anchor.dayOfMonth <= ym.lengthOfMonth()) {
                            val candidate = ym.atDay(anchor.dayOfMonth)
                            if (!maybeEmit(candidate)) break
                        }
                        step++
                    }
                }
                "YEARLY" -> {
                    val startStep = if (maxCount == null && anchor.isBefore(referenceDate)) {
                        val yearsBetween = ChronoUnit.YEARS.between(anchor, referenceDate)
                        (yearsBetween / interval).coerceAtLeast(0L)
                    } else 0L
                    var step = startStep
                    while (step - startStep < 200L) {
                        val targetYear = anchor.year + (step * interval).toInt()
                        val ym = YearMonth.of(targetYear, anchor.month)
                        if (ym.atDay(1).isAfter(horizonDate)) break
                        if (anchor.dayOfMonth <= ym.lengthOfMonth()) {
                            val candidate = ym.atDay(anchor.dayOfMonth)
                            if (!maybeEmit(candidate)) break
                        }
                        step++
                    }
                }
                else -> {
                    if (anchor !in excludedSourceDates) {
                        out.add(start.targetDate to start.targetTime)
                    }
                }
            }
        }
        if (out.isEmpty() && anchor !in excludedSourceDates) {
            out.add(start.targetDate to start.targetTime)
        }
        return out
    }

    private fun unfoldLines(content: String): List<String> {
        val rawLines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val out = mutableListOf<String>()
        for (line in rawLines) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.lastIndex] = out.last() + line.substring(1)
            } else {
                out.add(line)
            }
        }
        return out
    }

    private fun escapeText(text: String): String =
        text.replace("\\", "\\\\")
            .replace("\n", "\\n")
            .replace(",", "\\,")
            .replace(";", "\\;")

    private fun unescapeText(text: String): String =
        text.replace("\\n", "\n")
            .replace("\\N", "\n")
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
}
