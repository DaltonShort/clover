package com.clover.app.data.calendar

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import com.clover.app.domain.CalendarEvent
import com.clover.app.domain.OwnerTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class DeviceCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val isPrimary: Boolean
) {
    val isGoogleAccount: Boolean
        get() = accountType.equals("com.google", ignoreCase = true)
}

data class RawCalendarInstance(
    val calendarId: Long,
    val eventId: Long,
    val title: String,
    val description: String,
    val location: String,
    val beginMillis: Long,
    val allDay: Boolean
)

object DeviceCalendarImporter {

    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    private const val MAX_IMPORTED_EVENTS = 500

    fun toCalendarEvent(
        raw: RawCalendarInstance,
        coupleCode: String,
        ownerTag: OwnerTag = OwnerTag.BOTH,
        zone: ZoneId = ZoneId.systemDefault()
    ): CalendarEvent? {
        val cleanTitle = raw.title.trim()
        if (cleanTitle.isBlank()) return null

        val instant = Instant.ofEpochMilli(raw.beginMillis)
        val eventDate: String
        val eventTime: String?
        if (raw.allDay) {
            // Android CalendarContract stores all-day instance timestamps at midnight UTC.
            eventDate = instant.atZone(ZoneOffset.UTC).toLocalDate().toString()
            eventTime = null
        } else {
            val zdt = instant.atZone(zone)
            eventDate = zdt.toLocalDate().toString()
            eventTime = zdt.toLocalTime().format(timeFmt)
        }

        val cleanLoc = raw.location.trim()
        val cleanDesc = raw.description.trim()
        val notes = when {
            cleanLoc.isNotBlank() && cleanDesc.isNotBlank() && !cleanDesc.contains(cleanLoc, ignoreCase = true) ->
                "$cleanLoc — $cleanDesc"
            cleanDesc.isNotBlank() -> cleanDesc
            else -> cleanLoc
        }

        return CalendarEvent(
            id = stableImportedEventId(cleanTitle, eventDate, eventTime),
            coupleCode = coupleCode,
            title = cleanTitle,
            eventDate = eventDate,
            eventTime = eventTime,
            notes = notes,
            ownerTag = ownerTag
        )
    }

    fun stableImportedEventId(title: String, eventDate: String, eventTime: String?): String {
        val key = "${title.trim().lowercase()}|$eventDate|${eventTime.orEmpty()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "gcal_$hex"
    }

    suspend fun listCalendars(context: Context): List<DeviceCalendarInfo> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.IS_PRIMARY
        )
        val selection = "${CalendarContract.Calendars.VISIBLE} = 1"
        val out = mutableListOf<DeviceCalendarInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val acctNameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val acctTypeIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)
                val primaryIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val displayName = cursor.getString(nameIdx)?.trim().orEmpty()
                    val accountName = cursor.getString(acctNameIdx)?.trim().orEmpty()
                    val accountType = cursor.getString(acctTypeIdx)?.trim().orEmpty()
                    val isPrimary = cursor.getInt(primaryIdx) == 1
                    out.add(
                        DeviceCalendarInfo(
                            id = id,
                            displayName = displayName.ifBlank { accountName.ifBlank { "Calendar #$id" } },
                            accountName = accountName,
                            accountType = accountType,
                            isPrimary = isPrimary
                        )
                    )
                }
            }
        }
        out.sortedWith(
            compareByDescending<DeviceCalendarInfo> { it.isGoogleAccount }
                .thenByDescending { it.isPrimary }
                .thenBy { it.displayName.lowercase() }
        )
    }

    suspend fun readEventsFromCalendars(
        context: Context,
        calendarIds: Set<Long>,
        coupleCode: String,
        ownerTag: OwnerTag = OwnerTag.BOTH,
        daysBack: Long = 30L,
        daysAhead: Long = 365L,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<CalendarEvent> = withContext(Dispatchers.IO) {
        if (calendarIds.isEmpty()) return@withContext emptyList()
        val nowDate = LocalDate.now(zone)
        val startMillis = nowDate.minusDays(daysBack).atStartOfDay(zone).toInstant().toEpochMilli()
        val endMillis = nowDate.plusDays(daysAhead).atStartOfDay(zone).toInstant().toEpochMilli()

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startMillis)
        ContentUris.appendId(uriBuilder, endMillis)

        val projection = arrayOf(
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.STATUS
        )

        val placeholders = calendarIds.joinToString(",") { "?" }
        val selection = "${CalendarContract.Instances.CALENDAR_ID} IN ($placeholders)"
        val selectionArgs = calendarIds.map { it.toString() }.toTypedArray()

        val seenIds = HashSet<String>()
        val results = mutableListOf<CalendarEvent>()
        runCatching {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val calIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
                val eventIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val descIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.DESCRIPTION)
                val locIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val statusIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.STATUS)

                while (cursor.moveToNext() && results.size < MAX_IMPORTED_EVENTS) {
                    val status = cursor.getInt(statusIdx)
                    if (status == CalendarContract.Events.STATUS_CANCELED) continue

                    val raw = RawCalendarInstance(
                        calendarId = cursor.getLong(calIdIdx),
                        eventId = cursor.getLong(eventIdIdx),
                        title = cursor.getString(titleIdx).orEmpty(),
                        description = cursor.getString(descIdx).orEmpty(),
                        location = cursor.getString(locIdx).orEmpty(),
                        beginMillis = cursor.getLong(beginIdx),
                        allDay = cursor.getInt(allDayIdx) == 1
                    )
                    val evt = toCalendarEvent(raw, coupleCode, ownerTag, zone) ?: continue
                    if (seenIds.add(evt.id)) {
                        results.add(evt)
                    }
                }
            }
        }
        results
    }
}
