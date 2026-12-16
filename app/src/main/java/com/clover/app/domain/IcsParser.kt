package com.clover.app.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

object IcsParser {

    private val basicDateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val basicDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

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

    fun importEvents(icsContent: String, coupleCode: String): List<CalendarEvent> {
        val unfolded = unfoldLines(icsContent)
        val result = mutableListOf<CalendarEvent>()
        var inEvent = false
        var summary: String? = null
        var description = ""
        var eventDate: String? = null
        var eventTime: String? = null

        for (line in unfolded) {
            when {
                line.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    inEvent = true
                    summary = null
                    description = ""
                    eventDate = null
                    eventTime = null
                }
                line.equals("END:VEVENT", ignoreCase = true) -> {
                    if (inEvent && !summary.isNullOrBlank() && eventDate != null) {
                        result.add(
                            CalendarEvent(
                                id = UUID.randomUUID().toString(),
                                coupleCode = coupleCode,
                                title = unescapeText(summary!!),
                                eventDate = eventDate!!,
                                eventTime = eventTime,
                                notes = unescapeText(description),
                                ownerTag = OwnerTag.BOTH
                            )
                        )
                    }
                    inEvent = false
                }
                inEvent -> {
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val keyPart = line.substring(0, colon).uppercase()
                        val valuePart = line.substring(colon + 1).trim()
                        when {
                            keyPart == "SUMMARY" || keyPart.startsWith("SUMMARY;") -> summary = valuePart
                            keyPart == "DESCRIPTION" || keyPart.startsWith("DESCRIPTION;") -> description = valuePart
                            keyPart == "DTSTART" || keyPart.startsWith("DTSTART;") -> {
                                val (d, t) = parseDtStart(valuePart)
                                eventDate = d
                                eventTime = t
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    private fun parseDtStart(raw: String): Pair<String?, String?> {
        val clean = raw.removeSuffix("Z").trim()
        return if (clean.length >= 15 && clean[8] == 'T') {
            val dt = runCatching { LocalDateTime.parse(clean.substring(0, 15), basicDateTimeFmt) }.getOrNull()
            if (dt != null) {
                dt.toLocalDate().toString() to dt.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
            } else null to null
        } else if (clean.length >= 8) {
            val d = runCatching { LocalDate.parse(clean.substring(0, 8), basicDateFmt) }.getOrNull()
            d?.toString() to null
        } else {
            null to null
        }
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
