package com.clover.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CalendarAndIcsTest {

    @Test
    fun `month grid has leading blanks matching first day of week (Sunday start)`() {
        // Dec 2026 starts on Tuesday (index 2 when Sunday = 0)
        val grid = CalendarEngine.buildMonthGrid(YearMonth.of(2026, 12))
        assertEquals(null, grid[0])
        assertEquals(null, grid[1])
        assertEquals(LocalDate.of(2026, 12, 1), grid[2])
        assertEquals(LocalDate.of(2026, 12, 31), grid[32])
    }

    @Test
    fun `eventsForDate filters deleted events and sorts by time`() {
        val events = listOf(
            CalendarEvent("1", "C", "Dinner", "2026-12-20", "19:00", ownerTag = OwnerTag.BOTH),
            CalendarEvent("2", "C", "Coffee", "2026-12-20", "09:30", ownerTag = OwnerTag.PARTNER_A),
            CalendarEvent("3", "C", "All day", "2026-12-20", null, ownerTag = OwnerTag.PARTNER_B),
            CalendarEvent("4", "C", "Deleted", "2026-12-20", "12:00", deleted = true)
        )
        val dayEvents = CalendarEngine.eventsForDate(events, LocalDate.of(2026, 12, 20))
        assertEquals(listOf("All day", "Coffee", "Dinner"), dayEvents.map { it.title })
    }

    @Test
    fun `ics export and import round trips timed and all-day events`() {
        val original = listOf(
            CalendarEvent(
                id = "evt-1",
                coupleCode = "CLVR26",
                title = "Anniversary Dinner",
                eventDate = "2026-12-20",
                eventTime = "18:30",
                notes = "Dress nice, bring flowers",
                ownerTag = OwnerTag.BOTH,
                reminderMinutesBefore = 60
            ),
            CalendarEvent(
                id = "evt-2",
                coupleCode = "CLVR26",
                title = "Mountain Weekend",
                eventDate = "2026-12-26",
                eventTime = null,
                notes = "Cabin getaway",
                ownerTag = OwnerTag.BOTH
            )
        )

        val ics = IcsParser.exportEvents(original)
        assertTrue(ics.contains("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("SUMMARY:Anniversary Dinner"))
        assertTrue(ics.contains("DTSTART;VALUE=DATE:20261226"))

        val imported = IcsParser.importEvents(ics, coupleCode = "CLVR26")
        assertEquals(2, imported.size)
        assertEquals("Anniversary Dinner", imported[0].title)
        assertEquals("2026-12-20", imported[0].eventDate)
        assertEquals("18:30", imported[0].eventTime)
        assertEquals("Dress nice, bring flowers", imported[0].notes)
        assertEquals("Mountain Weekend", imported[1].title)
        assertEquals("2026-12-26", imported[1].eventDate)
        assertEquals(null, imported[1].eventTime)
    }

    @Test
    fun `ics import converts Google Calendar UTC and TZID timestamps to target zone`() {
        val googleIcs = """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//Google Inc//Google Calendar 70.9054//EN
            BEGIN:VEVENT
            UID:abc123@google.com
            DTSTART:20261224T170000Z
            DTEND:20261224T183000Z
            SUMMARY:Christmas Eve\, Family Dinner
            DESCRIPTION:Bring pie\nArrive early
            END:VEVENT
            BEGIN:VEVENT
            UID:tz123@google.com
            DTSTART;TZID=America/Los_Angeles:20261225T100000
            SUMMARY:West Coast Call
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val est = java.time.ZoneId.of("America/New_York")
        val imported = IcsParser.importEvents(googleIcs, coupleCode = "CLVR26", targetZone = est)
        assertEquals(2, imported.size)
        assertEquals("Christmas Eve, Family Dinner", imported[0].title)
        assertEquals("2026-12-24", imported[0].eventDate)
        assertEquals("12:00", imported[0].eventTime) // 17:00 UTC -> 12:00 EST
        assertEquals("Bring pie\nArrive early", imported[0].notes)

        assertEquals("West Coast Call", imported[1].title)
        assertEquals("2026-12-25", imported[1].eventDate)
        assertEquals("13:00", imported[1].eventTime) // 10:00 PST -> 13:00 EST
    }

    @Test
    fun `ics import expands recurring RRULE events into upcoming occurrences`() {
        val recurringIcs = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            UID:anniv@google.com
            DTSTART;VALUE=DATE:20230615
            RRULE:FREQ=YEARLY
            SUMMARY:Wedding Anniversary
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val imported = IcsParser.importEvents(
            icsContent = recurringIcs,
            coupleCode = "CLVR26",
            referenceDate = LocalDate.of(2026, 12, 15)
        )
        assertTrue(imported.any { it.eventDate == "2027-06-15" })
    }

    @Test
    fun `ics import supports BYDAY, EXDATE, RECURRENCE-ID, 31st monthly, and huge INTERVAL safely`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            UID:mw@test
            DTSTART;VALUE=DATE:20261214
            RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=4
            EXDATE;VALUE=DATE:20261216
            SUMMARY:Gym Together
            END:VEVENT
            BEGIN:VEVENT
            UID:mw@test
            RECURRENCE-ID;VALUE=DATE:20261221
            DTSTART;VALUE=DATE:20261222
            SUMMARY:Gym Moved Tuesday
            END:VEVENT
            BEGIN:VEVENT
            UID:m31@test
            DTSTART;VALUE=DATE:20270131
            RRULE:FREQ=MONTHLY;COUNT=3
            SUMMARY:Month End Review
            END:VEVENT
            BEGIN:VEVENT
            UID:huge@test
            DTSTART;VALUE=DATE:20261215
            RRULE:FREQ=YEARLY;INTERVAL=999999999999
            SUMMARY:Extreme Interval
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val imported = IcsParser.importEvents(
            icsContent = ics,
            coupleCode = "CLVR26",
            referenceDate = LocalDate.of(2026, 12, 14)
        )

        val gymDates = imported.filter { it.title == "Gym Together" }.map { it.eventDate }
        // Dec 14 (Mon), Dec 16 excluded by EXDATE, Dec 21 overridden by RECURRENCE-ID, Dec 23 (Wed)
        assertEquals(listOf("2026-12-14", "2026-12-23"), gymDates)
        assertTrue(imported.any { it.title == "Gym Moved Tuesday" && it.eventDate == "2026-12-22" })

        val monthEndDates = imported.filter { it.title == "Month End Review" }.map { it.eventDate }
        // Jan 31, skips Feb, Mar 31, skips Apr, May 31
        assertEquals(listOf("2027-01-31", "2027-03-31", "2027-05-31"), monthEndDates)

        assertTrue(imported.any { it.title == "Extreme Interval" })
    }

    @Test
    fun `ics import handles WKST, midnight-crossing UTC EXDATE, and future recurring start`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            UID:wkst@test
            DTSTART;VALUE=DATE:20261213
            RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=SU,MO;WKST=SU;COUNT=4
            SUMMARY:Biweekly SunMon
            END:VEVENT
            BEGIN:VEVENT
            UID:utc-ex@test
            DTSTART;TZID=America/New_York:20261215T220000
            RRULE:FREQ=DAILY;COUNT=3
            EXDATE:20261217T030000Z
            SUMMARY:Late Night Call
            END:VEVENT
            BEGIN:VEVENT
            UID:far@test
            DTSTART;VALUE=DATE:20290601
            RRULE:FREQ=YEARLY
            SUMMARY:Future Trip
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val est = java.time.ZoneId.of("America/New_York")
        val imported = IcsParser.importEvents(
            icsContent = ics,
            coupleCode = "CLVR26",
            targetZone = est,
            referenceDate = LocalDate.of(2026, 12, 13)
        )

        val wkstDates = imported.filter { it.title == "Biweekly SunMon" }.map { it.eventDate }
        // Sun Dec 13, Mon Dec 14, then 2 weeks later: Sun Dec 27, Mon Dec 28
        assertEquals(listOf("2026-12-13", "2026-12-14", "2026-12-27", "2026-12-28"), wkstDates)

        val callDates = imported.filter { it.title == "Late Night Call" }.map { it.eventDate }
        // 20261217T030000Z is 2026-12-16 22:00 EST -> excludes Dec 16, keeps Dec 15 & Dec 17
        assertEquals(listOf("2026-12-15", "2026-12-17"), callDates)

        val futureDates = imported.filter { it.title == "Future Trip" }.map { it.eventDate }
        assertEquals(listOf("2029-06-01"), futureDates)
    }
}
