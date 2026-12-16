package com.clover.app.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

object IcsParser {

    private val basicDateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val basicDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val timeOutFmt = DateTimeFormatter.ofPattern("HH:mm")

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
        val result = mutableListOf<CalendarEvent>()
        var inEvent = false
        var summary: String? = null
        var description = ""
        var startDate: LocalDate? = null
        var eventTime: String? = null
        var rrule: String? = null

        for (line in unfolded) {
            when {
                line.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    inEvent = true
                    summary = null
                    description = ""
                    startDate = null
                    eventTime = null
                    rrule = null
                }
                line.equals("END:VEVENT", ignoreCase = true) -> {
                    if (inEvent && !summary.isNullOrBlank() && startDate != null) {
                        val dates = expandOccurrences(startDate!!, rrule, referenceDate)
                        dates.forEach { occDate ->
                            result.add(
                                CalendarEvent(
                                    id = UUID.randomUUID().toString(),
                                    coupleCode = coupleCode,
                                    title = unescapeText(summary!!),
                                    eventDate = occDate.toString(),
                                    eventTime = eventTime,
                                    notes = unescapeText(description),
                                    ownerTag = OwnerTag.BOTH
                                )
                            )
                        }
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
                            keyUpper == "SUMMARY" || keyUpper.startsWith("SUMMARY;") -> summary = valuePart
                            keyUpper == "DESCRIPTION" || keyUpper.startsWith("DESCRIPTION;") -> description = valuePart
                            keyUpper == "RRULE" || keyUpper.startsWith("RRULE;") -> rrule = valuePart
                            keyUpper == "DTSTART" || keyUpper.startsWith("DTSTART;") -> {
                                val tzid = extractTzid(rawKey)
                                val (d, t) = parseDtStart(valuePart, tzid, targetZone)
                                startDate = d
                                eventTime = t
                            }
                        }
                    }
                }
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

    private fun parseDtStart(
        raw: String,
        tzid: String?,
        targetZone: ZoneId
    ): Pair<LocalDate?, String?> {
        val trimmed = raw.trim()
        val isUtc = trimmed.endsWith("Z", ignoreCase = true)
        val clean = if (isUtc) trimmed.dropLast(1) else trimmed

        return if (clean.length >= 15 && clean[8] == 'T') {
            val localDt = runCatching { LocalDateTime.parse(clean.substring(0, 15), basicDateTimeFmt) }.getOrNull()
                ?: return null to null
            val converted = when {
                isUtc -> localDt.atZone(ZoneOffset.UTC).withZoneSameInstant(targetZone).toLocalDateTime()
                !tzid.isNullOrBlank() -> {
                    val srcZone = runCatching { ZoneId.of(tzid) }.getOrDefault(targetZone)
                    localDt.atZone(srcZone).withZoneSameInstant(targetZone).toLocalDateTime()
                }
                else -> localDt
            }
            converted.toLocalDate() to converted.toLocalTime().format(timeOutFmt)
        } else if (clean.length >= 8) {
            val d = runCatching { LocalDate.parse(clean.substring(0, 8), basicDateFmt) }.getOrNull()
            d to null
        } else {
            null to null
        }
    }

    private fun expandOccurrences(
        start: LocalDate,
        rrule: String?,
        referenceDate: LocalDate
    ): List<LocalDate> {
        if (rrule.isNullOrBlank()) return listOf(start)

        val parts = rrule.split(";").mapNotNull { token ->
            val eq = token.indexOf('=')
            if (eq > 0) token.substring(0, eq).uppercase() to token.substring(eq + 1).uppercase() else null
        }.toMap()

        val freq = parts["FREQ"] ?: return listOf(start)
        val interval = parts["INTERVAL"]?.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
        val maxCount = parts["COUNT"]?.toIntOrNull()?.coerceIn(1, 52)
        val untilDate = parts["UNTIL"]?.take(8)?.let { runCatching { LocalDate.parse(it, basicDateFmt) }.getOrNull() }
        val horizon = referenceDate.plusYears(1)
        val effectiveEnd = if (untilDate != null && untilDate.isBefore(horizon)) untilDate else horizon

        val out = mutableListOf<LocalDate>()
        var current = start
        var generated = 0
        var safety = 0

        while (!current.isAfter(effectiveEnd) && safety < 500) {
            safety++
            generated++
            if (!current.isBefore(referenceDate) || current == start) {
                out.add(current)
                if (out.size >= 52) break
            }
            if (maxCount != null && generated >= maxCount) break
            current = when (freq) {
                "DAILY" -> current.plusDays(interval)
                "WEEKLY" -> current.plusWeeks(interval)
                "MONTHLY" -> current.plusMonths(interval)
                "YEARLY" -> current.plusYears(interval)
                else -> break
            }
        }
        return out.ifEmpty { listOf(start) }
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
