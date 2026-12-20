package com.clover.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.clover.app.domain.CalendarEvent
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object ReminderScheduler {

    fun schedule(context: Context, event: CalendarEvent) {
        val minutesBefore = event.reminderMinutesBefore ?: run {
            cancel(context, event.id)
            return
        }
        if (event.deleted) {
            cancel(context, event.id)
            return
        }

        val date = runCatching { LocalDate.parse(event.eventDate) }.getOrNull() ?: run {
            cancel(context, event.id)
            return
        }
        val time = event.eventTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.of(9, 0)
        val triggerAt = LocalDateTime.of(date, time)
            .minusMinutes(minutesBefore.toLong())
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

        if (triggerAt <= System.currentTimeMillis()) {
            cancel(context, event.id)
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildPendingIntent(context, event)
        runCatching {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        }
    }

    fun cancel(context: Context, eventId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, EventReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            eventId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(pi)
    }

    private fun buildPendingIntent(context: Context, event: CalendarEvent): PendingIntent {
        val timeText = event.eventTime?.let { " at $it" } ?: ""
        val intent = Intent(context, EventReminderReceiver::class.java).apply {
            putExtra(EventReminderReceiver.EXTRA_TITLE, "Clover: ${event.title}")
            putExtra(EventReminderReceiver.EXTRA_MESSAGE, "${event.eventDate}$timeText${if (event.notes.isNotBlank()) " — ${event.notes}" else ""}")
            putExtra(EventReminderReceiver.EXTRA_NOTIF_ID, event.id.hashCode())
        }
        return PendingIntent.getBroadcast(
            context,
            event.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
