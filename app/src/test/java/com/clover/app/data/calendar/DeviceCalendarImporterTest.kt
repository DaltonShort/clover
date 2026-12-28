package com.clover.app.data.calendar

import com.clover.app.domain.OwnerTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class DeviceCalendarImporterTest {

    @Test
    fun `all-day Google Calendar instance uses UTC date so US timezones never shift a day back`() {
        val utcMidnight = LocalDate.of(2026, 12, 31).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val raw = RawCalendarInstance(
            calendarId = 3L,
            eventId = 42L,
            title = "New Year's Eve",
            description = "Celebrate together",
            location = "",
            beginMillis = utcMidnight,
            allDay = true
        )

        val evt = DeviceCalendarImporter.toCalendarEvent(
            raw = raw,
            coupleCode = "CLVR26",
            ownerTag = OwnerTag.BOTH,
            zone = ZoneId.of("America/New_York")
        )!!

        assertEquals("2026-12-31", evt.eventDate)
        assertNull(evt.eventTime)
        assertEquals(DeviceCalendarImporter.stableImportedEventId("New Year's Eve", "2026-12-31", null), evt.id)
        assertEquals(OwnerTag.BOTH, evt.ownerTag)

        // Same event imported on the partner's phone (different Android calendarId/eventId) produces the exact same ID
        val partnerCopy = DeviceCalendarImporter.toCalendarEvent(
            raw = raw.copy(calendarId = 99L, eventId = 888L),
            coupleCode = "CLVR26",
            ownerTag = OwnerTag.BOTH,
            zone = ZoneId.of("America/New_York")
        )!!
        assertEquals(evt.id, partnerCopy.id)
    }

    @Test
    fun `timed Google Calendar instance converts to local zone and combines location and notes`() {
        val nyZone = ZoneId.of("America/New_York")
        val millis = LocalDateTime.of(2026, 12, 29, 19, 30).atZone(nyZone).toInstant().toEpochMilli()
        val raw = RawCalendarInstance(
            calendarId = 1L,
            eventId = 99L,
            title = "Dinner Reservation",
            description = "Table for 2",
            location = "Olive Garden",
            beginMillis = millis,
            allDay = false
        )

        val evt = DeviceCalendarImporter.toCalendarEvent(
            raw = raw,
            coupleCode = "CLVR26",
            ownerTag = OwnerTag.PARTNER_A,
            zone = nyZone
        )!!

        assertEquals("2026-12-29", evt.eventDate)
        assertEquals("19:30", evt.eventTime)
        assertEquals("Olive Garden — Table for 2", evt.notes)
        assertEquals(OwnerTag.PARTNER_A, evt.ownerTag)
    }

    @Test
    fun `blank title events are skipped`() {
        val raw = RawCalendarInstance(
            calendarId = 1L,
            eventId = 10L,
            title = "   ",
            description = "",
            location = "",
            beginMillis = 1_700_000_000_000L,
            allDay = false
        )
        assertNull(DeviceCalendarImporter.toCalendarEvent(raw, "CLVR26"))
    }
}
